from test_workspace import init,create_course,create_user,sign_in
def test_work_agenda_pair_permissions(tmp_path):
 c,h=init(tmp_path);p="/api/work-mobile";m="/api/mobile/v1/work"
 alice=create_user(c,h,"alice")
 def task(title,**kw):
  r=c.post("/api/tasks",headers=h,json={"title":title,**kw});assert r.status_code==200,r.text;return r.json()["id"]
 private=task("Private administrator review",status="review",kind="appointment",due_at="2027-01-01")
 common=task("Shared deadline",scope="common",priority="critical")
 task("Private note",kind="note")
 task("Finished",status="done")
 def pair():
  code=c.post(p+"/pair",headers=h).json()["code"]
  result=c.post(m+"/pair",json={"code":code});assert result.status_code==200,result.text
  assert c.post(m+"/pair",json={"code":code}).status_code==401
  return {"Authorization":"Bearer "+result.json()["device_token"]}
 assert c.get(m+"/agenda").status_code==401
 admin=pair()
 items=c.get(m+"/agenda",headers=admin).json()["items"]
 assert {i["id"] for i in items}=={private,common}
 assert next(i for i in items if i["id"]==private)["day"]=="2027-01-01"
 assert next(i for i in items if i["id"]==private)["status"]=="review"
 assert c.get("/api/mobile/v1/trips",headers=admin).status_code==401
 # Travel token must not grant professional access.
 assert c.post("/api/personal/unlock",headers=h,json={"pin":"123456","confirm":"123456"}).status_code==200
 code=c.post("/api/personal/mobile/pair",headers=h).json()["code"]
 dev=c.post("/api/mobile/v1/pair",json={"code":code}).json()["device_token"]
 session=c.post("/api/mobile/v1/unlock",headers={"Authorization":"Bearer "+dev},json={"pin":"123456"}).json()["session_token"]
 assert c.get(m+"/agenda",headers={"Authorization":"Bearer "+session}).status_code==401
 sign_in(c,h,"alice")
 other=pair()
 assert {i["id"] for i in c.get(m+"/agenda",headers=other).json()["items"]}=={common}
 assert c.get(m+"/agenda/"+str(private),headers=other).status_code==404
 assert c.get(m+"/agenda/"+str(common),headers=other).status_code==200
 did=c.get(p+"/devices").json()[0]["id"]
 assert c.post(p+"/devices/"+did+"/revoke",headers=h).status_code==200
 assert c.get(m+"/agenda",headers=other).status_code==401
 assert c.post(m+"/revoke",headers=admin).status_code==200
 assert c.get(m+"/agenda",headers=admin).status_code==401
 c.close()


def test_alert_scope_and_revocation(tmp_path):
 c,h=init(tmp_path);p="/api/work-mobile";m="/api/mobile/v1/work"
 a=c.post("/api/tasks",headers=h,json={"title":"Secret title","description":"Secret body","kind":"appointment","status":"review","priority":"critical","due_at":"2027-01-01"});assert a.status_code==200
 code=c.post(p+"/pair",headers=h).json()["code"]
 dev=c.post(m+"/pair",json={"code":code}).json()["device_token"]
 main={"Authorization":"Bearer "+dev}
 assert c.get(m+"/alerts",headers=main).status_code==401
 result=c.post(m+"/alerts/enable",headers=main)
 assert result.status_code==200,result.text
 alert={"Authorization":"Bearer "+result.json()["alert_token"]}
 result=c.get(m+"/alerts",headers=alert)
 assert result.status_code==200,result.text
 data=result.json()["items"]
 assert len(data)==1 and data[0]["review"] and data[0]["date_only"]
 assert set(data[0])=={"key","kind","priority","review","when","date_only","acknowledged"}
 assert "Secret" not in result.text
 assert c.get(m+"/agenda",headers=alert).status_code==401
 assert c.post(m+"/alerts/enable",headers=alert).status_code==401
 assert c.post(m+"/alerts/disable",headers=main).status_code==200
 assert c.get(m+"/alerts",headers=alert).status_code==401
 alert={"Authorization":"Bearer "+c.post(m+"/alerts/enable",headers=main).json()["alert_token"]}
 assert c.post(m+"/revoke",headers=main).status_code==200
 assert c.get(m+"/alerts",headers=alert).status_code==401
 c.close()


