"""Calendar-only mutations preserve unrelated data and enforce permissions."""
from test_workspace import init,create_user,sign_in

def test_work_reschedule(tmp_path):
 c,h=init(tmp_path)
 create_user(c,h,'calendaruser')
 created=c.post('/api/tasks',headers=h,json={'title':'Calendar synthetic','description':'Preserve me','kind':'appointment','due_at':'2099-12-10T09:30:00+01:00','start_at':'2099-12-01T08:00:00+01:00','status':'review','labels':['preserve'],'reminders':[60,1440]})
 assert created.status_code==200,created.text
 url='/api/tasks/'+str(created.json()['id'])
 old=c.get(url).json()
 body={'due_at':'2099-12-11T09:30:00+01:00','revision':old['work_revision']}
 assert c.post(url+'/reschedule',json=body).status_code==403
 assert c.post(url+'/reschedule',headers=h,json={**body,'due_at':'2099-11-30'}).status_code==400
 assert c.post(url+'/reschedule',headers=h,json={**body,'due_at':'2099-02-31'}).status_code==400
 assert c.post(url+'/reschedule',headers=h,json=body).status_code==200
 changed=c.get(url).json()
 assert changed['due_at']==body['due_at']
 for key in ('title','description','kind','status','start_at','labels','scope','assigned_to','courses','reminders','attachments','recurrence'):
  assert changed[key]==old[key],key
 assert c.post(url+'/reschedule',headers=h,json=body).status_code==409
 finished=c.post('/api/tasks',headers=h,json={'title':'Closed synthetic','status':'done','due_at':'2099-12-10'}).json()['id']
 closed=c.get('/api/tasks/'+str(finished)).json()
 assert c.post('/api/tasks/'+str(finished)+'/reschedule',headers=h,json={'due_at':'2099-12-12','revision':closed['work_revision']}).status_code==409
 sign_in(c,h,'calendaruser')
 assert c.post(url+'/reschedule',headers=h,json={'due_at':'2099-12-12','revision':changed['work_revision']}).status_code==403
 c.close()

def test_personal_reschedule(tmp_path):
 c,h=init(tmp_path)
 create_user(c,h,'calendaruser')
 p='/api/personal'
 assert c.post(p+'/unlock',headers=h,json={'pin':'123456','confirm':'123456'}).status_code==200
 item=c.post(p+'/items',headers=h,json={'title':'Private synthetic','description':'Private details','kind':'task','due_at':'2099-12-10T09:30:00','recurrence':'weekly','status':'todo'}).json()['id']
 url=p+'/items/'+str(item)+'/reschedule'
 body={'due_at':'2099-12-11T09:30:00','expected_due':'2099-12-10T09:30:00'}
 assert c.post(url,json=body).status_code==403
 assert c.post(url,headers=h,json={**body,'due_at':'bad'}).status_code==400
 assert c.post(url,headers=h,json=body).status_code==200
 result=next(t for t in c.get(p+'/items').json()['items'] if t['id']==item)
 assert result['due_at']==body['due_at'] and result['title']=='Private synthetic' and result['description']=='Private details' and result['recurrence']=='weekly' and result['status']=='todo'
 assert c.post(url,headers=h,json=body).status_code==409
 finished=c.post(p+'/items',headers=h,json={'title':'Private closed synthetic','kind':'task','status':'done','due_at':'2099-12-10'}).json()['id']
 assert c.post(p+'/items/'+str(finished)+'/reschedule',headers=h,json={'due_at':'2099-12-12','expected_due':'2099-12-10'}).status_code==409
 c.post(p+'/lock',headers=h)
 assert c.post(url,headers=h,json={**body,'expected_due':body['due_at']}).status_code==423
 sign_in(c,h,'calendaruser')
 assert c.post(p+'/unlock',headers=h,json={'pin':'123456','confirm':'123456'}).status_code==200
 assert c.post(url,headers=h,json={**body,'expected_due':body['due_at']}).status_code==404
 c.close()
