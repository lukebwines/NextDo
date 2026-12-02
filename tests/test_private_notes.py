from test_workspace import init, create_user, sign_in

def test_personal_notes_separate_from_agenda(tmp_path):
    c,h=init(tmp_path)
    assert c.post('/api/personal/unlock',headers=h,json={'pin':'123456','confirm':'123456'}).status_code==200
    base='/api/personal/items'
    note={'title':'Nota sintetica','description':'Testo della nota','kind':'note'}
    result=c.post(base,headers=h,json=note)
    assert result.status_code==200,result.text
    nid=result.json()['id']
    item=next(x for x in c.get(base).json()['items'] if x['id']==nid)
    assert item['kind']=='note' and item['due_at'] is None and item['description']==note['description']
    for changes in ({'due_at':'2030-01-01'},{'status':'done'},{'kind':'task'},{'priority':'urgent'}):
        assert c.post(base+'/'+str(nid),headers=h,json=changes).status_code==400
    assert c.post(base+'/'+str(nid),headers=h,json={'description':'Testo aggiornato'}).status_code==200
    assert c.post(base+'/'+str(nid)+'/reschedule',headers=h,json={'due_at':'2030-01-01','expected_due':None}).status_code==400
    code=c.post('/api/personal/mobile/pair',headers=h).json()['code']
    dev=c.post('/api/mobile/v1/pair',json={'code':code}).json()['device_token']
    token=c.post('/api/mobile/v1/unlock',headers={'Authorization':'Bearer '+dev},json={'pin':'123456'}).json()['session_token']
    headers={'Authorization':'Bearer '+token}
    assert any(x['id']==nid and x['description']=='Testo aggiornato' for x in c.get('/api/mobile/v1/items',headers=headers).json()['items'])
    assert c.post('/api/mobile/v1/items/'+str(nid),headers=headers,json={'description':'Modificata da Android'}).status_code==200
    assert any(x['id']==nid and x['description']=='Modificata da Android' for x in c.get(base).json()['items'])
    create_user(c,h,'colleague')
    sign_in(c,h,'colleague')
    assert c.post('/api/personal/unlock',headers=h,json={'pin':'123456','confirm':'123456'}).status_code==200
    assert c.get(base).json()['items']==[]
    assert c.post(base+'/'+str(nid),headers=h,json={'description':'Non autorizzata'}).status_code==404
    c.close()