def test_ack_shared_per_user_revision(tmp_path):
 c,h=init(tmp_path);p="/api/work-mobile";m="/api/mobile/v1/work"
 other=create_user(c,h,"alice")
 t=c.post("/api/tasks",headers=h,json={"title":"Review","scope":"common","status":"review","priority":"critical"}).json()["id"]
 def device():
  code=c.post(p+"/pair",headers=h).json()["code"]
  dev={"Authorization":"Bearer "+c.post(m+"/pair",json={"code":code}).json()["device_token"]}
  alert={"Authorization":"Bearer "+c.post(m+"/alerts/enable",headers=dev).json()["alert_token"]}
  return dev,alert
 d,a=device();d2,a2=device()
 item=c.get(m+"/alerts",headers=a).json()["items"][0]
 assert not item["acknowledged"]
 assert c.post(m+"/alerts/ack",headers=a,json={"key":item["key"]}).status_code==200
 assert c.get(m+"/alerts",headers=a2).json()["items"][0]["acknowledged"]
 assert c.get("/api/tasks/"+str(t)).json()["work_acknowledged"]
 assert c.get("/api/tasks/"+str(t)).json()["status"]=="review"
 assert c.post(m+"/agenda/"+str(t)+"/ack",headers=d,json={"revision":"wrong"}).status_code==409
 sign_in(c,h,"alice");d3,a3=device()
 assert not c.get(m+"/alerts",headers=a3).json()["items"][0]["acknowledged"]
 current=c.get("/api/tasks/"+str(t)).json()
 assert c.post(p+"/ack/"+str(t),headers=h,json={"revision":current["work_revision"]}).status_code==200
 assert c.get(m+"/alerts",headers=a3).json()["items"][0]["acknowledged"]
 assert c.post(m+"/alerts/push/register",headers=a3,json={"token":"x"*50,"project_id":"test"}).status_code==409
 c.close()


def test_push_payload_and_config(tmp_path,monkeypatch):
 import json
 from app import work_push
 from cryptography.hazmat.primitives.asymmetric import rsa
 from cryptography.hazmat.primitives import serialization
 c,h=init(tmp_path);p="/api/work-mobile";m="/api/mobile/v1/work"
 key=rsa.generate_private_key(public_exponent=65537,key_size=2048).private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()).decode()
 service={"type":"service_account","project_id":"nextdo-test","client_email":"push@nextdo-test.iam.gserviceaccount.com","private_key":key}
 android={"project_info":{"project_id":"nextdo-test","project_number":"123456789"},"client":[{"client_info":{"mobilesdk_app_id":"1:123456789:android:abcdef","android_client_info":{"package_name":"uk.archis.nextdoviaggi"}},"api_key":[{"current_key":"A"*39}]}]}
 assert c.post(p+"/push/config",headers=h,json={"service":service,"android":android}).status_code==200
 assert "PRIVATE" not in c.get(p+"/push/config").text
 assert (tmp_path/"work-push-private.json").stat().st_mode & 0o077 == 0
 code=c.post(p+"/pair",headers=h).json()["code"]
 dev={"Authorization":"Bearer "+c.post(m+"/pair",json={"code":code}).json()["device_token"]}
 alert={"Authorization":"Bearer "+c.post(m+"/alerts/enable",headers=dev).json()["alert_token"]}
 result=c.get(m+"/alerts/push/config",headers=alert)
 assert result.status_code==200 and "private_key" not in result.text
 assert c.get(m+"/alerts/push/config",headers=dev).status_code==401
 assert c.post(m+"/alerts/push/register",headers=alert,json={"token":"F"*100,"project_id":"nextdo-test"}).status_code==200
 captured={}
 def fake(url,body,headers):
  captured.update(url=url,payload=json.loads(body));return {"name":"synthetic"}
 monkeypatch.setattr(work_push,"request",fake)
 work_push.send("nextdo-test","fake-access","F"*100)
 assert captured["payload"]["message"]["data"]=={"nextdo":"work_refresh"}
 assert "notification" not in captured["payload"]["message"]
 assert c.post(p+"/push/disable",headers=h).status_code==200
 assert c.get(m+"/alerts/push/config",headers=alert).json()["config"] is None
 c.close()

