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
