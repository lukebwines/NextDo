"""Device-scoped travel API. Pairing requires an unlocked web account."""
from . import travel_timeline
import hashlib,secrets,re,time,json,io,zipfile,hmac,base64,math
from datetime import date
from fastapi import Request,HTTPException
from fastapi.responses import Response,JSONResponse
from argon2.exceptions import VerificationError

def fail(code,message):raise HTTPException(code,message)
def digest(value):return hashlib.sha256(value.encode()).hexdigest()
def token():return secrets.token_urlsafe(32)
def raw_token(value):
 if not isinstance(value,str) or not re.fullmatch(r"[A-Za-z0-9_-]{43}",value):fail(401,"Credenziale non valida")
 return digest(value)

def register(app,*,db,mutex,conn,allowed,ph,load,read_archive,save,new_manifest,limit,import_bundle,export_bundle,template_catalog,map_tile,data_path,geocode,calculate_route):
 with db() as c:
  c.executescript("""CREATE TABLE IF NOT EXISTS mobile_pairings(code_hash TEXT PRIMARY KEY,owner TEXT NOT NULL,expires REAL NOT NULL);
  CREATE TABLE IF NOT EXISTS mobile_devices(id TEXT PRIMARY KEY,owner TEXT NOT NULL,label TEXT NOT NULL,token_hash TEXT NOT NULL UNIQUE,expires REAL NOT NULL,created REAL NOT NULL,revoked INTEGER DEFAULT 0);
  CREATE TABLE IF NOT EXISTS mobile_sessions(token_hash TEXT PRIMARY KEY,device_id TEXT NOT NULL,expires REAL NOT NULL);
  CREATE TABLE IF NOT EXISTS mobile_trust(device_id TEXT PRIMARY KEY,token_hash TEXT NOT NULL,expires REAL NOT NULL);
  CREATE TABLE IF NOT EXISTS private_alert_tokens(device_id TEXT PRIMARY KEY,token_hash TEXT UNIQUE NOT NULL);
  """)
 def active(owner):
  with conn() as c:
   row=c.execute("SELECT 1 FROM personal_identities p JOIN users u ON u.id=p.user_id WHERE p.owner=? AND u.active=1",(owner,)).fetchone()
  if not row:fail(401,"Account non disponibile")
 def clean(c):
  now=time.time()
  c.execute("DELETE FROM mobile_pairings WHERE expires<=?",(now,))
  c.execute("DELETE FROM mobile_sessions WHERE expires<=?",(now,))
  c.execute("DELETE FROM mobile_trust WHERE expires<=?",(now,))
 def auth(req,session=True):
  h=req.headers.get("authorization","")
  if not h.startswith("Bearer "):fail(401,"Accesso dispositivo richiesto")
  hashed=raw_token(h[7:])
  with db() as c:
   if session:
    row=c.execute("SELECT d.* FROM mobile_sessions s JOIN mobile_devices d ON d.id=s.device_id WHERE s.token_hash=? AND s.expires>? AND d.expires>? AND d.revoked=0",(hashed,time.time(),time.time())).fetchone()
   else:row=c.execute("SELECT * FROM mobile_devices WHERE token_hash=? AND expires>? AND revoked=0",(hashed,time.time())).fetchone()
  if not row:fail(401,"Sessione scaduta o dispositivo revocato")
  active(row["owner"])
  return row
 from . import private_items
 with conn() as c:private_items.ensure(c)
 private_items.register(app,conn,allowed,lambda req,write:auth(req)["owner"],data_path)
 from . import private_alerts
 private_alerts.register(app,db,conn,auth,active,token,digest,raw_token)
 travel_timeline.register(app,db=db,allowed=allowed,auth=auth,load=load,map_tile=map_tile)
 @app.get('/api/mobile/v1/assistant-link')
 def assistant_pref(req:Request):
  from . import assistant_link
  owner=auth(req)['owner']
  with conn() as c:
   row=c.execute('SELECT u.id FROM personal_identities p JOIN users u ON u.id=p.user_id WHERE p.owner=? AND u.active=1',(owner,)).fetchone()
   if not row:fail(401,'Account non disponibile')
   return assistant_link.get(c,row['id'])
 @app.get("/api/personal/mobile/devices")
 def devices(req:Request):
  owner=allowed(req)
  with db() as c:return [dict(r) for r in c.execute("SELECT id,label,expires,created,revoked FROM mobile_devices WHERE owner=? ORDER BY created DESC",(owner,))]
 @app.post("/api/personal/mobile/pair")
 def create_pair(req:Request):
  owner=allowed(req,True);raw=token()
  with db() as c:
   clean(c);c.execute("DELETE FROM mobile_pairings WHERE owner=?",(owner,))
   c.execute("INSERT INTO mobile_pairings VALUES(?,?,?)",(digest(raw),owner,time.time()+300))
  return {"code":raw,"expires_in":300}
 @app.post("/api/personal/mobile/devices/{device_id}/revoke")
 def revoke(device_id:str,req:Request):
  owner=allowed(req,True)
  with db() as c:
   r=c.execute("UPDATE mobile_devices SET revoked=1 WHERE id=? AND owner=?",(device_id,owner))
   if not r.rowcount:fail(404,"Dispositivo non trovato")
   c.execute("DELETE FROM mobile_sessions WHERE device_id=?",(device_id,))
   c.execute("DELETE FROM mobile_trust WHERE device_id=?",(device_id,))
   c.execute("DELETE FROM private_alert_tokens WHERE device_id=?",(device_id,))
  return {"ok":True}
 @app.post("/api/mobile/v1/pair")
 def pair(b:dict):
  hashed=raw_token(b.get("code"));label=b.get("label","Android")
  if not isinstance(label,str) or not label.strip() or len(label)>80:fail(400,"Nome dispositivo non valido")
  with db() as c:r=c.execute("SELECT owner FROM mobile_pairings WHERE code_hash=? AND expires>?",(hashed,time.time())).fetchone()
  if not r:fail(401,"Codice scaduto o non valido")
  owner=r["owner"];active(owner)
  raw=token();device=secrets.token_hex(16);now=time.time()
  with db() as c:
   clean(c)
   if not c.execute("DELETE FROM mobile_pairings WHERE code_hash=? AND owner=? AND expires>?",(hashed,owner,now)).rowcount:fail(401,"Codice già utilizzato")
   c.execute("INSERT INTO mobile_devices(id,owner,label,token_hash,expires,created) VALUES(?,?,?,?,?,?)",(device,owner,label.strip(),digest(raw),now+30*86400,now))
  return {"device_token":raw,"device_id":device,"expires_in":30*86400}
 @app.post("/api/mobile/v1/unlock")
 def unlock(req:Request,b:dict):
  device=auth(req,False);owner=device["owner"];pin=b.get("pin")
  if not isinstance(pin,str) or not re.fullmatch(r"[0-9]{4,12}",pin):fail(400,"PIN da 4 a 12 cifre richiesto")
  error=None;raw=token();remember=token() if b.get("remember") is True else None
  with db() as c:
   r=c.execute("SELECT * FROM pins WHERE owner=?",(owner,)).fetchone()
   if not r:fail(403,"Impostare il PIN dall'area personale web")
   if r["blocked_until"]>time.time():error=(429,"Troppi tentativi. Riprovare tra 5 minuti")
   else:
    try:ok=ph.verify(r["pin"],pin)
    except VerificationError:ok=False
    if not ok:
     n=r["attempts"]+1
     c.execute("UPDATE pins SET attempts=?,blocked_until=? WHERE owner=?",(0 if n>=5 else n,time.time()+300 if n>=5 else 0,owner))
     error=(403,"PIN non corretto")
    else:
     c.execute("UPDATE pins SET attempts=0,blocked_until=0 WHERE owner=?",(owner,))
     clean(c)
     if not c.execute("SELECT 1 FROM mobile_devices WHERE id=? AND revoked=0 AND expires>?",(device["id"],time.time())).fetchone():fail(401,"Dispositivo non autorizzato")
     if remember:
      c.execute("INSERT OR REPLACE INTO mobile_trust VALUES(?,?,?)",(device["id"],digest(remember),min(device["expires"],time.time()+30*86400)))
     else:c.execute("DELETE FROM mobile_trust WHERE device_id=?",(device["id"],))
     c.execute("DELETE FROM mobile_sessions WHERE device_id=?",(device["id"],))
     c.execute("INSERT INTO mobile_sessions VALUES(?,?,?)",(digest(raw),device["id"],time.time()+300))
  if error:fail(*error)
  result={"session_token":raw,"expires_in":300}
  if remember:result["remember_token"]=remember
  return result
 @app.post("/api/mobile/v1/resume")
 def resume(req:Request,b:dict):
  device=auth(req,False);hashed=raw_token(b.get("remember_token"));raw=token()
  with db() as c:
   clean(c)
   row=c.execute("SELECT t.token_hash FROM mobile_trust t JOIN mobile_devices d ON d.id=t.device_id WHERE t.device_id=? AND t.expires>? AND d.expires>? AND d.revoked=0",(device["id"],time.time(),time.time())).fetchone()
   if not row or not secrets.compare_digest(row["token_hash"],hashed):fail(401,"Verifica PIN NextDo necessaria")
   c.execute("DELETE FROM mobile_sessions WHERE device_id=?",(device["id"],))
   c.execute("INSERT INTO mobile_sessions VALUES(?,?,?)",(digest(raw),device["id"],time.time()+300))
  return {"session_token":raw,"expires_in":300}
 @app.post("/api/mobile/v1/lock")
 def lock(req:Request):
  device=auth(req)
  with db() as c:c.execute("DELETE FROM mobile_sessions WHERE device_id=?",(device["id"],))
  return {"ok":True}
 @app.get("/api/mobile/v1/appearance")
 def get_appearance(req:Request):
  from . import personal_appearance
  owner=auth(req)["owner"]
  with db() as c:return personal_appearance.get(c,owner)
 @app.post("/api/mobile/v1/appearance")
 def save_appearance(req:Request,b:dict):
  from . import personal_appearance
  owner=auth(req)["owner"]
  with db() as c:return personal_appearance.save(c,owner,b)
 @app.post("/api/mobile/v1/appearance/photo")
 def appearance_photo(req:Request,b:dict):
  from . import personal_appearance
  owner=auth(req)["owner"]
  raw=personal_appearance.decode_mobile_photo(b)
  with db() as c:return personal_appearance.save_photo(c,owner,raw)
 @app.get("/api/mobile/v1/trips")
 def trips(req:Request):
  owner=auth(req)["owner"]
  with db() as c:return [dict(x) for x in c.execute("SELECT id,title,start,end,revision FROM trips WHERE owner=? ORDER BY start DESC",(owner,))]
 @app.post("/api/mobile/v1/trips/import")
 async def import_mobile(req:Request):
  auth(req)
  if req.headers.get("content-type","").split(";")[0]!="application/zip":fail(415,"Richiesto archivio ZIP")
  raw=bytearray()
  async for chunk in req.stream():
   if len(raw)+len(chunk)>limit:fail(413,"Archivio oltre 32 MB")
   raw.extend(chunk)
  # Validate the same package format as the web import; keep blocking ZIP/SQLite off the event loop.
  from starlette.concurrency import run_in_threadpool
  def finish():
   m,state,files,timeline=read_archive(bytes(raw),with_timeline=True)
   with db() as c:
    owner=auth(req)["owner"]
    rev=import_bundle(c,owner,m,state,files,timeline)
   return {"id":m["trip"]["id"],"revision":rev}
  return await run_in_threadpool(finish)
 @app.post("/api/mobile/v1/trips")
 def create_mobile(req:Request,b:dict):
  m=new_manifest(b)
  with db() as c:
   owner=auth(req)["owner"]
   rev=save(c,owner,m,{"notes":{},"checks":{}},{})
  return {"id":m["trip"]["id"],"revision":rev}
 @app.get("/api/mobile/v1/booking-templates")
 def mobile_templates(req:Request):
  owner=auth(req)["owner"]
  with db() as c:return {"templates":template_catalog(c,owner)}
 @app.post("/api/mobile/v1/trips/{tid}/reconcile-booking")
 def reconcile_booking(tid:str,req:Request,b:dict):
  rev=b.get("revision");kind=b.get("kind");idx=b.get("index");bid=b.get("booking_id")
  if type(rev)!=int or type(idx)!=int or idx<0 or kind not in ("event","expense") or not isinstance(bid,str):fail(400,"Collegamento non valido")
  with db() as c:
   owner=auth(req)["owner"];r=load(c,owner,tid)
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"])
   if not any(x.get("id")==bid for x in m.get("bookings",[])):fail(404,"Prenotazione non trovata")
   if kind=="event":
    day=next((d for d in m.get("days",[]) if d["date"]==b.get("date")),None)
    if day is None:fail(404,"Giornata non trovata")
    rows=day.get("events",[]);key="bid"
   else:rows=m.get("expenses",[]);key="booking_id"
   if idx>=len(rows):fail(404,"Voce non trovata")
   if rows[idx].get(key):fail(409,"Voce già collegata")
   rows[idx][key]=bid
   revision=save(c,owner,m,state,files,rev)
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 # Signed, short-lived geocoding preview; no client-supplied coordinates are trusted.
 preview_secret=secrets.token_bytes(32)
 def sign_preview(data):
  raw=json.dumps(data,ensure_ascii=False,separators=(",",":")).encode()
  return base64.urlsafe_b64encode(raw).decode()+"."+hmac.new(preview_secret,raw,hashlib.sha256).hexdigest()
 def read_preview(value):
  try:
   if not isinstance(value,str) or len(value)>300000:raise ValueError()
   raw64,sig=value.split(".");raw=base64.urlsafe_b64decode(raw64)
   if not hmac.compare_digest(sig,hmac.new(preview_secret,raw,hashlib.sha256).hexdigest()):raise ValueError()
   data=json.loads(raw)
   if data["expires"]<time.time():raise ValueError()
   return data
  except (ValueError,TypeError,KeyError):fail(400,"Anteprima scaduta o non valida: ripetere la ricerca")
 def roadmap_day(m,day):
  d=next((x for x in m.get("days",[]) if x.get("date")==day),None)
  if d is None:fail(404,"Giornata non trovata")
  return d
 def has_coords(loc):
  a,b=loc.get("lat"),loc.get("lon")
  return type(a) in (int,float) and type(b) in (int,float) and math.isfinite(a) and math.isfinite(b) and -90<=a<=90 and -180<=b<=180
 def resolve_entry(m,d,e):
  point=next((x for x in d.get("route_points",[]) if x.get("id")==e.get("point_id")),None) if e.get("point_id") else None
  if e.get("point_id") and point is None:return None,None,None
  if point is not None and not point.get("booking_id") and not point.get("location_id"):return None,point,point
  bid=point.get("booking_id") if point is not None else e.get("booking_id")
  b=next((x for x in m.get("bookings",[]) if x.get("id")==bid),None)
  if b is None or re.search(r"annullat|cancellat|cancelled",str(b.get("status","")),re.I):return None,None,None
  locations=b.get("locations",[])
  lid=point.get("location_id") if point is not None else e.get("location_id")
  loc=next((x for x in locations if x.get("id")==lid),None) if lid else None
  if loc is None and not lid:
   if point is not None and len(locations)==1:loc=locations[0]
   elif not locations:loc={"label":b.get("title","Tappa"),"address":b.get("place",""),"role":"Tappa"}
  return b,loc,point
 @app.post("/api/mobile/v1/trips/{tid}/roadmap-prepare")
 def roadmap_prepare(tid:str,req:Request,b:dict):
  owner=auth(req)["owner"];rev=b.get("revision");date_value=b.get("date");refs=b.get("destinations",[])
  if type(rev)!=int or not isinstance(refs,list) or len(refs)>30 or any(not isinstance(x,dict) or set(x)-{"booking_id","location_id"} or not isinstance(x.get("booking_id"),str) or not isinstance(x.get("location_id",""),str) for x in refs):fail(400,"Destinazioni non valide")
  with db() as c:
   r=load(c,owner,tid)
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,_,_=read_archive(r["archive"])
  d=roadmap_day(m,date_value);entries=[];seen=set()
  for e in [{"point_id":p["id"]} for p in d.get("route_points",[])]+refs:
   booking,loc,point=resolve_entry(m,d,e)
   if loc is None:continue
   key=(booking["id"],loc.get("id","")) if booking else ("",point["id"])
   if key in seen:continue
   seen.add(key);entries.append((e,loc,booking))
  if len(entries)>30:fail(400,"Massimo 30 tappe")
  rows=[]
  for e,loc,booking in entries:
   query=loc.get("address") or loc.get("place") or (booking or {}).get("place") or loc.get("label")
   if has_coords(loc):results=[{k:loc[k] for k in ("lat","lon","map","source","geocoded_address") if k in loc}]
   elif query:results=geocode(owner,query)
   else:results=[]
   rows.append({"ref":e,"label":loc.get("label","Tappa"),"results":results})
  payload={"owner":owner,"tid":tid,"date":date_value,"revision":rev,"expires":time.time()+300,"rows":rows}
  return {"preview":sign_preview(payload),"rows":[{"label":x["label"],"results":x["results"]} for x in rows]}
 @app.post("/api/mobile/v1/trips/{tid}/roadmap-apply")
 def roadmap_apply(tid:str,req:Request,b:dict):
  owner=auth(req)["owner"];data=read_preview(b.get("preview"));choices=b.get("choices")
  if data["owner"]!=owner or data["tid"]!=tid:fail(403,"Anteprima non autorizzata")
  rows=data["rows"]
  if not isinstance(choices,list) or len(choices)!=len(rows):fail(400,"Selezioni non valide")
  for row,choice in zip(rows,choices):
   n=len(row["results"])
   if type(choice)!=int or (n==0 and choice!=-1) or (n>0 and not 0<=choice<n):fail(400,"Selezione non valida")
  with db() as c:
   r=load(c,owner,tid);rev=data["revision"]
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"]);d=roadmap_day(m,data["date"])
   points=d.setdefault("route_points",[]);changed=False
   for row,choice in zip(rows,choices):
    if choice<0:continue
    booking,loc,point=resolve_entry(m,d,row["ref"])
    if loc is None:continue
    candidate=row["results"][choice]
    if not has_coords(candidate):fail(400,"Coordinate non valide")
    if booking is not None and not loc.get("id"):
     loc["id"]="loc-"+secrets.token_hex(8);booking.setdefault("locations",[]).append(loc);changed=True
    if not has_coords(loc):
     loc["lat"]=candidate["lat"];loc["lon"]=candidate["lon"]
     for k in ("map","source"):
      if candidate.get(k):loc[k]=candidate[k]
     if candidate.get("address"):loc["geocoded_address"]=candidate["address"]
     changed=True
    if booking is not None:
     if point is not None and point.get("location_id")!=loc["id"]:
      point["location_id"]=loc["id"];changed=True
     elif point is None and not any(p.get("booking_id")==booking["id"] and p.get("location_id")==loc["id"] for p in points):
      if len(points)>=30:fail(400,"Massimo 30 tappe")
      points.append({**loc,"id":"loc-"+secrets.token_hex(8),"booking_id":booking["id"],"location_id":loc["id"],"reached":False});changed=True
   revision=save(c,owner,m,state,files,rev) if changed else rev
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 @app.post("/api/mobile/v1/trips/{tid}/roadmap-route")
 def roadmap_route(tid:str,req:Request,b:dict):
  owner=auth(req)["owner"]
  with db() as c:
   r=load(c,owner,tid)
   if type(b.get("revision"))!=int or r["revision"]!=b["revision"]:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,_,_=read_archive(r["archive"])
  d=roadmap_day(m,b.get("date"))
  from .personal_trips import resolve_route_point
  points=[resolve_route_point(m,p) for p in d.get("route_points",[])]
  if not 2<=len(points)<=15 or any(p is None or not has_coords(p) for p in points):fail(400,"Occorrono da 2 a 15 tappe con coordinate confermate")
  for i,p in enumerate(points):
   for q in points[i+1:]:
    a=math.radians(q["lat"]-p["lat"]);b_lon=math.radians(q["lon"]-p["lon"])
    h=math.sin(a/2)**2+math.cos(math.radians(p["lat"]))*math.cos(math.radians(q["lat"]))*math.sin(b_lon/2)**2
    if 2*6371000*math.asin(math.sqrt(min(1,max(0,h))))>250000:fail(400,"Le tappe appartengono ad aree geografiche distanti")
  return calculate_route(owner,points,d.get("route_mode","drive"))
 @app.post("/api/mobile/v1/trips/{tid}/roadmap-edit")
 def roadmap_edit(tid:str,req:Request,b:dict):
  rev=b.get("revision");action=b.get("action")
  if type(rev)!=int or action not in ("add","move","remove","add_manual","edit_manual","mode","edit_location","add_location"):fail(400,"Modifica Roadmap non valida")
  with db() as c:
   owner=auth(req)["owner"];r=load(c,owner,tid)
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"])
   day=next((d for d in m.get("days",[]) if d["date"]==b.get("date")),None)
   if day is None:fail(404,"Giornata non trovata")
   points=day.setdefault("route_points",[])
   if action=="mode":
    if b.get("mode") not in ("drive","walk","bicycle"):fail(400,"Modalità non valida")
    day["route_mode"]=b["mode"]
   elif action in ("edit_location","add_location"):
    booking=next((x for x in m.get("bookings",[]) if x.get("id")==b.get("booking_id")),None)
    if booking is None:fail(404,"Prenotazione non trovata")
    fields=b.get("fields")
    if not isinstance(fields,dict) or set(fields)-{"label","address","role","code","time","notes"} or not isinstance(fields.get("label"),str) or not fields["label"].strip() or any(not isinstance(v,str) or len(v)>500 for v in fields.values()):fail(400,"Campi luogo non validi")
    if type(b.get("reset_geo",False))!=bool:fail(400,"Opzione coordinate non valida")
    locations=booking.setdefault("locations",[])
    if action=="add_location":
     if len(locations)>=30:fail(400,"Massimo 30 luoghi per prenotazione")
     locations.append({"id":"loc-"+secrets.token_hex(8),**{k:v.strip() for k,v in fields.items()}})
    else:
     loc=next((x for x in locations if x.get("id")==b.get("location_id")),None)
     if loc is None:fail(404,"Luogo non trovato")
     if b.get("reset_geo") or ("address" in fields and loc.get("address","")!=fields["address"].strip()):
      for k in ("lat","lon","map","source","geocoded_address"):loc.pop(k,None)
     loc.update({k:v.strip() for k,v in fields.items()})
   elif action in ("add_manual","edit_manual"):
    label=b.get("label");address=b.get("address","")
    if not isinstance(label,str) or not label.strip() or len(label)>500 or not isinstance(address,str) or len(address)>500:fail(400,"Nome o indirizzo non valido")
    if action=="add_manual":
     if len(points)>=30:fail(400,"Massimo 30 tappe")
     points.append({"id":"loc-"+secrets.token_hex(8),"role":"Tappa","label":label.strip(),"address":address.strip(),"reached":False})
    else:
     point=next((x for x in points if x.get("id")==b.get("id")),None)
     if point is None or point.get("booking_id") or point.get("location_id"):fail(400,"Tappa libera non disponibile")
     if point.get("address","")!=address.strip():
      for k in ("lat","lon","map","source","geocoded_address"):point.pop(k,None)
     point.update(label=label.strip(),address=address.strip())
   elif action=="add":
    booking=next((x for x in m.get("bookings",[]) if x.get("id")==b.get("booking_id")),None)
    loc=next((x for x in booking.get("locations",[]) if x.get("id")==b.get("location_id")),None) if booking else None
    if loc is None or re.search(r"annullat|cancellat|cancelled",str(booking.get("status","")),re.I):fail(404,"Luogo non trovato")
    if any(p.get("booking_id")==booking["id"] and p.get("location_id")==loc["id"] for p in points):fail(409,"Luogo già presente nella sequenza")
    if len(points)>=30:fail(400,"Massimo 30 tappe")
    points.append({**loc,"id":"loc-"+secrets.token_hex(8),"booking_id":booking["id"],"location_id":loc["id"],"reached":False})
   else:
    index=next((i for i,p in enumerate(points) if p.get("id")==b.get("id")),None)
    if index is None:fail(404,"Tappa non trovata")
    if action=="remove":points.pop(index)
    else:
     delta=b.get("delta")
     if type(delta)!=int or delta not in (-1,1) or not 0<=index+delta<len(points):fail(400,"Spostamento non valido")
     points[index],points[index+delta]=points[index+delta],points[index]
   revision=save(c,owner,m,state,files,rev)
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 @app.post("/api/mobile/v1/trips/{tid}/roadmap-progress")
 def roadmap_progress(tid:str,req:Request,b:dict):
  rev=b.get("revision");reached=b.get("reached");ident=b.get("id")
  if type(rev)!=int or type(reached)!=bool or not isinstance(ident,str):fail(400,"Stato tappa non valido")
  with db() as c:
   owner=auth(req)["owner"];r=load(c,owner,tid)
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"])
   day=next((d for d in m.get("days",[]) if d["date"]==b.get("date")),None)
   point=next((p for p in day.get("route_points",[]) if p.get("id")==ident),None) if day else None
   if point is None:fail(404,"Tappa non trovata")
   point["reached"]=reached
   revision=save(c,owner,m,state,files,rev)
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 @app.post("/api/mobile/v1/trips/{tid}/edit")
 def edit_mobile(tid:str,req:Request,b:dict):
  rev=b.get("revision");kind=b.get("kind");fields=b.get("fields")
  if type(rev)!=int or not isinstance(fields,dict):fail(400,"Modifica non valida")
  if kind!="booking" and ("template_id" in b or "specific_fields" in b):fail(400,"Campi riservati alle prenotazioni")
  allowed_fields={"trip":{"title","subtitle"},"day":{"place","headline","description"},"event":{"time","title","details"},"booking":{"title","type","date","place","status","ref","price"},"budget":{"amount","currency"},"expense":{"title","date","amount","currency","category","status","base_amount","base_currency","booking_id","doc","notes"}}
  if not isinstance(kind,str) or kind not in allowed_fields or not fields or set(fields)-allowed_fields[kind]:fail(400,"Campi non modificabili")
  if any(not isinstance(v,str) or len(v)>20000 or "\x00" in v for v in fields.values()):fail(400,"Testo non valido")
  with db() as c:
   owner=auth(req)["owner"];r=load(c,owner,tid)
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"])
   if kind=="trip":target=m["trip"]
   elif kind=="budget":target=m.setdefault("budget",{})
   elif kind=="expense":
    expenses=m.setdefault("expenses",[]);idx=b.get("index")
    if idx is None:
     target={};expenses.append(target)
    elif type(idx)==int and 0<=idx<len(expenses):target=expenses[idx]
    else:fail(404,"Spesa non trovata")
   elif kind in ("day","event"):
    day=next((d for d in m.get("days",[]) if d["date"]==b.get("date")),None)
    if day is None:fail(404,"Giornata non trovata")
    if kind=="day":target=day
    else:
     events=day.setdefault("events",[]);idx=b.get("index")
     if idx is None:
      target={};events.append(target)
     elif type(idx)==int and 0<=idx<len(events):target=events[idx]
     else:fail(404,"Evento non trovato")
   else:
    bookings=m.setdefault("bookings",[]);ident=b.get("id")
    if ident is None:
     target={"id":"booking-"+secrets.token_hex(8),"lines":[],"fields":[],"locations":[]}
     bookings.append(target)
    else:
     target=next((x for x in bookings if x["id"]==ident),None)
     if target is None:fail(404,"Prenotazione non trovata")
   if kind=="booking":
    if "template_id" in b:
     selected=b["template_id"]
     if not isinstance(selected,str):fail(400,"Tipologia non valida")
     model=next((x for x in template_catalog(c,owner) if x["id"]==selected),None)
     if model is None:fail(409,"Tipologia non più disponibile: riaprire la prenotazione")
     target.update(kind=model["id"],template_label=model["label"],template_icon=model["icon"])
     if not fields.get("type") and not target.get("type"):fields["type"]=model["label"]
    if "specific_fields" in b:
     pairs=b["specific_fields"]
     if not isinstance(pairs,list) or len(pairs)>200:fail(400,"Campi specifici non validi")
     for pair in pairs:
      if not isinstance(pair,list) or len(pair)!=2 or any(not isinstance(x,str) or len(x)>20000 or "\x00" in x for x in pair):fail(400,"Campo specifico non valido")
      if not pair[0].strip() and pair not in target.get("fields",[]):fail(400,"Nome campo obbligatorio")
     target["fields"]=pairs
   if kind in ("budget","expense"):
    for key in ("currency","base_currency"):
     if key in fields:fields[key]=fields[key].strip().upper()
    for key in ("amount","base_amount"):
     if key in fields:fields[key]=fields[key].strip().replace(",",".")
   if kind=="expense" and any(k in fields and str(target.get(k,""))!=fields[k] for k in ("amount","currency","base_amount","base_currency")):
    target.pop("fx_date",None);target.pop("fx_source",None)
   target.update(fields)
   if kind in ("trip","event","booking","expense") and not str(target.get("title","")).strip():fail(400,"Titolo obbligatorio")
   revision=save(c,owner,m,state,files,rev)
   catalog=template_catalog(c,owner)
  return {"revision":revision,"manifest":m,"state":state,"templates":catalog}

 from . import flight_status
 flight_status.register(app,db,load,read_archive,save,template_catalog,lambda req:allowed(req,True),lambda req:auth(req)["owner"])
 @app.get("/api/mobile/v1/trips/{tid}")
 def trip(tid:str,req:Request):
  owner=auth(req)["owner"]
  with db() as c:
   r=load(c,owner,tid);m,state,_=read_archive(r["archive"])
   return {"manifest":m,"state":state,"revision":r["revision"],"templates":template_catalog(c,owner)}
 def catalog_bytes(c,owner):
  return json.dumps(template_catalog(c,owner),ensure_ascii=False,sort_keys=True,separators=(",",":")).encode("utf-8")
 def snapshot(c,owner,r,include_timeline,catalog=None):
  # Hash canonical stored content, not the re-generated ZIP (ZIP timestamps vary).
  h=hashlib.sha256()
  h.update(str(r["revision"]).encode()+b"\n")
  h.update(hashlib.sha256(r["archive"]).digest())
  if include_timeline:
   row=c.execute("SELECT data FROM trip_timeline WHERE owner=? AND trip_id=?",(owner,r["id"])).fetchone()
   h.update(b"timeline\n"+hashlib.sha256(row["data"].encode()).digest() if row else b"no-timeline")
  if catalog is not None:h.update(b"catalog\n"+hashlib.sha256(catalog).digest())
  return h.hexdigest()
 @app.get("/api/mobile/v1/trips/{tid}/offline-state")
 def offline_state(tid:str,req:Request,include_catalog:bool=False):
  owner=auth(req)["owner"]
  with db() as c:
   r=load(c,owner,tid)
   return JSONResponse({"id":tid,"revision":r["revision"],"snapshot":snapshot(c,owner,r,True,catalog_bytes(c,owner) if include_catalog else None)},headers={"Cache-Control":"no-store"})
 @app.get("/api/mobile/v1/trips/{tid}/offline")
 def offline(tid:str,req:Request,include_timeline:bool=False,include_catalog:bool=False):
  owner=auth(req)["owner"]
  with db() as c:
   r=load(c,owner,tid)
   raw=export_bundle(c,owner,r,include_timeline)
   catalog=catalog_bytes(c,owner) if include_catalog else None
   if catalog is not None:
    out=io.BytesIO(raw)
    with zipfile.ZipFile(out,"a",zipfile.ZIP_DEFLATED) as z:
     if len(z.infolist())>=180 or sum(i.file_size for i in z.infolist())+len(catalog)>120*1024*1024:fail(413,"Archivio offline troppo grande")
     z.writestr("booking-templates.json",catalog)
    raw=out.getvalue()
    if len(raw)>limit:fail(413,"Archivio offline oltre 32 MB")
   return Response(raw,media_type="application/zip",headers={"Cache-Control":"no-store","X-NextDo-Revision":str(r["revision"]),"X-NextDo-Snapshot":snapshot(c,owner,r,include_timeline,catalog),"X-NextDo-Archive-SHA256":hashlib.sha256(raw).hexdigest()})
 @app.get("/api/mobile/v1/trips/{tid}/weather-preference")
 def get_weather_preference(tid:str,req:Request):
  from . import travel_weather
  owner=auth(req)["owner"]
  with db() as c:
   load(c,owner,tid)
   return travel_weather.preference(c,owner,tid)
 @app.post("/api/mobile/v1/trips/{tid}/weather-preference")
 def set_weather_preference(tid:str,req:Request,b:dict):
  from . import travel_weather
  owner=auth(req)["owner"]
  with db() as c:
   load(c,owner,tid)
   return travel_weather.save_preference(c,owner,tid,b)
 @app.post("/api/mobile/v1/weather/search")
 def weather_search(req:Request,b:dict):
  auth(req)
  from . import travel_weather
  return travel_weather.search(b)
 @app.post("/api/mobile/v1/weather/forecast")
 def weather_forecast(req:Request,b:dict):
  auth(req)
  from . import travel_weather
  return travel_weather.forecast(b)
 @app.get("/api/mobile/v1/exchange-rates")
 def exchange_rates_mobile(req:Request):
  from . import personal_travel_tools as tools
  auth(req)
  return tools.exchange_rates()
 @app.post("/api/mobile/v1/trips/{tid}/expenses/sync")
 def sync_expenses(tid:str,req:Request,b:dict):
  """Append only, idempotent even after an acknowledged expense is deleted."""
  from . import personal_travel_tools as tools
  owner=auth(req)["owner"];entries=b.get("entries")
  if not isinstance(entries,list) or not 1<=len(entries)<=100:fail(400,"Coda spese non valida")
  accepted=[];seen=set()
  for entry in entries:
   if not isinstance(entry,dict) or set(entry)!={"id","fields"}:fail(400,"Voce coda non valida")
   key=entry["id"];fields=entry["fields"]
   if not isinstance(key,str) or not re.fullmatch(r"[a-f0-9]{32}",key) or key in seen:fail(400,"Identificativo coda non valido")
   seen.add(key)
   if not isinstance(fields,dict) or set(fields)-{"title","date","amount","currency","category","status","notes","base_amount","base_currency","booking_id","doc"} or any(not isinstance(v,str) or len(v)>20000 or "\x00" in v for v in fields.values()) or not fields.get("title","").strip():fail(400,"Spesa non valida")
   for k in ("currency","base_currency"):
    if k in fields:fields[k]=fields[k].strip().upper()
   for k in ("amount","base_amount"):
    if k in fields:fields[k]=fields[k].strip().replace(",",".")
   tools.validate_expense(fields)
  with db() as c:
   r=load(c,owner,tid);m,state,files=read_archive(r["archive"])
   ledger=m.setdefault("expense_sync_ids",[]);expenses=m.setdefault("expenses",[]);changed=False
   for entry in entries:
    key=entry["id"]
    if key not in ledger:
     if len(ledger)>=200:fail(409,"Limite sincronizzazione raggiunto; contattare assistenza")
     expenses.append(entry["fields"]);ledger.append(key);changed=True
    accepted.append(key)
   revision=save(c,owner,m,state,files,r["revision"]) if changed else r["revision"]
   return {"revision":revision,"accepted":accepted,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 @app.post("/api/mobile/v1/trips/{tid}/expenses/convert")
 def convert_expenses_mobile(tid:str,req:Request,b:dict):
  from . import personal_travel_tools as tools
  owner=auth(req)["owner"];rev=b.get("revision")
  quote=tools.exchange_rates()
  with db() as c:
   r=load(c,owner,tid)
   if type(rev)!=int or r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"])
   count=tools.apply_exchange_rates(m,quote)
   revision=save(c,owner,m,state,files,rev) if count else rev
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner),"converted":count}
 @app.post("/api/mobile/v1/trips/{tid}/expenses/delete")
 def delete_expense_mobile(tid:str,req:Request,b:dict):
  from . import personal_travel_tools as tools
  owner=auth(req)["owner"]
  with db() as c:
   r=load(c,owner,tid);rev=b.get("revision")
   if type(rev)!=int or r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"])
   tools.remove_expense(m,b.get("index"),files)
   revision=save(c,owner,m,state,files,rev)
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 @app.post("/api/mobile/v1/trips/{tid}/expenses/receipt")
 def receipt_mobile(tid:str,req:Request,b:dict):
  from . import personal_travel_tools as tools
  owner=auth(req)["owner"];rev=b.get("revision");idx=b.get("index")
  if type(rev)!=int or type(idx)!=int:fail(400,"Spesa non valida")
  raw=tools.receipt_pdf(b.get("content"))
  with db() as c:
   r=load(c,owner,tid)
   if r["revision"]!=rev:fail(409,"Il viaggio è stato modificato: ricaricare")
   m,state,files=read_archive(r["archive"]);expenses=m.get("expenses",[])
   if not 0<=idx<len(expenses):fail(404,"Spesa non trovata")
   name="ricevuta-"+secrets.token_hex(12)+".pdf"
   if name in files:fail(409,"Nome ricevuta già presente")
   old=expenses[idx].get("doc")
   if old and old in files and not any(d.get("file")==old for d in m.get("documents",[])):
    m.setdefault("documents",[]).append({"file":old,"title":old})
   files[name]=raw;m.setdefault("documents",[]).append({"file":name,"title":expenses[idx]["title"]+" - ricevuta"})
   expenses[idx]["doc"]=name
   revision=save(c,owner,m,state,files,rev)
   return {"revision":revision,"manifest":m,"state":state,"templates":template_catalog(c,owner)}
 @app.get("/api/mobile/v1/trips/{tid}/documents/{name}")
 def document(tid:str,name:str,req:Request):
  owner=auth(req)["owner"]
  with db() as c:
   r=load(c,owner,tid);_,_,files=read_archive(r["archive"])
   if name not in files:fail(404,"Documento non trovato")
   return Response(files[name],media_type="application/pdf",headers={"Content-Security-Policy":"sandbox"})
