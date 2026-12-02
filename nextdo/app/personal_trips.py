"""Private travel archive. No personal contents in source control or work APIs."""
from contextlib import contextmanager
from datetime import date, timedelta
from pathlib import Path
from urllib.parse import urlsplit
import base64, hashlib, io, json, os, re, secrets, sqlite3, threading, time, zipfile
from fastapi import HTTPException, Request, UploadFile, File
from fastapi.responses import Response
from argon2.exceptions import VerificationError
from . import personal_travel_tools as tools
from . import travel_mobile, travel_timeline, personal_appearance, flight_status, travel_weather

LIMIT=32*1024*1024
MAX_EXPANDED=120*1024*1024
ID=re.compile(r"^[a-z0-9][a-z0-9_-]{1,47}$")
NAME=re.compile(r"^[a-zA-Z0-9À-ÿ][a-zA-Z0-9À-ÿ_.() -]{0,110}\.pdf$",re.I)
def fail(msg,status=400):
 raise HTTPException(status_code=status,detail=msg)

def dump(obj):
 return json.dumps(obj,ensure_ascii=False,separators=(",",":"))

def parse_date(v):
 if not isinstance(v,str) or not re.fullmatch(r"\d{4}-\d{2}-\d{2}",v):fail("Data non valida")
 try:return date.fromisoformat(v)
 except ValueError:fail("Data non valida")

def validate_shape(v,depth=0):
 if depth>10:fail("Manifest troppo complesso")
 if isinstance(v,str):
  if len(v)>20000 or "\x00" in v:fail("Testo non valido")
 elif isinstance(v,list):
  if len(v)>200:fail("Troppe voci")
  for a in v:validate_shape(a,depth+1)
 elif isinstance(v,dict):
  if len(v)>200:fail("Troppe proprietà")
  for k,a in v.items():validate_shape(k,depth+1);validate_shape(a,depth+1)
 elif v is not None and not isinstance(v,(bool,int,float)):fail("Valore non valido")

def resolve_route_point(manifest,point):
 """Resolve a linked booking location; never navigate to a stale deleted location."""
 if not point.get("booking_id") and not point.get("location_id"):return point
 booking=next((x for x in manifest.get("bookings",[]) if x.get("id")==point.get("booking_id")),None)
 if booking and re.search(r"annullat|cancellat|cancelled",str(booking.get("status","")),re.I):return None
 loc=next((x for x in booking.get("locations",[]) if x.get("id")==point.get("location_id")),None) if booking else None
 if loc is None:return None
 return {**loc,"id":point["id"],"reached":point.get("reached",False)}