def test_review_actions_web_mobile_permissions_and_stale_revision(tmp_path):
 c,h=init(tmp_path);p="/api/work-mobile";m="/api/mobile/v1/work"
 create_user(c,h,"reader")
 def create(title,**kw):
  r=c.post("/api/tasks",headers=h,json={"title":title,"status":"review","labels":["Da verificare","Test"],"description":"[DA VERIFICARE] Scadenza generata automaticamente, non convalidata.",**kw})
  assert r.status_code==200,r.text
  return r.json()["id"]
 def pair():
  code=c.post(p+"/pair",headers=h).json()["code"]
  return {"Authorization":"Bearer "+c.post(m+"/pair",json={"code":code}).json()["device_token"]}
 tid=create("Already resolved",kind="appointment")
 other=create("To confirm")
 shared=create("Shared review",scope="common")
 admin=pair()
 row=c.get(m+"/agenda/"+str(tid),headers=admin).json()
 assert row["can_confirm_review"] and row["can_complete_review"]
 assert c.post(m+"/agenda/"+str(tid)+"/review",headers=admin,json={"revision":"old","action":"complete"}).status_code==409
 assert c.post(m+"/agenda/"+str(tid)+"/ack",headers=admin,json={"revision":row["revision"]}).status_code==200
 assert c.get("/api/tasks/"+str(tid)).json()["status"]=="review"
 body={"revision":row["revision"],"action":"complete"}
 assert c.post(m+"/agenda/"+str(tid)+"/review",headers=admin,json=body).json()["status"]=="done"
 assert c.post(m+"/agenda/"+str(tid)+"/review",headers=admin,json=body).status_code==409
 detail=c.get("/api/tasks/"+str(tid)).json()
 assert detail["status"]=="done" and detail["due_at"] is None and detail["labels"]==["Test"]
 assert "Scadenza confermata manualmente" in detail["description"]
 assert tid not in [x["id"] for x in c.get(m+"/agenda",headers=admin).json()["items"]]
 rev=c.get("/api/tasks/"+str(other)).json()["work_revision"]
 assert c.post(p+"/review/"+str(other),headers=h,json={"revision":rev,"action":"confirm"}).json()["status"]=="todo"
 sign_in(c,h,"reader")
 reader=pair()
 row=c.get(m+"/agenda/"+str(shared),headers=reader).json()
 assert not row["can_confirm_review"] and not row["can_complete_review"]
 assert c.post(m+"/agenda/"+str(shared)+"/review",headers=reader,json={"revision":row["revision"],"action":"complete"}).status_code==403
 assert c.post(m+"/agenda/"+str(tid)+"/review",headers=reader,json=body).status_code==404
 c.close()

def test_review_complete_requires_explicit_form_confirmation_and_respects_per_course(tmp_path):
 c,h=init(tmp_path)
 def create(**kw):
  r=c.post("/api/tasks",headers=h,json={"title":"Synthetic review","status":"review",**kw})
  assert r.status_code==200,r.text
  return r.json()["id"]
 tid=create()
 url="/api/tasks/"+str(tid)
 row=c.get(url).json()
 payload={"title":"Synthetic review","status":"done","scope":"personal"}
 assert c.put(url,headers=h,json=payload).status_code==400
 assert c.put(url,headers=h,json={**payload,"confirm_review":True,"review_revision":"old"}).status_code==409
 assert c.put(url,headers=h,json={**payload,"confirm_review":True,"review_revision":row["work_revision"]}).status_code==200
 assert c.get(url).json()["status"]=="done"
 shared=create(scope="common",completion_mode="per_course")
 row=c.get("/api/tasks/"+str(shared)).json()
 assert row["can_confirm_review"] and not row["can_complete_review"]
 assert c.post("/api/work-mobile/review/"+str(shared),headers=h,json={"revision":row["work_revision"],"action":"complete"}).status_code==403
 assert c.get("/api/tasks/"+str(shared)).json()["status"]=="review"
 c.close()


