"""Paired professional agenda, with separately authorized creation."""
import hashlib,re,secrets,time,json
from datetime import datetime,date,timedelta,timezone
from fastapi import HTTPException,Request
from pydantic import BaseModel, Field, model_validator
from typing import Literal
from . import work_push, assistant_link, workspace

def fail(code,msg):raise HTTPException(code,msg)
def token():return secrets.token_urlsafe(32)
def digest(s):return hashlib.sha256(s.encode()).hexdigest()
def hashed(s):
 if not isinstance(s,str) or not re.fullmatch(r"[A-Za-z0-9_-]{43}",s):fail(401,"Credenziale professionale non valida")
 return digest(s)
def ensure(c):
 c.execute("""CREATE TABLE IF NOT EXISTS work_mobile_pairs(hash TEXT PRIMARY KEY,user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,password_hash TEXT NOT NULL,expires REAL NOT NULL)""")
 c.execute("""CREATE TABLE IF NOT EXISTS work_mobile_devices(id TEXT PRIMARY KEY,user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,label TEXT NOT NULL,hash TEXT UNIQUE NOT NULL,password_hash TEXT NOT NULL,expires REAL NOT NULL,created REAL NOT NULL,revoked INTEGER NOT NULL DEFAULT 0)""")
 c.execute("""CREATE TABLE IF NOT EXISTS work_mobile_alert_tokens(hash TEXT PRIMARY KEY,device_id TEXT NOT NULL UNIQUE REFERENCES work_mobile_devices(id) ON DELETE CASCADE)""")
 c.execute("""CREATE TABLE IF NOT EXISTS work_mobile_ack(user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,task_id INTEGER NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,revision TEXT NOT NULL,seen REAL NOT NULL,PRIMARY KEY(user_id,task_id))""")
 c.execute("""CREATE TABLE IF NOT EXISTS work_mobile_create_grants(device_id TEXT PRIMARY KEY REFERENCES work_mobile_devices(id) ON DELETE CASCADE)""")
 c.execute("""CREATE TABLE IF NOT EXISTS work_mobile_creations(device_id TEXT NOT NULL REFERENCES work_mobile_devices(id) ON DELETE CASCADE,request_id TEXT NOT NULL,payload_hash TEXT NOT NULL,task_id INTEGER REFERENCES tasks(id) ON DELETE SET NULL,PRIMARY KEY(device_id,request_id))""")
 work_push.ensure(c)

class MobileWorkCreation(BaseModel, extra="forbid"):
 request_id: str = Field(pattern=r"^[a-f0-9]{32}$")
 title: str = Field(min_length=1,max_length=250)
 description: str = Field(default="",max_length=20000)
 kind: str = "task"
 due_at: str | None = Field(default=None,max_length=32)
 priority: str = "normal"
 recurrence: str = "none"
 reminders: list[int] = Field(default_factory=list,max_length=20)

class MobileWorkAction(BaseModel, extra="forbid"):
 revision: str = Field(pattern=r"^[a-f0-9]{64}$")
 action: Literal["complete","reopen","complete_course","reopen_course","delete"]
 course_id: int | None = Field(default=None,gt=0)

class MobileWorkReschedule(BaseModel, extra="forbid"):
 revision: str = Field(pattern=r"^[a-f0-9]{64}$")
 due_at: str = Field(min_length=10,max_length=32)

class MobileWorkEdit(BaseModel, extra="forbid"):
 revision: str = Field(pattern=r"^[a-f0-9]{64}$")
 title: str = Field(min_length=1,max_length=250)
 description: str = Field(max_length=50000)
 priority: Literal["low","normal","high","critical"]
 due_at: str | None = Field(max_length=32)

 @model_validator(mode="after")
 def title_not_blank(self):
  if not self.title.strip():raise ValueError("Inserire il titolo")
  return self

def can_create(c,device_id):
 return c.execute("SELECT 1 FROM work_mobile_create_grants WHERE device_id=?",(device_id,)).fetchone() is not None
def revision(t):
 return digest(repr(tuple(t[k] for k in ("id","updated_at","due_at","start_at","priority","status","kind","title","description"))))
