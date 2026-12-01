from test_workspace import init,create_user,sign_in

def test_search_notes_appointments_completed_accent_and_permissions(tmp_path):
 c,h=init(tmp_path)
 create_user(c,h,'searchuser')
 for title,kind,status in [('Caffè privato','note','todo'),('Caffè appuntamento','appointment','done'),('Caffè comune','task','todo')]:
  r=c.post('/api/tasks',headers=h,json={'title':title,'kind':kind,'status':status,'scope':'common' if title=='Caffè comune' else 'personal'})
  assert r.status_code==200,r.text
 assert {x['title'] for x in c.get('/api/search/work',params={'q':'caffe'}).json()['items']}=={'Caffè privato','Caffè appuntamento','Caffè comune'}
 sign_in(c,h,'searchuser')
 assert [x['title'] for x in c.get('/api/search/work',params={'q':'caffe'}).json()['items']]==['Caffè comune']
 c.close()

def test_web_paging_does_not_hide_entries_beyond_500(tmp_path):
 import sys
 c,h=init(tmp_path)
 create_user(c,h,'pageuser')
 mod=sys.modules['app.main']
 with mod.conn() as db:
  uid=db.execute("SELECT id FROM users WHERE username='admin'").fetchone()[0]
  db.executemany("INSERT INTO tasks(title,owner_id,scope,kind,status) VALUES(?,?,'personal','task','todo')",[(f'Synthetic row {i}',uid) for i in range(510)])
  db.execute("INSERT INTO tasks(title,owner_id,scope,kind,status) VALUES('Synthetic shared',?,'common','task','todo')",(uid,))
 seen=[]
 after=0
 while True:
  r=c.get('/api/tasks/page',params={'after':after})
  assert r.status_code==200,r.text
  page=r.json()
  seen.extend(x['title'] for x in page['items'])
  if page['next_after'] is None:break
  assert page['next_after']>after
  after=page['next_after']
 assert len(seen)==len(set(seen))==511
 assert 'Synthetic row 509' in seen
 sign_in(c,h,'pageuser')
 assert [x['title'] for x in c.get('/api/tasks/page').json()['items']]==['Synthetic shared']
 c.close()