def validate_manifest(m,available):
 if isinstance(m,dict):
  tools.validate_cover(m.get('cover'))
  validate_shape({k:v for k,v in m.items() if k not in ('cover','travel_photos')})
  photos=m.get('travel_photos',{})
  if not isinstance(photos,dict) or len(photos)>80:fail('Troppe foto del viaggio')
  total=0
  for key,img in photos.items():
   if not isinstance(key,str) or not re.fullmatch(r'(?:day|booking):[a-z0-9_-]{2,48}',key) or img is None:fail('Foto del viaggio non valida')
   tools.validate_cover(img);total+=len(img['jpeg'])
  if total>12_000_000:fail('Limite immagini del viaggio raggiunto')
 else:validate_shape(m)
 if not isinstance(m,dict) or m.get("format_version")!=1:fail("Richiesto manifest.json formato 1")
 t=m.get("trip")
 if not isinstance(t,dict) or not ID.fullmatch(str(t.get("id",""))) or not isinstance(t.get("title"),str) or not t["title"].strip():fail("Viaggio non valido")
 start,end=parse_date(t.get("start")),parse_date(t.get("end"))
 if not 0<=(end-start).days<180:fail("Periodo non valido (massimo 180 giorni)")
 refs=set()
 def doc(name):
  if name:
   if not isinstance(name,str) or not NAME.fullmatch(name):fail("Nome PDF non valido")
   refs.add(name)
 def rows(key,maximum):
  a=m.get(key,[])
  if not isinstance(a,list) or len(a)>maximum or any(not isinstance(x,dict) for x in a):fail("Sezione non valida: "+key)
  return a
 def ids(a):
  result=set()
  for x in a:
   ident=x.get("id")
   if not isinstance(ident,str) or not ID.fullmatch(ident) or ident in result:fail("Identificativo non valido o duplicato")
   result.add(ident)
  return result
 def pairs(a):
  if not isinstance(a,list) or any(not isinstance(x,list) or len(x)!=2 or any(not isinstance(y,str) for y in x) for x in a):fail("Dettagli non validi")
 def link(v):
  if not v:return
  if not isinstance(v,str) or any(ord(c)<32 for c in v):fail("Link non valido")
  try:p=urlsplit(v)
  except ValueError:fail("Link non valido")
  if p.scheme!="https" or not p.hostname or p.username or p.password:fail("Sono ammessi soltanto link HTTPS")
 def locations(items):
  if not isinstance(items,list) or len(items)>30 or any(not isinstance(x,dict) for x in items):fail("Elenco luoghi non valido")
  ids(items)
  for loc in items:
   if not isinstance(loc.get("label"),str) or not loc["label"].strip():fail("Nome luogo obbligatorio")
   for field in ("role","address","code","time","notes"):
    if field in loc and not isinstance(loc[field],str):fail("Campo luogo non valido")
   if loc.get("lat") is not None or loc.get("lon") is not None:tools.coordinates(loc.get("lat"),loc.get("lon"))
   link(loc.get("map"))
 bookings=rows("bookings",160);bids=ids(bookings)
 for b in bookings:
  doc(b.get("doc"));pairs(b.get("lines",[]))
  if "flight_segments" in b:
   if not flight_status.is_flight(b):fail("Tratte associate a prenotazione non aerea")
   b["flight_segments"]=flight_status.segment_cases(b["flight_segments"])
  attached=b.get("attachments",[])
  if not isinstance(attached,list) or len(attached)>30:fail("Allegati non validi")
  label=b.get("doc_label")
  if label is not None and (not isinstance(label,str) or not label.strip() or len(label)>120 or any(ord(ch)<32 for ch in label)):fail("Etichetta PDF non valida")
  seen_docs={b.get("doc")} if isinstance(b.get("doc"),str) else set()
  for a in attached:
   if not isinstance(a,dict) or set(a)!={"file","label"}:fail("Allegato non valido")
   name,label=a["file"],a["label"]
   if not isinstance(name,str) or not NAME.fullmatch(name) or name in seen_docs:fail("Allegato non valido o duplicato")
   if not isinstance(label,str) or not label.strip() or len(label)>120 or any(ord(ch)<32 for ch in label):fail("Etichetta PDF non valida")
   doc(name);seen_docs.add(name)
  locations(b.get("locations",[]));pairs(b.get("fields",[]))
  for key in ("source","map","extraLink"):link(b.get(key))
 guides=rows("guides",50);gids=ids(guides)
 for g in guides:
  doc(g.get("doc"));pairs(g.get("items",[]))
  links=g.get("links",[])
  if not isinstance(links,list) or any(not isinstance(x,dict) for x in links):fail("Link guida non validi")
  for x in links:link(x.get("url"))
 seen=set()
 for d in rows("days",180):
  dt=parse_date(d.get("date"))
  if dt in seen or not start<=dt<=end:fail("Giornata duplicata o fuori periodo")
  seen.add(dt)
  locations(d.get("route_points",[]))
  for point in d.get("route_points",[]):
   if "reached" in point and type(point["reached"]) is not bool:fail("Stato tappa non valido")
   if "booking_id" in point or "location_id" in point:
    if any(not isinstance(point.get(k),str) or not ID.fullmatch(point[k]) for k in ("booking_id","location_id")):fail("Riferimento luogo non valido")
  if d.get("route_mode","drive") not in ("drive","walk","bicycle"):fail("Modalità percorso non valida")
  events=d.get("events",[]);checks=d.get("checks",[])
  if not isinstance(events,list) or not isinstance(checks,list) or len(events)>100 or len(checks)>100 or any(not isinstance(x,str) for x in checks):fail("Eventi o checklist non validi")
  for e in events:
   if not isinstance(e,dict) or (e.get("bid") and e["bid"] not in bids) or (e.get("gid") and e["gid"] not in gids):fail("Collegamento evento non valido")
 for d in rows("documents",160):doc(d.get("file"))
 if "budget" in m:tools.validate_budget(m["budget"])
 sync_ids=m.get("expense_sync_ids",[])
 if not isinstance(sync_ids,list) or len(sync_ids)>200 or any(not isinstance(x,str) or not re.fullmatch(r"[a-f0-9]{32}",x) for x in sync_ids) or len(set(sync_ids))!=len(sync_ids):fail("Registro sincronizzazione spese non valido")
 for e in rows("expenses",160):
  if not isinstance(e.get("title"),str) or not e["title"].strip():fail("Spesa non valida")
  tools.validate_expense(e)
  if e.get("booking_id") and (not isinstance(e["booking_id"],str) or e["booking_id"] not in bids):fail("Prenotazione della spesa non trovata")
  doc(e.get("doc"))
 if any(k not in {"day:"+d["date"] for d in m.get("days",[])}|{"booking:"+i for i in bids} for k in m.get("travel_photos",{})):fail("Foto associata a una tappa inesistente")
 if refs!=set(available):fail("PDF mancanti o non dichiarati")
 return m

def validate_state(state,m):
 validate_shape(state)
 if not isinstance(state,dict) or not isinstance(state.get("notes"),dict) or not isinstance(state.get("checks"),dict):fail("Note o checklist non valide")
 days={d["date"]:d for d in m.get("days",[])}
 for d,n in state["notes"].items():
  if d not in days or not isinstance(n,str):fail("Nota non valida")
 for d,vals in state["checks"].items():
  if d not in days or not isinstance(vals,list) or any(type(i)!=int or not 0<=i<len(days[d].get("checks",[])) for i in vals):fail("Checklist non valida")
 return {"notes":state["notes"],"checks":state["checks"]}