def test_mobile_project_progress_respects_access(tmp_path):
 c,h=init(tmp_path)
 create_user(c,h,"reader")
 def create_project(title,scope):
  r=c.post("/api/projects",headers=h,json={"title":title,"scope":scope})
  assert r.status_code==200,r.text
  return r.json()["id"]
 shared=create_project("Visible project","common")
 hidden=create_project("Private project","independent")
 for pid,status in [(shared,"todo"),(shared,"done"),(hidden,"todo")]:
  r=c.post("/api/tasks",headers=h,json={"title":"Synthetic project task","scope":"project","project_id":pid,"status":status})
  assert r.status_code==200,r.text
 def pair():
  code=c.post("/api/work-mobile/pair",headers=h).json()["code"]
  result=c.post("/api/mobile/v1/work/pair",json={"code":code})
  assert result.status_code==200,result.text
  return {"Authorization":"Bearer "+result.json()["device_token"]}
 admin=pair()
 rows=c.get("/api/mobile/v1/work/agenda",headers=admin).json()["projects"]
 assert {x["id"] for x in rows}=={shared,hidden}
 sign_in(c,h,"reader")
 reader=pair()
 rows=c.get("/api/mobile/v1/work/agenda",headers=reader).json()["projects"]
 assert rows==[{"id":shared,"title":"Visible project","total":2,"done":1}]
 c.close()


def test_work_creation_requires_device_grant_and_is_idempotent(tmp_path):
 c,h=init(tmp_path)
 pairing='/api/work-mobile'
 mobile='/api/mobile/v1/work'
 create_user(c,h,'creator')
 sign_in(c,h,'creator')
 code=c.post(pairing+'/pair',headers=h).json()['code']
 device={'Authorization':'Bearer '+c.post(mobile+'/pair',json={'code':code}).json()['device_token']}
 device_id=c.get(pairing+'/devices').json()[0]['id']
 permission=pairing+'/devices/'+device_id+'/creation'
 body={'request_id':'a'*32,'title':'Scadenza sintetica','kind':'task','due_at':'2030-05-04','reminders':[60]}
 assert c.get(mobile+'/agenda',headers=device).json()['can_create'] is False
 assert c.post(mobile+'/agenda',headers=device,json=body).status_code==403
 sign_in(c,h,'admin')
 assert c.post(permission,headers=h,json={'enabled':True}).status_code==404
 sign_in(c,h,'creator')
 assert c.post(permission,headers=h,json={'enabled':True}).status_code==200
 assert c.get(mobile+'/agenda',headers=device).json()['can_create'] is True
 alerts={'Authorization':'Bearer '+c.post(mobile+'/alerts/enable',headers=device).json()['alert_token']}
 assert c.post(mobile+'/agenda',headers=alerts,json=body).status_code==401
 assert c.post(mobile+'/agenda',headers=device,json={**body,'scope':'common'}).status_code==422
 first=c.post(mobile+'/agenda',headers=device,json=body)
 assert first.status_code==200,first.text
 task_id=first.json()['id']
 assert c.post(mobile+'/agenda',headers=device,json=body).json()==first.json()
 assert c.post(mobile+'/agenda',headers=device,json={**body,'title':'Titolo diverso'}).status_code==409
 tasks=c.get('/api/tasks').json()
 assert [(task['id'],task['title'],task['reminders'],task['scope']) for task in tasks]==[(task_id,body['title'],[60],'personal')]
 updated={**body,'title':'Scadenza spostata dal Web','due_at':'2030-05-05','scope':'personal'}
 assert c.put('/api/tasks/'+str(task_id),headers=h,json=updated).status_code==200
 assert c.get(mobile+'/agenda/'+str(task_id),headers=device).json()['due_at']=='2030-05-05'
 appointment={**body,'request_id':'b'*32,'title':'Appuntamento sintetico','kind':'appointment'}
 assert c.post(mobile+'/agenda',headers=device,json={**appointment,'due_at':None}).status_code==400
 assert c.post(mobile+'/agenda',headers=device,json=appointment).status_code==200
 assert c.post(permission,headers=h,json={'enabled':False}).status_code==200
 assert c.post(mobile+'/agenda',headers=device,json=body).status_code==403
 assert c.get(mobile+'/agenda',headers=device).status_code==200
 c.close()


