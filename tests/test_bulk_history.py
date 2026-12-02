from test_workspace import init, create_user, sign_in

def test_bulk_status_atomic_and_scoped(tmp_path):
    c,h=init(tmp_path)
    create_user(c,h,'bulkuser')
    private=c.post('/api/tasks',headers=h,json={'title':'Amministratore'}).json()['id']
    sign_in(c,h,'bulkuser')
    own=[c.post('/api/tasks',headers=h,json={'title':f'Sintetico {i}'}).json()['id'] for i in range(2)]
    def detail(tid):
        return c.get(f'/api/tasks/{tid}').json()
    def entry(tid):
        return {'id':tid,'revision':detail(tid)['work_revision']}
    selection=[entry(i) for i in own]
    endpoint='/api/tasks/bulk-status'
    assert c.post(endpoint,headers=h,json={'action':'complete','items':[selection[0],{'id':private,'revision':'a'*64}]}).status_code==404
    assert detail(own[0])['status']=='todo'
    assert c.post(endpoint,headers=h,json={'action':'complete','items':[selection[0],selection[0]]}).status_code==400
    assert c.post(endpoint,headers=h,json={'action':'complete','items':selection}).json()=={'updated':2}
    assert all(detail(i)['status']=='done' for i in own)
    assert c.post(endpoint,headers=h,json={'action':'complete','items':selection}).status_code==409
    assert c.post(endpoint,headers=h,json={'action':'reopen','items':[entry(i) for i in own]}).json()=={'updated':2}
    assert all(detail(i)['status']=='todo' for i in own)
    c.close()

def test_reminder_history_visible_and_mark_read(tmp_path):
    c,h=init(tmp_path)
    create_user(c,h,'historyuser')
    task=c.post('/api/tasks',headers=h,json={'title':'Sintetico','due_at':'2020-01-01','reminders':[60]}).json()['id']
    assert c.post('/api/reminders/process',headers=h).json()['processed']==1
    page=c.get('/api/notifications/history').json()
    assert page['unread']==1 and page['items'][0]['task_id']==task
    nid=page['items'][0]['id']
    assert c.post(f'/api/notifications/{nid}/read',headers=h).status_code==200
    assert c.get('/api/notifications/history').json()['unread']==0
    sign_in(c,h,'historyuser')
    assert c.get('/api/notifications/history').json()['items']==[]
    assert c.post(f'/api/notifications/{nid}/read',headers=h).status_code==404
    c.close()