def seen(c,u,t):
 r=c.execute("SELECT revision,seen FROM work_mobile_ack WHERE user_id=? AND task_id=?",(u["id"],t["id"])).fetchone()
 return r["seen"] if r and r["revision"]==revision(t) else None
def mark(c,u,t):
 c.execute("INSERT OR REPLACE INTO work_mobile_ack VALUES(?,?,?,?)",(u["id"],t["id"],revision(t),time.time()))
def day_info(value,tz):
 if not value:return None,None
 try:
  if re.fullmatch(r"\d{4}-\d{2}-\d{2}",value):
   return date.fromisoformat(value).isoformat(),None
  dt=datetime.fromisoformat(value.replace("Z","+00:00"))
  dt=(dt if dt.tzinfo else dt.replace(tzinfo=tz)).astimezone(tz)
  return dt.date().isoformat(),dt.isoformat()
 except (ValueError,OverflowError,TypeError):return None,None
def review_options(c,u,t):
 reviewing=t["status"]=="review" and t["kind"] in ("task","appointment") and workspace.can_read(c,u,t)
 confirm=bool(reviewing and workspace.can_write(c,u,t))
 complete=bool(confirm and workspace.can_finish(c,u,t) and t["completion_mode"]=="global")
 return {"can_confirm_review":confirm,"can_complete_review":complete}

def confirmed_fields(description,labels):
 return description.replace('DA VERIFICARE - scadenza proposta automaticamente da email, non convalidata.','Scadenza confermata manualmente (origine: email Gmail NextDo).',1).replace('[DA VERIFICARE] Scadenza generata automaticamente, non convalidata.','Scadenza confermata manualmente (origine: Cloudflare Email Routing).',1),[x for x in labels if x!='Da verificare']