def test_work_management_checks_permissions_and_syncs_open_and_completed(tmp_path):
 c,h=init(tmp_path)
 pairing='/api/work-mobile'
 agenda='/api/mobile/v1/work/agenda'
 create_user(c,h,'manager')
 sign_in(c,h,'manager')
 own=c.post('/api/tasks',headers=h,json={'title':'Scadenza sintetica','due_at':'2030-05-04','labels':['Verifica'],'reminders':[60]}).json()['id']
 sign_in(c,h,'admin')
 shared=c.post('/api/tasks',headers=h,json={'title':'Scadenza condivisa','scope':'common'}).json()['id']
 sign_in(c,h,'manager')
 code=c.post(pairing+'/pair',headers=h).json()['code']
 device={'Authorization':'Bearer '+c.post('/api/mobile/v1/work/pair',json={'code':code}).json()['device_token']}
 device_id=c.get(pairing+'/devices').json()[0]['id']
 permission=pairing+'/devices/'+device_id+'/creation'
 own_path=f'{agenda}/{own}'
 shared_path=f'{agenda}/{shared}'
 detail=lambda path:c.get(path,headers=device).json()
 act=lambda path,action,revision:c.post(path+'/action',headers=device,json={'revision':revision,'action':action})
 original=detail(own_path)
 assert not original['can_edit']
 assert act(own_path,'complete',original['revision']).status_code==403
 assert c.post(permission,headers=h,json={'enabled':True}).status_code==200
 assert detail(own_path)['can_edit']
 assert not detail(shared_path)['can_edit']
 assert act(shared_path,'delete',detail(shared_path)['revision']).status_code==403
 edit={'revision':original['revision'],'title':'Scadenza spostata da Android','description':'','priority':'high','due_at':'2030-05-05'}
 assert c.post(own_path+'/edit',headers=device,json={**edit,'due_at':'2030-02-31'}).status_code==400
 assert c.post(own_path+'/edit',headers=device,json=edit).status_code==200
 assert c.post(own_path+'/edit',headers=device,json=edit).status_code==409
 web=c.get('/api/tasks/'+str(own)).json()
 assert (web['title'],web['due_at'],web['labels'],web['reminders'])==(edit['title'],edit['due_at'],['Verifica'],[60])
 rev=detail(own_path)['revision']
 assert act(own_path,'complete',rev).status_code==200
 assert act(own_path,'complete',rev).status_code==409
 assert own not in [row['id'] for row in c.get(agenda,headers=device).json()['items']]
 assert own in [row['id'] for row in c.get(agenda,headers=device,params={'completed':True}).json()['items']]
 assert act(own_path,'reopen',detail(own_path)['revision']).status_code==200
 assert c.get('/api/tasks/'+str(own)).json()['status']=='todo'
 assert c.post(permission,headers=h,json={'enabled':False}).status_code==200
 assert act(own_path,'delete',detail(own_path)['revision']).status_code==403
 assert c.post(permission,headers=h,json={'enabled':True}).status_code==200
 assert act(own_path,'delete',detail(own_path)['revision']).status_code==200
 assert c.get('/api/tasks/'+str(own)).status_code==404
 c.close()


def test_work_mobile_completes_only_authorized_courses(tmp_path):
 c,h=init(tmp_path)
 alice=create_user(c,h,'alice')
 bob=create_user(c,h,'bob')
 first=create_course(c,h,'MZ1')
 second=create_course(c,h,'MZ2')
 for course,member in ((first,alice),(second,bob)):
  assert c.put(f'/api/courses/{course}/assignees',headers=h,json={'user_ids':[member]}).status_code==200
 task=c.post('/api/tasks',headers=h,json={
  'title':'Scadenza sintetica per CdS','scope':'common','completion_mode':'per_course'
 })
 assert task.status_code==200,task.text
 tid=task.json()['id']
 agenda='/api/mobile/v1/work/agenda'
 path=f'{agenda}/{tid}'
 def pair(name):
  sign_in(c,h,name)
  code=c.post('/api/work-mobile/pair',headers=h).json()['code']
  device=c.post('/api/mobile/v1/work/pair',json={'code':code}).json()['device_token']
  did=c.get('/api/work-mobile/devices').json()[0]['id']
  assert c.post(f'/api/work-mobile/devices/{did}/creation',headers=h,json={'enabled':True}).status_code==200
  return {'Authorization':'Bearer '+device}
 def act(device,action,course,revision):
  return c.post(path+'/action',headers=device,json={'revision':revision,'action':action,'course_id':course})
 first_device=pair('alice')
 first_detail=c.get(path,headers=first_device).json()
 assert not first_detail['can_toggle']
 assert [row['id'] for row in first_detail['courses']]==[first]
 assert act(first_device,'complete_course',second,first_detail['revision']).status_code==403
 assert act(first_device,'complete_course',first,first_detail['revision']).status_code==200
 assert c.get(f'/api/tasks/{tid}').json()['status']=='doing'
 second_device=pair('bob')
 second_detail=c.get(path,headers=second_device).json()
 assert [row['id'] for row in second_detail['courses']]==[second]
 assert act(second_device,'complete_course',second,second_detail['revision']).status_code==200
 assert c.get(f'/api/tasks/{tid}').json()['status']=='done'
 assert [row['id'] for row in c.get(agenda,headers=first_device,params={'completed':True}).json()['items']]==[tid]
 current_revision=c.get(path,headers=first_device).json()['revision']
 assert act(first_device,'reopen_course',first,current_revision).status_code==200
 assert c.get(f'/api/tasks/{tid}').json()['status']=='doing'
 c.close()


