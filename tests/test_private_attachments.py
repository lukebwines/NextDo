from io import BytesIO
from zipfile import ZipFile

from pypdf import PdfWriter

from test_backup_import import client, upload
from test_workspace import create_user


def test_private_attachments_sync_authorization_export_and_restore(tmp_path, monkeypatch):
 c, h, creds = client(tmp_path)
 p = '/api/personal'
 m = '/api/mobile/v1'
 pin = {'pin': '123456'}
 create_user(c, h, 'second')
 assert c.post(p+'/unlock', headers=h, json={**pin, 'confirm': pin['pin']}).status_code == 200
 item = c.post(p+'/items', headers=h, json={'title': 'Impegno di prova', 'kind': 'appointment', 'due_at': '2099-12-15'}).json()['id']
 path = f'/items/{item}/attachments'
 writer = PdfWriter()
 writer.add_blank_page(width=200, height=200)
 pdf = BytesIO()
 writer.write(pdf)
 raw = pdf.getvalue()
 file = {'file': ('Prova è.pdf', raw, 'application/pdf')}
 assert c.post(p+path, files=file).status_code == 403
 created = c.post(p+path, headers=h, files=file)
 assert created.status_code == 200, created.text
 aid = created.json()['id']
 leaf = path+'/'+str(aid)
 pair = c.post(p+'/mobile/pair', headers=h).json()['code']
 device = c.post(m+'/pair', json={'code': pair}).json()['device_token']
 session = c.post(m+'/unlock', headers={'Authorization': 'Bearer '+device}, json=pin).json()['session_token']
 auth = {'Authorization': 'Bearer '+session}
 assert c.get(m+path, headers=auth).json()['used'] == len(raw)
 assert c.get(m+leaf, headers=auth).content == raw
 assert c.post(m+path, headers=auth, files={'file': ('sintetico.txt', b'nextdo', 'text/plain')}).status_code == 200
 assert len(c.get(p+path).json()['items']) == 2
 assert c.get(p+leaf).headers['content-disposition'].startswith('inline;')
 assert c.get(p+leaf+'?download=true').headers['content-disposition'].startswith('attachment;')
 with ZipFile(BytesIO(c.get(p+path+'/export').content)) as archive:
  assert archive.read(f'{aid}-Prova è.pdf') == raw
 assert c.post(p+path, headers=h, files={'file': ('file.html', b'synthetic', 'text/html')}).status_code == 400
 monkeypatch.setattr('app.private_attachments.MAX_ACCOUNT', len(raw))
 assert c.post(p+path, headers=h, files=file).status_code == 413
 assert c.post(p+'/transfers', headers=h, json={'action':'to_work','id':item,'confirm':True}).status_code == 409
 c.post('/api/logout', headers=h)
 assert c.post('/api/login', headers=h, json={'username':'second','password':'sample user password 123'}).status_code == 200
 assert c.get(p+leaf).status_code == 423
 assert c.post(p+'/unlock', headers=h, json={**pin, 'confirm': pin['pin']}).status_code == 200
 assert c.get(p+leaf).status_code == 404
 assert c.delete(p+leaf, headers=h).status_code == 404
 c.post('/api/logout', headers=h)
 assert c.post('/api/login', headers=h, json=creds).status_code == 200
 assert c.post(p+'/unlock', headers=h, json=pin).status_code == 200
 backup = c.get('/api/backup')
 assert backup.status_code == 200
 assert c.delete(m+leaf, headers=auth).status_code == 200
 assert c.get(p+leaf).status_code == 404
 assert upload(c,h,backup.content).status_code == 200
 assert c.post('/api/login', headers=h, json=creds).status_code == 200
 assert c.post(p+'/unlock', headers=h, json=pin).status_code == 200
 assert c.get(p+leaf).content == raw
 assert c.delete(p+f'/items/{item}', headers=h).status_code == 200
 from app.main import conn
 with conn() as db:
  assert db.execute('SELECT count(*) FROM private_item_attachments').fetchone()[0] == 0
 c.close()