def register(app,*,conn,user,csrf,accessible,tz,record,data_path,iso,create_task,toggle_task,complete_course,delete_task,files_path):
 with conn() as c:ensure(c)
 work_push.register(app,conn=conn,user=user,csrf=csrf,accessible=accessible,data_path=data_path,revision=revision,seen=seen)
 def credentials(c,uid):
  row=c.execute("SELECT id,username,display_name,role,active,password FROM users WHERE id=?",(uid,)).fetchone()
  if not row or not row["active"]:fail(401,"Account non disponibile")
  return row
 def auth(c,req):
  h=req.headers.get("authorization","")
  if not h.startswith("Bearer "):fail(401,"Associazione professionale richiesta")
  ensure(c)
  d=c.execute("SELECT * FROM work_mobile_devices WHERE hash=? AND revoked=0 AND expires>?",(hashed(h[7:]),time.time())).fetchone()
  if not d:fail(401,"Associazione scaduta o revocata")
  u=credentials(c,d["user_id"])
  if not secrets.compare_digest(d["password_hash"],digest(u["password"])):fail(401,"Credenziali cambiate: riassociare il dispositivo")
  return u,d
 def alert_auth(c,req):
  h=req.headers.get("authorization","")
  if not h.startswith("Bearer "):fail(401,"Autorizzazione avvisi richiesta")
  ensure(c)
  d=c.execute("""SELECT d.* FROM work_mobile_alert_tokens a JOIN work_mobile_devices d ON d.id=a.device_id WHERE a.hash=? AND d.revoked=0 AND d.expires>?""",(hashed(h[7:]),time.time())).fetchone()
  if not d:fail(401,"Autorizzazione avvisi scaduta o revocata")
  u=credentials(c,d["user_id"])
  if not secrets.compare_digest(d["password_hash"],digest(u["password"])):fail(401,"Credenziali cambiate")
  return u,d
 def allowed_task(c,u,tid,include_notes=False):
  t=c.execute("SELECT * FROM tasks WHERE id=? AND (kind IN ('task','appointment') OR (kind='note' AND ?))",(tid,include_notes)).fetchone()
  if not t or not accessible(c,u,t):fail(404,"Voce non disponibile")
  return t
 def course_actions(c,u,t):
  if t["completion_mode"]!="per_course" or t["scope"] not in ("cds","common","group","project"):return []
  return [
   dict(row) for row in c.execute(
    "SELECT c.id,c.code,tc.done FROM task_courses tc JOIN courses c ON c.id=tc.course_id WHERE tc.task_id=? ORDER BY c.code",
    (t["id"],)
   ) if u["role"]=="admin" or workspace.owns_course(c,u["id"],row["id"])
  ]
 def require_management(c,req,tid,expected_revision):
  u,d=auth(c,req)
  t=allowed_task(c,u,tid,True)
  if not can_create(c,d["id"]):fail(403,"Autorizza la gestione per questo dispositivo da NextDo Web")
  if expected_revision!=revision(t):fail(409,"Voce modificata: riapri la scheda")
  return u,t
 def key_for(d,t):
  return digest(d["id"]+":"+revision(t))
 def review(c,u,tid,b):
  t=allowed_task(c,u,tid)
  if b.get("revision")!=revision(t) or t["status"]!="review":fail(409,"Voce modificata o già verificata: aggiorna prima di procedere")
  action=b.get("action")
  if action not in ("confirm","complete"):fail(400,"Azione non valida")
  options=review_options(c,u,t)
  if not options["can_confirm_review"]:fail(403,"Conferma non autorizzata")
  if action=="complete" and not options["can_complete_review"]:fail(403,"Completamento non autorizzato o previsto per singolo CdS")
  status="done" if action=="complete" else "todo"
  desc,labels=confirmed_fields(t["description"] or "",json.loads(t["labels"] or "[]"))
  c.execute("UPDATE tasks SET status=?,description=?,labels=?,updated_at=? WHERE id=?",(status,desc,json.dumps(labels,ensure_ascii=False),iso(),tid))
  note="Conferma e completamento manuale" if action=="complete" else "Conferma manuale"
  c.execute("INSERT INTO task_progress(task_id,actor_id,old_status,new_status,note) VALUES(?,?,?,?,?)",(tid,u["id"],"review",status,note))
  record(c,u["id"],"review_complete" if action=="complete" else "review_confirm","task",tid)
  return {"ok":True,"status":status}
 @app.post("/api/work-mobile/review/{tid}")
 def web_review(tid:int,req:Request,b:dict):
  u=user(req);csrf(req)
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   return review(c,u,tid,b)
 @app.post("/api/mobile/v1/work/agenda/{tid}/review")
 def mobile_review(tid:int,req:Request,b:dict):
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   u,_=auth(c,req)
   return review(c,u,tid,b)
 @app.post("/api/work-mobile/ack/{tid}")
 def web_ack(tid:int,req:Request,b:dict):
  u=user(req);csrf(req)
  with conn() as c:
   ensure(c);t=allowed_task(c,u,tid)
   if b.get("revision")!=revision(t):fail(409,"Voce modificata: aggiorna prima di confermare")
   mark(c,u,t);record(c,u["id"],"work_ack","task",tid)
  return {"ok":True}
 @app.post("/api/mobile/v1/work/agenda/{tid}/ack")
 def mobile_ack(tid:int,req:Request,b:dict):
  with conn() as c:
   u,d=auth(c,req);t=allowed_task(c,u,tid)
   if b.get("revision")!=revision(t):fail(409,"Voce modificata: aggiorna prima di confermare")
   mark(c,u,t);record(c,u["id"],"work_ack","task",tid)
  return {"ok":True}
 @app.post("/api/mobile/v1/work/alerts/ack")
 def alert_ack(req:Request,b:dict):
  key=b.get("key")
  if not isinstance(key,str) or not re.fullmatch(r"[a-f0-9]{64}",key):fail(400,"Avviso non valido")
  with conn() as c:
   u,d=alert_auth(c,req)
   for t in c.execute("SELECT * FROM tasks WHERE kind IN ('task','appointment') AND status!='done'"):
    if key_for(d,t)==key and accessible(c,u,t):
     mark(c,u,t);record(c,u["id"],"work_ack","task",t["id"])
     return {"ok":True}
   fail(404,"Avviso non più disponibile")
 @app.get("/api/mobile/v1/work/alerts/push/config")
 def push_config(req:Request):
  with conn() as c:alert_auth(c,req)
  return {"config":work_push.public_config(data_path)}
 @app.post("/api/mobile/v1/work/alerts/push/register")
 def push_register(req:Request,b:dict):
  with conn() as c:alert_auth(c,req)
  config=work_push.public_config(data_path)
  if not config:fail(409,"Push non configurato")
  value=b.get("token")
  if not isinstance(value,str) or not re.fullmatch(r"[A-Za-z0-9_:.\-]{20,4096}",value):fail(400,"Token push non valido")
  if b.get("project_id")!=config["project_id"]:fail(409,"Configurazione push cambiata")
  with conn() as c:
   u,d=alert_auth(c,req)
   work_push.subscribe(c,d["id"],value,config["project_id"])
  return {"ok":True}
 @app.post("/api/work-mobile/pair")
 def create_pair(req:Request):
  u=user(req);csrf(req);raw=token()
  with conn() as c:
   ensure(c);account=credentials(c,u["id"])
   c.execute("DELETE FROM work_mobile_pairs WHERE expires<=? OR user_id=?",(time.time(),u["id"]))
   c.execute("INSERT INTO work_mobile_pairs VALUES(?,?,?,?)",(digest(raw),u["id"],digest(account["password"]),time.time()+300))
   record(c,u["id"],"mobile_pair_created","work_mobile",None)
  return {"code":raw,"expires_in":300}
 @app.get("/api/work-mobile/devices")
 def devices(req:Request):
  u=user(req)
  with conn() as c:
   ensure(c)
   return [dict(x) for x in c.execute("SELECT id,label,created,expires,revoked,EXISTS(SELECT 1 FROM work_mobile_create_grants g WHERE g.device_id=d.id) AS can_create FROM work_mobile_devices d WHERE user_id=? ORDER BY created DESC",(u["id"],))]
 @app.post("/api/work-mobile/devices/{did}/creation")
 def set_creation(did:str,req:Request,b:dict):
  u=user(req);csrf(req)
  enabled=b.get("enabled")
  if type(enabled) is not bool:fail(400,"Autorizzazione non valida")
  with conn() as c:
   if not c.execute("SELECT 1 FROM work_mobile_devices WHERE id=? AND user_id=? AND revoked=0 AND expires>?",(did,u["id"],time.time())).fetchone():fail(404,"Dispositivo attivo non trovato")
   if enabled:c.execute("INSERT OR IGNORE INTO work_mobile_create_grants VALUES(?)",(did,))
   else:c.execute("DELETE FROM work_mobile_create_grants WHERE device_id=?",(did,))
   record(c,u["id"],"mobile_creation_enabled" if enabled else "mobile_creation_disabled","work_mobile",None)
  return {"ok":True}
 @app.post("/api/work-mobile/devices/{did}/revoke")
 def revoke(did:str,req:Request):
  u=user(req);csrf(req)
  with conn() as c:
   ensure(c)
   if not c.execute("UPDATE work_mobile_devices SET revoked=1 WHERE id=? AND user_id=?",(did,u["id"])).rowcount:fail(404,"Dispositivo non trovato")
   record(c,u["id"],"mobile_revoked","work_mobile",None)
  return {"ok":True}
 @app.post("/api/mobile/v1/work/pair")
 def pair(b:dict):
  code=hashed(b.get("code"));label=b.get("label","Android")
  if not isinstance(label,str) or not label.strip() or len(label)>80:fail(400,"Nome dispositivo non valido")
  now=time.time();raw=token();did=secrets.token_hex(16)
  with conn() as c:
   ensure(c);p=c.execute("SELECT * FROM work_mobile_pairs WHERE hash=? AND expires>?",(code,now)).fetchone()
   if not p:fail(401,"Codice scaduto o non valido")
   u=credentials(c,p["user_id"])
   if not secrets.compare_digest(p["password_hash"],digest(u["password"])):fail(401,"Codice non più valido")
   c.execute("DELETE FROM work_mobile_pairs WHERE hash=?",(code,))
   c.execute("INSERT INTO work_mobile_devices(id,user_id,label,hash,password_hash,expires,created) VALUES(?,?,?,?,?,?,?)",(did,u["id"],label.strip(),digest(raw),digest(u["password"]),now+30*86400,now))
   record(c,u["id"],"mobile_paired","work_mobile",None)
  return {"device_token":raw,"expires_in":30*86400,"display_name":u["display_name"]}
 @app.post("/api/mobile/v1/work/revoke")
 def revoke_self(req:Request):
  with conn() as c:
   u,d=auth(c,req);c.execute("UPDATE work_mobile_devices SET revoked=1 WHERE id=?",(d["id"],))
   record(c,u["id"],"mobile_revoked","work_mobile",None)
  return {"ok":True}
 @app.get("/api/mobile/v1/work/assistant-link")
 def assistant_pref(req:Request):
  with conn() as c:
   u,d=auth(c,req);return assistant_link.get(c,u['id'])
 @app.post("/api/mobile/v1/work/agenda")
 def create(req:Request,b:MobileWorkCreation):
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   u,d=auth(c,req)
   if not can_create(c,d["id"]):fail(403,"Autorizza la creazione per questo dispositivo da NextDo Web")
   if b.kind not in ("task","appointment","note") or not b.title.strip():fail(400,"Tipo o titolo non valido")
   if b.kind=="appointment" and not b.due_at:fail(400,"Inserire la data dell’appuntamento")
   if b.kind=="note" and (b.due_at or b.reminders or b.recurrence!="none"):fail(400,"Le nuove note non hanno scadenze o promemoria")
   fields=b.model_dump(exclude={"request_id"})
   payload_hash=digest(json.dumps(fields,sort_keys=True))
   saved=c.execute("SELECT payload_hash,task_id FROM work_mobile_creations WHERE device_id=? AND request_id=?",(d["id"],b.request_id)).fetchone()
   if saved:
    if saved["payload_hash"]!=payload_hash or saved["task_id"] is None:fail(409,"Richiesta già utilizzata")
    return {"id":saved["task_id"]}
   result=create_task(c,u,fields)
   c.execute("INSERT INTO work_mobile_creations VALUES(?,?,?,?)",(d["id"],b.request_id,payload_hash,result["id"]))
   record(c,u["id"],"mobile_create","task",result["id"])
   return result
 @app.get("/api/mobile/v1/work/agenda")
 def agenda(req:Request,after:int=0,completed:bool=False,include_notes:bool=False):
  if after<0:fail(400,"Cursore non valido")
  with conn() as c:
   u,d=auth(c,req)
   now=datetime.now(tz);today=now.date();monday=today-timedelta(days=today.weekday())
   rows=[]
   for t in c.execute("SELECT * FROM tasks WHERE id>? AND (kind IN ('task','appointment') OR (kind='note' AND ?)) AND (status='done')=? ORDER BY id",(after,include_notes,completed)):
    if not accessible(c,u,t):continue
    day,instant=day_info(t["due_at"],tz)
    overdue=False
    if day and not completed and t["kind"]!="note":
     overdue=day<today.isoformat() if not instant else datetime.fromisoformat(instant)<now
    rows.append({"id":t["id"],"title":t["title"],"description":(t["description"] or "") if include_notes else "","kind":t["kind"],"priority":t["priority"],"status":t["status"],"due_at":t["due_at"],"day":day,"instant":instant,"overdue":overdue,"updated_at":t["updated_at"],"revision":revision(t),"acknowledged":seen(c,u,t) is not None,**review_options(c,u,t)})
    if len(rows)>200:break
   more=len(rows)>200;rows=rows[:200]
   projects=[]
   if after==0 and not completed:
    for p in c.execute("SELECT * FROM projects WHERE archived_at IS NULL ORDER BY updated_at DESC,id DESC"):
     if not workspace.project_can_view(c,u,p):continue
     counts={}
     for t in c.execute("SELECT * FROM tasks WHERE project_id=?",(p["id"],)):
      if accessible(c,u,t):counts[t["status"]]=counts.get(t["status"],0)+1
     projects.append({"id":p["id"],"title":p["title"],"total":sum(counts.values()),"done":counts.get("done",0)})
   return {"items":rows,"next_after":rows[-1]["id"] if more else None,"today":today.isoformat(),"week_start":monday.isoformat(),"timezone":str(tz),"updated_at":now.isoformat(),"display_name":u["display_name"],"projects":projects,"can_create":can_create(c,d["id"])}
 @app.get("/api/mobile/v1/work/agenda/{tid}")
 def detail(tid:int,req:Request):
  with conn() as c:
   u,d=auth(c,req);t=allowed_task(c,u,tid,True)
   management=can_create(c,d["id"])
   can_edit=management and workspace.can_write(c,u,t)
   per_course=t["completion_mode"]=="per_course" and c.execute("SELECT 1 FROM task_courses WHERE task_id=?",(tid,)).fetchone()
   can_toggle=management and t["status"]!="review" and not per_course and workspace.can_finish(c,u,t)
   return {"id":t["id"],"title":t["title"],"description":t["description"] or "","address":t["address"] or "","kind":t["kind"],"status":t["status"],"priority":t["priority"],"due_at":t["due_at"],"start_at":t["start_at"],"revision":revision(t),"acknowledged":seen(c,u,t) is not None,**review_options(c,u,t),
           "can_edit":bool(can_edit),"can_toggle":bool(can_toggle),"courses":course_actions(c,u,t) if management and t["status"]!="review" else []}
 @app.post("/api/mobile/v1/work/agenda/{tid}/edit")
 def edit(tid:int,req:Request,b:MobileWorkEdit):
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   u,t=require_management(c,req,tid,b.revision)
   if not workspace.can_write(c,u,t):fail(403,"Modifica non autorizzata")
   if b.due_at!=t["due_at"]:
    day,instant=day_info(b.due_at,tz)
    if b.due_at and not day:fail(400,"Data non valida")
    if not b.due_at and t["kind"]=="appointment" and t["status"]!="review":fail(400,"Inserire la data dell’appuntamento")
    start_day,start=day_info(t["start_at"],tz)
    if day and start_day:
     due_time=datetime.fromisoformat(instant).astimezone(timezone.utc) if instant else datetime.fromisoformat(day).replace(tzinfo=tz).astimezone(timezone.utc)
     start_time=datetime.fromisoformat(start).astimezone(timezone.utc) if start else datetime.fromisoformat(start_day).replace(tzinfo=tz).astimezone(timezone.utc)
     if due_time<start_time:fail(400,"La scadenza precede la data di inizio")
   c.execute("UPDATE tasks SET title=?,description=?,priority=?,due_at=?,updated_at=? WHERE id=?",
             (b.title.strip(),b.description,b.priority,b.due_at,iso(),tid))
   if b.due_at!=t["due_at"]:c.execute("UPDATE reminders SET notified_at=NULL WHERE task_id=?",(tid,))
   record(c,u["id"],"mobile_edit","task",tid)
  return {"ok":True}
 @app.post("/api/mobile/v1/work/agenda/{tid}/reschedule")
 def reschedule(tid:int,req:Request,b:MobileWorkReschedule):
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   u,t=require_management(c,req,tid,b.revision)
   if not workspace.can_write(c,u,t):fail(403,"Modifica non autorizzata")
   if t["kind"]=="note":fail(400,"La nota non può essere riprogrammata")
   if t["status"]=="done":fail(409,"Riaprire l’impegno prima di riprogrammarlo")
   if not re.fullmatch(r"\d{4}-\d{2}-\d{2}(?:T\d{2}:\d{2}(?::\d{2})?(?:Z|[+-]\d{2}:\d{2})?)?",b.due_at) or not day_info(b.due_at,tz)[0]:
    fail(400,"Data non valida")
   validate_reschedule(t,b.due_at,tz)
   if b.due_at!=t["due_at"]:
    c.execute("UPDATE tasks SET due_at=?,updated_at=? WHERE id=?",(b.due_at,iso(),tid))
    c.execute("UPDATE reminders SET notified_at=NULL WHERE task_id=?",(tid,))
    record(c,u["id"],"mobile_reschedule","task",tid)
  return {"ok":True}
 @app.post("/api/mobile/v1/work/agenda/{tid}/action")
 def action(tid:int,req:Request,b:MobileWorkAction):
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   u,t=require_management(c,req,tid,b.revision)
   if b.action in ("complete","reopen"):
    if (t["status"]=="done")!=(b.action=="reopen"):fail(409,"Lo stato della voce è cambiato")
    return toggle_task(c,u,tid)
   if b.action in ("complete_course","reopen_course"):
    if t["status"]=="review":fail(400,"Confermare prima la voce")
    course=next((x for x in course_actions(c,u,t) if x["id"]==b.course_id),None)
    if course is None:fail(403,"CdS non autorizzato")
    if bool(course["done"])!=(b.action=="reopen_course"):fail(409,"Lo stato del CdS è cambiato")
    return complete_course(c,u,tid,b.course_id)
   paths=delete_task(c,u,tid)
  for path in paths:(files_path/path).unlink(missing_ok=True)
  return {"ok":True}

 @app.post("/api/mobile/v1/work/alerts/enable")
 def enable_alerts(req:Request):
  raw=token()
  with conn() as c:
   u,d=auth(c,req)
   c.execute("DELETE FROM work_mobile_alert_tokens WHERE device_id=?",(d["id"],))
   c.execute("DELETE FROM work_mobile_push WHERE device_id=?",(d["id"],))
   c.execute("INSERT INTO work_mobile_alert_tokens VALUES(?,?)",(digest(raw),d["id"]))
   return {"alert_token":raw,"expires":d["expires"]}
 @app.post("/api/mobile/v1/work/alerts/disable")
 def disable_alerts(req:Request):
  with conn() as c:
   u,d=auth(c,req)
   c.execute("DELETE FROM work_mobile_alert_tokens WHERE device_id=?",(d["id"],))
   c.execute("DELETE FROM work_mobile_push WHERE device_id=?",(d["id"],))
  return {"ok":True}
 @app.get("/api/mobile/v1/work/alerts")
 def alerts(req:Request,after:int=0):
  if after<0:fail(400,"Cursore non valido")
  with conn() as c:
   u,d=alert_auth(c,req)
   rows=[]
   now=datetime.now(tz)
   for t in c.execute("SELECT * FROM tasks WHERE id>? AND kind IN ('task','appointment') AND status!='done' ORDER BY id",(after,)):
    if not accessible(c,u,t):continue
    day,instant=day_info(t["due_at"],tz)
    # A date-only reminder is explicitly a reminder at 09:00, never an appointment time.
    when=None
    if instant:when=datetime.fromisoformat(instant)
    elif day:when=datetime.combine(date.fromisoformat(day),datetime.min.time().replace(hour=9),tzinfo=tz)
    # Opaque per-device, per-revision key; never send title, description, person, or source.
    key=key_for(d,t)
    rows.append((t["id"],{"key":key,"kind":t["kind"],"priority":t["priority"],"review":t["status"]=="review","when":int(when.timestamp()) if when else None,"date_only":bool(day and not instant),"acknowledged":seen(c,u,t) is not None}))
    if len(rows)>200:break
   more=len(rows)>200;rows=rows[:200]
   return {"items":[a for _,a in rows],"next_after":rows[-1][0] if more else None,"expires":d["expires"]}

def validate_reschedule(t,due_at,tz):
 if due_at!=t["due_at"]:
  day,instant=day_info(due_at,tz)
  if due_at and not day:fail(400,"Data non valida")
  if not due_at and t["kind"]=="appointment" and t["status"]!="review":fail(400,"Inserire la data dell’appuntamento")
  start_day,start=day_info(t["start_at"],tz)
  if day and start_day:
   due_time=datetime.fromisoformat(instant).astimezone(timezone.utc) if instant else datetime.fromisoformat(day).replace(tzinfo=tz).astimezone(timezone.utc)
   start_time=datetime.fromisoformat(start).astimezone(timezone.utc) if start else datetime.fromisoformat(start_day).replace(tzinfo=tz).astimezone(timezone.utc)
   if due_time<start_time:fail(400,"La scadenza precede la data di inizio")