def read_archive(raw,with_timeline=False):
 if len(raw)>LIMIT:fail("Archivio oltre 32 MB",413)
 try:
  with zipfile.ZipFile(io.BytesIO(raw)) as z:
   entries=z.infolist()
   if len(entries)>180 or sum(i.file_size for i in entries)>MAX_EXPANDED:fail("Archivio troppo grande",413)
   data={}
   for i in entries:
    if i.is_dir():continue
    name=i.filename
    if i.flag_bits&1 or (i.external_attr>>16)&0o170000==0o120000 or name in data:fail("Elemento ZIP non ammesso")
    if name not in ("manifest.json","notes.json","timeline.json") and not(name.startswith("documenti/") and NAME.fullmatch(name[10:])):fail("Percorso ZIP non ammesso")
    if i.file_size>LIMIT or (i.file_size>1024*1024 and i.file_size>250*max(1,i.compress_size)):fail("Compressione o dimensione anomala",413)
    data[name]=z.read(i)
  m=json.loads(data.pop("manifest.json"))
  state=json.loads(data.pop("notes.json",b'{"notes":{},"checks":{}}'))
  timeline=travel_timeline.normalize(json.loads(data.pop("timeline.json"))) if "timeline.json" in data else None
  files={k[10:]:v for k,v in data.items()}
  if any(not v.startswith(b"%PDF-") for v in files.values()):fail("Documento non PDF")
  validate_manifest(m,files)
  result=(m,validate_state(state,m),files)
  return (*result,timeline) if with_timeline else result
 except (zipfile.BadZipFile,KeyError,ValueError,UnicodeError,RuntimeError,NotImplementedError,TypeError,RecursionError):fail("Archivio ZIP o manifest non valido")

def make_archive(m,state,files,timeline=None):
 out=io.BytesIO()
 with zipfile.ZipFile(out,"w",zipfile.ZIP_DEFLATED) as z:
  z.writestr("manifest.json",dump(m))
  z.writestr("notes.json",dump({"revision":0,**state}))
  for name,pdf in files.items():z.writestr("documenti/"+name,pdf)
  if timeline is not None:z.writestr("timeline.json",dump(travel_timeline.normalize(timeline)))
 raw=out.getvalue()
 if len(raw)>LIMIT:fail("Archivio oltre 32 MB",413)
 return raw

def new_manifest(b):
 start,end=parse_date(b.get("start")),parse_date(b.get("end"))
 if not 0<=(end-start).days<180:fail("Periodo non valido (massimo 180 giorni)")
 tid="trip-"+secrets.token_hex(8)
 m={"format_version":1,"trip":{"id":tid,"title":b.get("title"),"subtitle":b.get("subtitle",""),"start":start.isoformat(),"end":end.isoformat()},"bookings":[],"documents":[],"guides":[],"days":[{"date":(start+timedelta(days=i)).isoformat(),"place":"","headline":"","description":"","events":[],"checks":[]} for i in range((end-start).days+1)]}
 return m

BOOKING_TEMPLATES=[
 {
  "id": "flight",
  "label": "Volo",
  "icon": "plane",
  "fields": [
   "Compagnia",
   "Numero volo",
   "Data partenza",
   "Aeroporto partenza (IATA)",
   "Aeroporto arrivo (IATA)",
   "Terminal",
   "Check-in"
  ],
  "roles": [
   "Partenza",
   "Scalo",
   "Arrivo"
  ]
 },
 {
  "id": "hotel",
  "label": "Hotel",
  "icon": "hotel",
  "fields": [
   "Check-in",
   "Check-out",
   "Camera"
  ],
  "roles": [
   "Alloggio"
  ]
 },
 {
  "id": "car",
  "label": "Auto a noleggio",
  "icon": "car",
  "fields": [
   "Società",
   "Ritiro",
   "Riconsegna",
   "Categoria",
   "Deposito"
  ],
  "roles": [
   "Ritiro",
   "Riconsegna"
  ]
 },
 {
  "id": "train",
  "label": "Treno",
  "icon": "train",
  "fields": [
   "Numero treno",
   "Carrozza",
   "Posto"
  ],
  "roles": [
   "Partenza",
   "Fermata",
   "Arrivo"
  ]
 },
 {
  "id": "attraction",
  "label": "Attrazione",
  "icon": "ticket",
  "fields": [
   "Orario",
   "Biglietto",
   "Ingresso"
  ],
  "roles": [
   "Attrazione"
  ]
 },
 {
  "id": "restaurant",
  "label": "Ristorante",
  "icon": "restaurant",
  "fields": [
   "Orario",
   "Persone"
  ],
  "roles": [
   "Ristorante"
  ]
 },
 {
  "id": "insurance",
  "label": "Assicurazione viaggio",
  "icon": "shield",
  "fields": [
   "Compagnia",
   "Numero polizza",
   "Validità",
   "Assicurati",
   "Massimale sanitario",
   "Franchigia",
   "Centrale operativa 24h",
   "Procedura di assistenza"
  ],
  "roles": []
 },
 {
  "id": "parking",
  "label": "Parcheggio",
  "icon": "parking",
  "fields": [
   "Gestore",
   "Ingresso",
   "Uscita",
   "Codice accesso",
   "Navetta"
  ],
  "roles": [
   "Parcheggio"
  ]
 },
 {
  "id": "esim",
  "label": "eSIM / connettività",
  "icon": "phone",
  "fields": [
   "Operatore",
   "Validità",
   "Traffico dati",
   "Attivazione",
   "Assistenza"
  ],
  "roles": []
 },
 {
  "id": "other",
  "label": "Altro",
  "icon": "folder",
  "fields": [],
  "roles": [
   "Tappa"
  ]
 }
]
BOOKING_ICONS={"plane","hotel","car","train","ticket","restaurant","shield","parking","phone","folder","calendar","note","bell"}
def validate_booking_template(b):
 if not isinstance(b,dict):fail("Modello non valido")
 def text(v,n):
  if not isinstance(v,str) or not v.strip() or len(v.strip())>n or any(ord(c)<32 for c in v):fail("Etichetta non valida")
  return v.strip()
 def labels(v,n):
  if not isinstance(v,list) or len(v)>n:fail("Troppi campi del modello")
  result=[text(x,80) for x in v]
  if len({x.casefold() for x in result})!=len(result):fail("Etichette duplicate")
  return result
 ident=b.get("id","")
 if not isinstance(ident,str) or (ident not in {x["id"] for x in BOOKING_TEMPLATES} and not re.fullmatch(r"custom-[a-f0-9]{16}",ident)):fail("Identificativo modello non valido")
 icon=b.get("icon")
 if not isinstance(icon,str) or icon not in BOOKING_ICONS:fail("Icona non valida")
 return {"id":ident,"label":text(b.get("label"),80),"icon":icon,"fields":labels(b.get("fields",[]),40),"roles":labels(b.get("roles",[]),12)}