def test_quick_reschedule_keeps_fields_and_checks_revision(tmp_path):
 c,h=init(tmp_path);m="/api/mobile/v1/work";p="/api/work-mobile"
 tid=c.post("/api/tasks",headers=h,json={"title":"Impegno sintetico","description":"Fonte da conservare","due_at":"2030-05-04","reminders":[60],"labels":["Test"]}).json()["id"]
 code=c.post(p+"/pair",headers=h).json()["code"]
 token=c.post(m+"/pair",json={"code":code}).json()["device_token"]
 headers={"Authorization":"Bearer "+token}
 path=m+"/agenda/"+str(tid)
 detail=c.get(path,headers=headers).json()
 body={"revision":detail["revision"],"due_at":"2030-05-05"}
 assert c.post(path+"/reschedule",headers=headers,json=body).status_code==403
 device_id=c.get(p+"/devices").json()[0]["id"]
 assert c.post(p+"/devices/"+device_id+"/creation",headers=h,json={"enabled":True}).status_code==200
 assert c.post(path+"/reschedule",headers=headers,json={**body,"due_at":"2030-02-31"}).status_code==400
 assert c.post(path+"/reschedule",headers=headers,json=body).status_code==200
 assert c.post(path+"/reschedule",headers=headers,json=body).status_code==409
 web=next(t for t in c.get("/api/tasks").json() if t["id"]==tid)
 assert (web["title"],web["description"],web["due_at"],web["labels"],web["reminders"])==("Impegno sintetico","Fonte da conservare","2030-05-05",["Test"],[60])
 c.close()


def test_professional_notes_opt_in_and_permissions(tmp_path):
 c,h=init(tmp_path);m='/api/mobile/v1/work';p='/api/work-mobile'
 tid=c.post('/api/tasks',headers=h,json={'title':'Nota Web','description':'testo','kind':'note'}).json()['id']
 code=c.post(p+'/pair',headers=h).json()['code']
 token=c.post(m+'/pair',json={'code':code}).json()['device_token'];headers={'Authorization':'Bearer '+token}
 assert not any(t['id']==tid for t in c.get(m+'/agenda',headers=headers).json()['items'])
 assert any(t['id']==tid and t['description']=='testo' for t in c.get(m+'/agenda?include_notes=true',headers=headers).json()['items'])
 detail=c.get(m+'/agenda/'+str(tid),headers=headers).json()
 body={'revision':detail['revision'],'title':'Nota modificata','description':'Testo aggiornato','priority':'normal','due_at':None}
 assert c.post(m+'/agenda/'+str(tid)+'/edit',headers=headers,json=body).status_code==403
 did=c.get(p+'/devices').json()[0]['id'];assert c.post(p+'/devices/'+did+'/creation',headers=h,json={'enabled':True}).status_code==200
 assert c.post(m+'/agenda/'+str(tid)+'/edit',headers=headers,json=body).status_code==200
 assert c.get('/api/tasks/'+str(tid)).json()['description']=='Testo aggiornato'
 new={'request_id':'c'*32,'title':'Nota Android','kind':'note','description':'Testo'}
 assert c.post(m+'/agenda',headers=headers,json=new).status_code==200
 assert c.post(m+'/agenda',headers=headers,json={**new,'request_id':'d'*32,'due_at':'2030-01-01'}).status_code==400
 c.close()