def register_routes(app,*,user,csrf,conn,data_path,ph,record,tz):
 root=Path(data_path)/"personal";root.mkdir(mode=0o700,exist_ok=True)
 database=root/"trips.sqlite3"
 mutex=threading.RLock()
 grants={}
 @contextmanager
 def db():
  with mutex:
   c=sqlite3.connect(database,timeout=20);c.row_factory=sqlite3.Row
   try:
    yield c
    c.commit()
   except BaseException:c.rollback();raise
   finally:c.close()
 with db() as c:
  c.executescript("""CREATE TABLE IF NOT EXISTS pins(owner TEXT PRIMARY KEY,pin TEXT NOT NULL,attempts INTEGER DEFAULT 0,blocked_until REAL DEFAULT 0);
  CREATE TABLE IF NOT EXISTS trips(owner TEXT NOT NULL,id TEXT NOT NULL,archive BLOB NOT NULL,title TEXT NOT NULL,start TEXT NOT NULL,end TEXT NOT NULL,revision INTEGER DEFAULT 0,PRIMARY KEY(owner,id));""")
 with db() as c:c.execute("CREATE TABLE IF NOT EXISTS travel_services(owner TEXT NOT NULL,name TEXT NOT NULL,secret TEXT NOT NULL,PRIMARY KEY(owner,name))")
 with db() as c:c.execute("CREATE TABLE IF NOT EXISTS booking_templates(owner TEXT NOT NULL,id TEXT NOT NULL,definition TEXT NOT NULL,PRIMARY KEY(owner,id))")
 with db() as c:
  personal_appearance.ensure(c)
  travel_weather.ensure(c)
 os.chmod(database,0o600)
 # Stable account binding; deleting an account cascades its identity, so reused IDs cannot read old trips.
 with conn() as c:
  c.execute("CREATE TABLE IF NOT EXISTS personal_identities(user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,owner TEXT UNIQUE NOT NULL)")
 def identity(req):
  u=user(req)
  with conn() as c:
   c.execute("CREATE TABLE IF NOT EXISTS personal_identities(user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,owner TEXT UNIQUE NOT NULL)")
   c.execute("INSERT OR IGNORE INTO personal_identities(user_id,owner) VALUES(?,?)",(u["id"],secrets.token_hex(32)))
   owner=c.execute("SELECT owner FROM personal_identities WHERE user_id=?",(u["id"],)).fetchone()[0]
  session=hashlib.sha256(req.cookies["nextdo_session"].encode()).hexdigest()
  return owner,session
 def allowed(req,write=False):
  owner,session=identity(req)
  if write:csrf(req)
  with mutex:
   now=time.monotonic()
   for k,v in list(grants.items()):
    if v<=now:grants.pop(k,None)
   if (owner,session) not in grants:fail("Area personale bloccata",423)
   grants[(owner,session)]=now+300
  return owner
 app.state.personal_backup_authorize=allowed
 def grant(owner,session):
  with mutex:grants[(owner,session)]=time.monotonic()+300
 def load(c,owner,tid):
  r=c.execute("SELECT * FROM trips WHERE owner=? AND id=?",(owner,tid)).fetchone()
  if r is None:fail("Viaggio non trovato",404)
  return r
 def save(c,owner,m,state,files,revision=None):
  validate_manifest(m,files);state=validate_state(state,m)
  archive=make_archive(m,state,files)
  t=m["trip"]
  if revision is None:
   if c.execute("SELECT 1 FROM trips WHERE owner=? AND id=?",(owner,t["id"])).fetchone():fail("Viaggio già presente: nessuna sovrascrittura automatica",409)
   c.execute("INSERT INTO trips(owner,id,archive,title,start,end) VALUES(?,?,?,?,?,?)",(owner,t["id"],archive,t["title"],t["start"],t["end"]))
   return 0
  cur=c.execute("UPDATE trips SET archive=?,title=?,start=?,end=?,revision=revision+1 WHERE owner=? AND id=? AND revision=?",(archive,t["title"],t["start"],t["end"],owner,t["id"],revision))
  if not cur.rowcount:fail("Il viaggio è stato modificato: ricaricare",409)
  return revision+1
 def import_bundle(c,owner,m,state,files,timeline):
  rev=save(c,owner,m,state,files)
  if timeline is not None:travel_timeline.store(c,owner,m["trip"]["id"],timeline)
  return rev
 def export_bundle(c,owner,r,include_timeline=False):
  if not include_timeline:return r["archive"]
  timeline=travel_timeline.read_data(c,owner,r["id"])[0]
  if timeline is None:return r["archive"]
  m,state,files=read_archive(r["archive"])
  return make_archive(m,state,files,timeline)
 def template_catalog(c,owner):
  catalog={t["id"]:dict(t) for t in BOOKING_TEMPLATES}
  for row in c.execute("SELECT id,definition FROM booking_templates WHERE owner=? ORDER BY id",(owner,)):
   catalog[row["id"]]=json.loads(row["definition"])
  return list(catalog.values())
 travel_mobile.register(app,db=db,mutex=mutex,conn=conn,allowed=allowed,ph=ph,load=load,read_archive=read_archive,save=save,new_manifest=new_manifest,limit=LIMIT,import_bundle=import_bundle,export_bundle=export_bundle,template_catalog=template_catalog,map_tile=lambda owner,z,x,y:tools.diary_tile(z,x,y,service(owner,"geoapify")),data_path=data_path,geocode=lambda owner,query:mobile_geocode(owner,query),calculate_route=lambda owner,points,mode:tools.route(points,mode,service(owner,"geoapify")))
 from . import connect_read
 connect_read.register(app,conn=conn,db=db,allowed=allowed,load=load,read_archive=read_archive,record=record,tz=tz)
 @app.middleware("http")
 async def private_cache(req:Request,call_next):
  res=await call_next(req)
  if req.url.path.startswith(("/api/personal/","/api/mobile/v1/","/api/work-mobile/","/api/connect/")):
   res.headers["Cache-Control"]="no-store, private"
   res.headers["Referrer-Policy"]="no-referrer"
   res.headers["X-Content-Type-Options"]="nosniff"
  return res
 @app.get("/api/personal/status")
 def status(req:Request):
  owner,session=identity(req)
  with db() as c:configured=bool(c.execute("SELECT 1 FROM pins WHERE owner=?",(owner,)).fetchone())
  with mutex:unlocked=grants.get((owner,session),0)>time.monotonic()
  return {"configured":configured,"unlocked":unlocked}
 @app.post("/api/personal/unlock")
 def unlock(req:Request,b:dict):
  owner,session=identity(req);csrf(req)
  pin=b.get("pin")
  if not isinstance(pin,str) or not re.fullmatch(r"[0-9]{4,12}",pin):fail("Il PIN deve contenere da 4 a 12 cifre")
  error=None
  with db() as c:
   r=c.execute("SELECT * FROM pins WHERE owner=?",(owner,)).fetchone()
   if r is None:
    if b.get("confirm")!=pin:fail("Confermare il PIN")
    c.execute("INSERT INTO pins(owner,pin) VALUES(?,?)",(owner,ph.hash(pin)))
   elif r["blocked_until"]>time.time():error=("Troppi tentativi. Riprovare tra 5 minuti",429)
   else:
    try:ok=ph.verify(r["pin"],pin)
    except VerificationError:ok=False
    if not ok:
     n=r["attempts"]+1
     c.execute("UPDATE pins SET attempts=?,blocked_until=? WHERE owner=?",(0 if n>=5 else n,time.time()+300 if n>=5 else 0,owner))
     error=("PIN non corretto",403)
    else:c.execute("UPDATE pins SET attempts=0,blocked_until=0 WHERE owner=?",(owner,))
  if error:fail(*error)
  grant(owner,session)
  return {"unlocked":True}
 @app.post("/api/personal/change-pin")
 def change_pin(req:Request,b:dict):
  owner=allowed(req,True);_,session=identity(req)
  current=b.get("current_pin");new=b.get("new_pin")
  if not isinstance(current,str) or not re.fullmatch(r"[0-9]{4,12}",current):fail("Inserire il PIN attuale")
  if not isinstance(new,str) or not re.fullmatch(r"[0-9]{4,12}",new):fail("Il nuovo PIN deve contenere da 4 a 12 cifre")
  if b.get("confirm")!=new:fail("La conferma del nuovo PIN non corrisponde")
  error=None
  with db() as c:
   r=c.execute("SELECT * FROM pins WHERE owner=?",(owner,)).fetchone()
   if r is None:fail("PIN non configurato",409)
   elif r["blocked_until"]>time.time():error=("Troppi tentativi. Riprovare tra 5 minuti",429)
   else:
    try:ok=ph.verify(r["pin"],current)
    except VerificationError:ok=False
    if not ok:
     n=r["attempts"]+1
     c.execute("UPDATE pins SET attempts=?,blocked_until=? WHERE owner=?",(0 if n>=5 else n,time.time()+300 if n>=5 else 0,owner))
     error=("PIN attuale non corretto",403)
    elif new==current:error=("Il nuovo PIN deve essere diverso da quello attuale",400)
    else:c.execute("UPDATE pins SET pin=?,attempts=0,blocked_until=0 WHERE owner=?",(ph.hash(new),owner))
  if error:fail(*error)
  with mutex:
   for key in list(grants):
    if key[0]==owner and key[1]!=session:grants.pop(key,None)
   grants[(owner,session)]=time.monotonic()+300
  return {"ok":True}
 @app.post("/api/personal/keepalive")
 def keepalive(req:Request):
  owner,session=identity(req);csrf(req)
  now=time.monotonic()
  with mutex:
   expires=grants.get((owner,session),0)
   if expires<=now:
    grants.pop((owner,session),None)
    fail("Area personale bloccata",423)
   grants[(owner,session)]=now+300
  return {"unlocked":True}
 @app.post("/api/personal/lock")
 def lock(req:Request):
  owner,session=identity(req);csrf(req)
  with mutex:grants.pop((owner,session),None)
  return {"ok":True}
 @app.get("/api/personal/appearance")
 def get_appearance(req:Request):
  owner=allowed(req)
  with db() as c:return personal_appearance.get(c,owner)
 @app.post("/api/personal/appearance")
 def save_appearance(req:Request,b:dict):
  owner=allowed(req,True)
  with db() as c:return personal_appearance.save(c,owner,b)
 @app.post("/api/personal/appearance/photo")
 async def appearance_photo(req:Request,file:UploadFile=File(...)):
  owner=allowed(req,True)
  raw=await file.read(5*1024*1024+1)
  with db() as c:return personal_appearance.save_photo(c,owner,raw)
 @app.get("/api/personal/booking-templates")
 def get_booking_templates(req:Request):
  owner=allowed(req)
  with db() as c:return template_catalog(c,owner)
 @app.post("/api/personal/booking-templates")
 def save_booking_template(req:Request,b:dict):
  owner=allowed(req,True)
  if not b.get("id"):b={**b,"id":"custom-"+secrets.token_hex(8)}
  t=validate_booking_template(b)
  with db() as c:
   catalog=template_catalog(c,owner)
   if any(x["id"]!=t["id"] and x["label"].casefold()==t["label"].casefold() for x in catalog):fail("Nome tipologia già presente")
   if len(catalog)>=60 and not any(x["id"]==t["id"] for x in catalog):fail("Limite tipologie raggiunto")
   c.execute("INSERT OR REPLACE INTO booking_templates(owner,id,definition) VALUES(?,?,?)",(owner,t["id"],dump(t)))
   return template_catalog(c,owner)
 @app.delete("/api/personal/booking-templates/{tid}")
 def remove_booking_template(tid:str,req:Request):
  owner=allowed(req,True)
  with db() as c:
   c.execute("DELETE FROM booking_templates WHERE owner=? AND id=?",(owner,tid))
   return template_catalog(c,owner)
 @app.get("/api/personal/trips")
 def list_trips(req:Request):
  owner=allowed(req)
  with db() as c:return [dict(x) for x in c.execute("SELECT id,title,start,end FROM trips WHERE owner=? ORDER BY start DESC",(owner,))]
 @app.post("/api/personal/trips/import")
 def import_trip(req:Request,file:UploadFile=File(...)):
  owner=allowed(req,True)
  m,state,files,timeline=read_archive(file.file.read(LIMIT+1),with_timeline=True)
  with db() as c:import_bundle(c,owner,m,state,files,timeline)
  return {"id":m["trip"]["id"],"bookings":len(m.get("bookings",[])),"days":len(m.get("days",[])),"guides":len(m.get("guides",[])),"pdfs":len(files)}
 @app.post("/api/personal/trips")
 def new_trip(req:Request,b:dict):
  owner=allowed(req,True)
  m=new_manifest(b);tid=m["trip"]["id"]
  with db() as c:save(c,owner,m,{"notes":{},"checks":{}},{})
  return {"id":tid}
 @app.get("/api/personal/trips/{tid}")
 def get_trip(tid:str,req:Request):
  owner=allowed(req)
  with db() as c:
   r=load(c,owner,tid);m,state,files=read_archive(r["archive"])
   return {"manifest":m,"state":state,"revision":r["revision"]}
 @app.get("/api/personal/trips/{tid}/cover-image")
 def cover_image(tid:str,req:Request):
  owner=allowed(req)
  with db() as c:
   r=load(c,owner,tid);m,_,_=read_archive(r["archive"])
  image=m.get("cover")
  if not image:fail("Copertina non disponibile",404)
  return Response(base64.b64decode(image["jpeg"],validate=True),media_type="image/jpeg")
 @app.put("/api/personal/trips/{tid}")
 def update_trip(tid:str,req:Request,b:dict):
  owner=allowed(req,True)
  m=b.get("manifest");state=b.get("state");rev=b.get("revision")
  if not isinstance(m,dict) or not isinstance(m.get("trip"),dict) or m["trip"].get("id")!=tid or type(rev)!=int:fail("Modifica non valida")
  with db() as c:
   r=load(c,owner,tid);_,_,files=read_archive(r["archive"])
   return {"revision":save(c,owner,m,state,files,rev)}
 @app.get("/api/personal/exchange-rates")
 def personal_exchange_rates(req:Request):
  allowed(req)
  return tools.exchange_rates()
 @app.post("/api/personal/trips/{tid}/expenses/convert")
 def convert_expenses(tid:str,req:Request,b:dict):
  owner=allowed(req,True);rev=b.get("revision")
  quote=tools.exchange_rates()
  with db() as c:
   r=load(c,owner,tid)
   if type(rev)!=int or r["revision"]!=rev:fail("Il viaggio è stato modificato: ricaricare",409)
   m,state,files=read_archive(r["archive"])
   count=tools.apply_exchange_rates(m,quote)
   revision=save(c,owner,m,state,files,rev) if count else rev
   return {"revision":revision,"converted":count,"date":quote["date"]}
 @app.post("/api/personal/trips/{tid}/expenses/delete")
 def delete_expense(tid:str,req:Request,b:dict):
  owner=allowed(req,True)
  with db() as c:
   r=load(c,owner,tid);rev=b.get("revision")
   if type(rev)!=int or r["revision"]!=rev:fail("Il viaggio è stato modificato: ricaricare",409)
   m,state,files=read_archive(r["archive"])
   tools.remove_expense(m,b.get("index"),files)
   return {"revision":save(c,owner,m,state,files,rev)}
 @app.post("/api/personal/trips/{tid}/documents")
 def upload_doc(tid:str,req:Request,file:UploadFile=File(...)):
  owner=allowed(req,True)
  name=file.filename or ""
  raw=file.file.read(LIMIT+1)
  if not NAME.fullmatch(name) or len(raw)>LIMIT or not raw.startswith(b"%PDF-"):fail("Caricare un PDF valido (massimo 32 MB)")
  with db() as c:
   r=load(c,owner,tid);m,state,files=read_archive(r["archive"])
   if name in files:fail("Documento già presente",409)
   files[name]=raw;m.setdefault("documents",[]).append({"file":name,"title":name})
   return {"revision":save(c,owner,m,state,files,r["revision"])}
 @app.post("/api/personal/trips/{tid}/documents/{name}/replace")
 def replace_doc(tid:str,name:str,req:Request,revision:int,confirm_shared:bool=False,original:bool=False,file:UploadFile=File(...)):
  owner=allowed(req,True)
  new_name=file.filename or ""
  raw=file.file.read(LIMIT+1)
  if not NAME.fullmatch(new_name) or len(raw)>LIMIT or not raw.startswith(b"%PDF-"):fail("Caricare un PDF valido (massimo 32 MB)")
  with db() as c:
   r=load(c,owner,tid)
   if r["revision"]!=revision:fail("Il viaggio è stato modificato: ricaricare",409)
   m,state,files=read_archive(r["archive"])
   if name not in files:fail("Documento non trovato",404)
   if new_name!=name and new_name in files:fail("Esiste già un altro PDF con questo nome. Rinominare il nuovo file.",409)
   refs=[(section,item) for section in ("bookings","guides","expenses") for item in m.get(section,[]) if item.get("doc")==name]
   extras=[a for b in m.get("bookings",[]) for a in b.get("attachments",[]) if a["file"]==name]
   if len(refs)+len(extras)>1 and not confirm_shared:fail("Il documento è condiviso da più elementi. Confermare la sostituzione per tutti.",409)
   for section,item in refs:
    item["doc"]=new_name
    if section=="bookings" and original:item["original"]=True
   for a in extras:a["file"]=new_name
   for item in m.get("documents",[]):
    if item.get("file")==name:
     item["file"]=new_name
     if item.get("title")==name:item["title"]=new_name
   if new_name!=name:del files[name]
   files[new_name]=raw
   return {"revision":save(c,owner,m,state,files,revision),"file":new_name,"linked":len(refs)+len(extras)}
 @app.get("/api/personal/trips/{tid}/documents/{name}")
 def download_doc(tid:str,name:str,req:Request):
  owner=allowed(req)
  with db() as c:
   r=load(c,owner,tid);_,_,files=read_archive(r["archive"])
   if name not in files:fail("Documento non trovato",404)
   from urllib.parse import quote
   return Response(files[name],media_type="application/pdf",headers={"Content-Disposition":"inline; filename*=UTF-8''"+quote(name,safe=""),"Content-Security-Policy":"sandbox"})
 @app.post("/api/personal/trips/{tid}/cover")
 def cover(tid:str,req:Request,file:UploadFile=File(...)):
  owner=allowed(req,True)
  image=tools.photo(file.file.read(5*1024*1024+1))
  with db() as c:
   r=load(c,owner,tid);m,state,files=read_archive(r["archive"])
   m["cover"]=image
   return {"revision":save(c,owner,m,state,files,r["revision"])}
 def service(owner,name):
  with db() as c:r=c.execute("SELECT secret FROM travel_services WHERE owner=? AND name=?",(owner,name)).fetchone()
  if not r:return ""
  try:return tools.email_intake._cipher(data_path).decrypt(r["secret"].encode()).decode()
  except Exception:fail("Chiave del servizio non leggibile",500)
 def mobile_geocode(owner,query):
  key=service(owner,"geoapify")
  if not key:fail("Configura la chiave Geoapify in Servizi Viaggi")
  return tools.geocode(query,key)
 @app.get("/api/personal/services")
 def services(req:Request):
  owner=allowed(req)
  with db() as c:names={r[0] for r in c.execute("SELECT name FROM travel_services WHERE owner=?",(owner,))}
  return {"geoapify_configured":"geoapify" in names}
 @app.post("/api/personal/services")
 def save_services(req:Request,b:dict):
  owner=allowed(req,True)
  updates={}
  for name in ("geoapify",):
   key=b.get(name)
   if key is None or key=="":continue
   updates[name]=tools.email_intake._cipher(data_path).encrypt(tools.service_key(key.strip() if isinstance(key,str) else key).encode()).decode()
  remove=b.get("remove",[])
  if not isinstance(remove,list) or any(x not in ("geoapify",) for x in remove):fail("Servizio non valido")
  with db() as c:
   for name,value in updates.items():c.execute("INSERT OR REPLACE INTO travel_services(owner,name,secret) VALUES(?,?,?)",(owner,name,value))
   for name in remove:c.execute("DELETE FROM travel_services WHERE owner=? AND name=?",(owner,name))
  return {"ok":True}
 def assign_photo(m,target,image):
  if target=="cover":m["cover"]=image;return
  if target not in {"day:"+d["date"] for d in m.get("days",[])}|{"booking:"+b["id"] for b in m.get("bookings",[])}:fail("Tappa non trovata")
  m.setdefault("travel_photos",{})[target]=image
 @app.post("/api/personal/trips/{tid}/photo/upload")
 def upload_photo(tid:str,req:Request,target:str="cover",file:UploadFile=File(...)):
  owner=allowed(req,True);image=tools.photo(file.file.read(5*1024*1024+1))
  with db() as c:
   r=load(c,owner,tid);m,state,files=read_archive(r["archive"])
   assign_photo(m,target,image)
   return {"revision":save(c,owner,m,state,files,r["revision"])}
 @app.get("/api/personal/trips/{tid}/weather-preference")
 def get_weather_preference(tid:str,req:Request):
  owner=allowed(req)
  with db() as c:
   load(c,owner,tid)
   return travel_weather.preference(c,owner,tid)
 @app.post("/api/personal/trips/{tid}/weather-preference")
 def set_weather_preference(tid:str,req:Request,b:dict):
  owner=allowed(req,True)
  with db() as c:
   load(c,owner,tid)
   return travel_weather.save_preference(c,owner,tid,b)
 @app.post("/api/personal/weather/search")
 def weather_search(req:Request,b:dict):
  allowed(req,True)
  from . import travel_weather
  return travel_weather.search(b)
 @app.post("/api/personal/weather/forecast")
 def weather_forecast(req:Request,b:dict):
  allowed(req,True)
  from . import travel_weather
  return travel_weather.forecast(b)
 @app.post("/api/personal/geocode")
 def geocode(req:Request,b:dict):
  owner=allowed(req,True)
  key=service(owner,"geoapify") or b.get("key")
  if not key:fail("Configura la chiave Geoapify in Servizi Viaggi")
  return tools.geocode(b.get("query"),key)
 @app.post("/api/personal/trips/{tid}/route")
 def calculate_route(tid:str,req:Request,b:dict):
  owner=allowed(req,True)
  with db() as c:
   r=load(c,owner,tid);m,_,_=read_archive(r["archive"])
   day=next((d for d in m.get("days",[]) if d["date"]==b.get("date")),None)
   if day is None:fail("Giornata non trovata",404)
   points=[resolve_route_point(m,p) for p in day.get("route_points",[])]
   if any(p is None for p in points):fail("Un luogo collegato non è più disponibile: aggiorna la Roadmap")
   mode=day.get("route_mode","drive")
  key=service(owner,"geoapify")
  if not key:fail("Configura la chiave Geoapify in Servizi Viaggi")
  return tools.route(points,mode,key)
 @app.get("/api/personal/trips/{tid}/documents/{name}/text")
 def pdf_text(tid:str,name:str,req:Request):
  owner=allowed(req)
  with db() as c:
   r=load(c,owner,tid);_,_,files=read_archive(r["archive"])
   if name not in files:fail("Documento non trovato",404)
   raw=files[name]
  return {"text":tools.pdf_text(raw)}
 @app.post("/api/personal/analyze-booking")
 def analyze_booking(req:Request,b:dict):
  allowed(req,True)
  if user(req)["role"]!="admin":fail("Analisi AI disponibile all'amministratore",403)
  return tools.analyze_booking(data_path,b.get("text"))
 @app.get("/api/personal/trips/{tid}/export")
 def export_trip(tid:str,req:Request,include_timeline:bool=False):
  owner=allowed(req)
  with db() as c:
   r=load(c,owner,tid)
   return Response(export_bundle(c,owner,r,include_timeline),media_type="application/zip",headers={"Content-Disposition":'attachment; filename="viaggio_'+tid+'.zip"'})
