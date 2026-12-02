"""Real Chromium mouse drag test for NextDo Kanban permissions.

Runs only with Playwright installed. Uses a temporary database and synthetic
users; does not touch the Home Assistant installation or real user records.
"""
import io
import json
import os
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from datetime import date,timedelta
from PIL import Image
from urllib.request import urlopen

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'nextdo'))

def check(response):
 assert response.status_code==200, (response.status_code,response.text)
 return response.json()

def main():
 from fastapi.testclient import TestClient
 from playwright.sync_api import sync_playwright
 with tempfile.TemporaryDirectory() as directory:
  os.environ['NEXTDO_DATA']=directory
  from app import main as appmod
  client=TestClient(appmod.app)
  headers={'X-NextDo-CSRF':check(client.get('/api/csrf'))['csrf']}
  token=(Path(directory)/'setup-token').read_text()
  check(client.post('/api/setup',headers=headers,json={
   'username':'admin','display_name':'Test administrator',
   'password':'synthetic admin password 123','setup_token':token}))
  check(client.post('/api/login',headers=headers,json={
   'username':'admin','password':'synthetic admin password 123'}))
  check(client.post('/api/users',headers=headers,json={
   'username':'alice','display_name':'Test colleague Alice',
   'role':'user','password':'synthetic colleague password 123'}))
  check(client.post('/api/users',headers=headers,json={
   'username':'bob','display_name':'Test colleague Bob',
   'role':'user','password':'synthetic colleague password 123'}))
  users=check(client.get('/api/users'))
  ids={u['username']:u['id'] for u in users}
  project=check(client.post('/api/projects',headers=headers,json={
   'title':'Synthetic team project','scope':'independent',
   'member_ids':[ids['alice'],ids['bob']]}))
  pid=project['id']
  course_id=check(client.post('/api/courses',headers=headers,json={
   'code':'MZ01','name':'Synthetic course','active':True}))['id']
  check(client.post('/api/projects',headers=headers,json={
   'title':'Synthetic course project','scope':'cds',
   'course_ids':[course_id],'member_ids':[ids['alice']]}))
  unassigned=check(client.post('/api/tasks',headers=headers,json={
   'title':'Unassigned drag test','kind':'task','scope':'project','project_id':pid}))
  assigned=check(client.post('/api/tasks',headers=headers,json={
   'title':'Bob private assignment','kind':'task','scope':'project','project_id':pid,
   'assigned_to':ids['bob']}))
  for i in range(8):
   check(client.post('/api/tasks',headers=headers,json={
    'title':f'Dashboard appointment {i}', 'kind':'appointment',
    'scope':'personal','status':'review','due_at':None if i==7 else '2099-11-25T09:00:00'}))
  check(client.post('/api/tasks',headers=headers,json={
   'title':'Dashboard deadline review','kind':'task','scope':'personal','status':'review'}))
  check(client.post('/api/tasks',headers=headers,json={
   'title':'Dashboard completed appointment','kind':'appointment','scope':'personal','status':'done'}))
  check(client.post('/api/tasks',headers=headers,json={
   'title':'Dashboard private note','kind':'note','scope':'personal'}))
  for label,offset in [('today',0),('tomorrow',1),('past',-1),('later',14)]:
   check(client.post('/api/tasks',headers=headers,json={
    'title':'Dashboard '+label+' synthetic','kind':'task','scope':'personal',
    'due_at':(date.today()+timedelta(days=offset)).isoformat()}))
  check(client.post('/api/personal/unlock',headers=headers,json={'pin':'123456','confirm':'123456'}))
  trip_start=date.today()+timedelta(days=1)
  trip_end=trip_start+timedelta(days=8)
  weather_trip=check(client.post('/api/personal/trips',headers=headers,json={
   'title':'Synthetic weather compact','start':trip_start.isoformat(),'end':trip_end.isoformat()}))
  trip_url='/api/personal/trips/'+weather_trip['id']
  schedule_data=check(client.get(trip_url))
  schedule_data['manifest']['bookings'].append({'id':'synthetic-hotel','title':'Synthetic hotel roadmap','kind':'hotel','date':trip_start.isoformat()+' - '+(trip_start+timedelta(days=1)).isoformat(),'price':'EUR 120,50','place':'Synthetic address','lines':[],'fields':[],'locations':[{'id':'synthetic-location','label':'Synthetic hotel GPS','address':'Synthetic hotel, Los Angeles, CA, USA','lat':34.0,'lon':-118.1}]})
  schedule_data['manifest']['bookings'].append({'id':'synthetic-parking','title':'Synthetic parking roadmap','kind':'parking','date':trip_start.isoformat(),'place':"Via Triestina 216, Ca' Noghera, Venezia, Italy",'lines':[['Ingresso',trip_start.isoformat()]],'fields':[],'locations':[]})
  schedule_data['manifest']['bookings'].append({'id':'synthetic-car','title':'Synthetic rental car','kind':'car','date':trip_start.isoformat(),'place':'Synthetic rental car, Los Angeles, CA, USA','lines':[['Ritiro',trip_start.isoformat()]],'fields':[],'locations':[]})
  check(client.put(trip_url,headers=headers,json=schedule_data))
  place={'label':'Synthetic city, Test region','latitude':12.34,'longitude':34.56}
  check(client.post('/api/personal/trips/'+weather_trip['id']+'/weather-preference',headers=headers,json=place))
  check(client.post('/api/personal/lock',headers=headers))
  with socket.socket() as sock:
   sock.bind(('127.0.0.1',0)); port=sock.getsockname()[1]
  base=f'http://127.0.0.1:{port}/'
  env=os.environ.copy()
  env['PYTHONPATH']=str(ROOT/'nextdo')
  server=subprocess.Popen([sys.executable,'-m','uvicorn','app.main:app',
      '--host','127.0.0.1','--port',str(port),'--no-access-log'],
      env=env,cwd=ROOT,stdout=subprocess.DEVNULL,stderr=subprocess.PIPE,text=True)
  try:
   for _ in range(80):
    if server.poll() is not None:raise RuntimeError('NextDo server exited')
    try:
     with urlopen(base+'api/csrf',timeout=2) as resp:
      if resp.status==200:break
    except Exception:time.sleep(.15)
   else:raise RuntimeError('NextDo server failed to start')
   with sync_playwright() as play:
    browser=play.chromium.launch(headless=True)
    try:
     dashboard_page=browser.new_page(viewport={'width':1365,'height':930})
     dashboard_page.goto(base,wait_until='networkidle')
     dashboard_page.locator('input[name="username"]').fill('admin')
     dashboard_page.locator('input[name="password"]').fill('synthetic admin password 123')
     dashboard_page.get_by_role('button',name='Accedi').click()
     dashboard_page.locator('.dash-task-row',has_text='Dashboard appointment 7').wait_for()
     create=dashboard_page.get_by_role('group',name='Crea in area professionale')
     assert create.bounding_box()['y']<dashboard_page.locator('.bento-grid').bounding_box()['y']
     create.get_by_role('button',name='Nuovo appuntamento').click()
     dialog=dashboard_page.locator('.modal')
     assert dialog.get_by_role('heading',name='Nuovo appuntamento',exact=True).is_visible()
     assert dialog.locator('select[name="kind"]').input_value()=='appointment'
     assert dialog.evaluate('(box) => box.contains(document.activeElement)')
     dashboard_page.keyboard.press('Escape')
     dialog.wait_for(state='detached')
     assert create.get_by_role('button',name='Nuovo appuntamento').evaluate('(button) => document.activeElement===button')
     dashboard_page.set_viewport_size({'width':360,'height':640})
     for theme in ('classic','elegance'):
      dashboard_page.evaluate("(theme)=>document.body.classList.toggle('elegance-dynamic',theme==='elegance')",theme)
      create.get_by_role('button',name='Nuova scadenza / attività').click()
      mobile_dialog=dashboard_page.get_by_role('dialog',name='Nuova scadenza / attività')
      assert mobile_dialog.evaluate('(box)=>box.scrollWidth<=box.clientWidth && box.getBoundingClientRect().bottom<=innerHeight')
      assert mobile_dialog.locator('input[name="title"]').evaluate("(field)=>getComputedStyle(field).fontSize==='16px'")
      dashboard_page.keyboard.press('Escape')
     dashboard_page.evaluate("document.body.classList.remove('elegance-dynamic')")
     dashboard_page.set_viewport_size({'width':1365,'height':930})
     assert dashboard_page.locator('.dash-task-row',has_text='Dashboard appointment').count()==8
     assert dashboard_page.locator('.dash-task-row',has_text='Dashboard deadline review').count()==1
     assert dashboard_page.locator('.dash-task-row',has_text='Dashboard completed appointment').count()==0
     assert dashboard_page.locator('.dash-task-row',has_text='Dashboard private note').count()==0
     pending=dashboard_page.locator('.dash-task-row',has_text='Dashboard appointment 7')
     assert 'Da verificare' in pending.inner_text() and 'Senza data' in pending.inner_text()
     assert pending.locator('input[type="checkbox"]').is_enabled()
     pending.locator('input[type="checkbox"]').click()
     dashboard_page.get_by_role('button',name='Conferma e completa',exact=True).wait_for()
     dashboard_page.get_by_role('button',name='Annulla',exact=True).click()
     assert pending.is_visible()
     dashboard_page.get_by_role('button',name='Da verificare: 9 attività, apri elenco filtrato').click()
     assert dashboard_page.locator('.rowtask',has_text='Dashboard appointment').count()==8
     assert dashboard_page.locator('.rowtask',has_text='Dashboard deadline review').count()==1
     dashboard_page.locator('.rowtask',has_text='Dashboard deadline review').locator('input[type="checkbox"]').click()
     dashboard_page.get_by_role('button',name='Conferma e completa',exact=True).click()
     dashboard_page.locator('.rowtask',has_text='Dashboard deadline review').wait_for(state='detached')
     dashboard_page.get_by_role('button',name='Dashboard',exact=True).click()
     assert '30 giorni' in dashboard_page.locator('.metric-done').inner_text()
     dashboard_page.locator('.metric-done').click()
     dashboard_page.locator('.archive-results .rowtask',has_text='Dashboard completed appointment').wait_for()
     assert dashboard_page.locator('.archive-results .rowtask',has_text='Dashboard deadline review').count()==1
     assert dashboard_page.locator('.archive-results .rowtask').count()==2
     with appmod.conn() as db:
      uid=db.execute("SELECT id FROM users WHERE username='admin'").fetchone()[0]
      db.executemany("INSERT INTO tasks(title,owner_id,scope,kind,status) VALUES(?,?,'personal','task','todo')",[(f'Paged synthetic {i:03d}',uid) for i in range(511)])
     dashboard_page.get_by_role('button',name='Aggiorna dati',exact=True).click()
     dashboard_page.get_by_role('button',name='Attività e scadenze',exact=True).click()
     dashboard_page.get_by_label('Cerca attività',exact=True).fill('Paged synthetic')
     dashboard_page.get_by_text('511 elementi',exact=True).wait_for()
     assert dashboard_page.locator('main .rowtask',has_text='Paged synthetic').count()==50
     dashboard_page.get_by_role('button',name='Successiva →',exact=True).click()
     assert dashboard_page.get_by_text('Pagina 2 di 11',exact=True).is_visible()
     dashboard_page.get_by_role('button',name='Aggiorna dati',exact=True).click()
     dashboard_page.get_by_text('Pagina 2 di 11',exact=True).wait_for()
     dashboard_page.get_by_label('Cerca attività',exact=True).fill('Paged synthetic 510')
     assert dashboard_page.locator('main .rowtask',has_text='Paged synthetic 510').count()==1
     with appmod.conn() as db:
      db.execute("DELETE FROM tasks WHERE title LIKE 'Paged synthetic %'")
     dashboard_page.get_by_role('button',name='Aggiorna dati',exact=True).click()
     dashboard_page.get_by_text('0 elementi',exact=True).wait_for()
     dashboard_page.get_by_role('button',name='Impostazioni',exact=True).click()
     # Elegance is opt-in; toggling must preserve data and survive reload.
     style=dashboard_page.get_by_label('Stile grafico',exact=True)
     style.wait_for()
     assert style.input_value()=='classic'
     style.select_option('elegance')
     assert dashboard_page.evaluate("document.body.classList.contains('elegance-dynamic')")
     assert dashboard_page.evaluate("getComputedStyle(document.body).getPropertyValue('--bg').trim()")=='#101619'
     dashboard_page.get_by_role('button',name='Dashboard',exact=True).click()
     dashboard_page.reload(wait_until='networkidle')
     dashboard_page.locator('.mini-day.today').wait_for()
     assert dashboard_page.evaluate("document.body.classList.contains('elegance-dynamic')")
     assert dashboard_page.locator('.bento-upcoming',has_text='Dashboard today synthetic').count()==1
     dashboard_page.get_by_role('button',name='Impostazioni',exact=True).click()
     style=dashboard_page.get_by_label('Stile grafico',exact=True)
     assert style.input_value()=='elegance'
     style.select_option('classic')
     assert not dashboard_page.evaluate("document.body.classList.contains('elegance-dynamic')")
     assert dashboard_page.evaluate("getComputedStyle(document.body).getPropertyValue('--bg').trim()")=='#071729'
     dashboard_page.get_by_label('Periodo contatore completate').select_option('7')
     dashboard_page.get_by_role('button',name='Salva periodo').click()
     dashboard_page.get_by_text('Periodo salvato',exact=True).wait_for()
     dashboard_page.locator('.settings-link',has_text='Archivio e spazio').click()
     dashboard_page.locator('.storage-kpis').wait_for()
     dashboard_page.get_by_role('button',name='Verifica selezione ed esporta').click()
     dashboard_page.get_by_role('link',name='Scarica ZIP ordinato').wait_for()
     dashboard_page.locator('.modalback').click(position={'x':4,'y':4})
     dashboard_page.get_by_role('button',name='Dashboard',exact=True).click()
     assert '7 giorni' in dashboard_page.locator('.metric-done').inner_text()
     assert dashboard_page.locator('.bento-overdue',has_text='Dashboard past synthetic').count()==1
     assert dashboard_page.locator('.bento-upcoming',has_text='Dashboard today synthetic').count()==1
     assert dashboard_page.locator('.bento-upcoming',has_text='Dashboard tomorrow synthetic').count()==1
     assert dashboard_page.locator('.bento-later',has_text='Dashboard later synthetic').count()==1
     assert dashboard_page.locator('.dashboard-work').count()==0
     assert dashboard_page.locator('.mini-day').count()==42
     dashboard_page.locator('.extract-action').click()
     extract_dialog=dashboard_page.get_by_role('dialog',name='Incolla nota e rileva scadenze')
     extract_dialog.locator('textarea').fill('Scadenza sintetica da verificare')
     dashboard_page.once('dialog',lambda dialog:dialog.dismiss())
     extract_dialog.get_by_role('button',name='Annulla',exact=True).click()
     assert extract_dialog.is_visible()
     dashboard_page.route('**/api/extract',lambda route:route.fulfill(json={'title':'Scadenza sintetica','description':'Fonte sintetica','detected_dates':['2030-05-04'],'priority':'normal'}))
     extract_dialog.get_by_role('button',name='Analizza testo').click()
     proposed=dashboard_page.get_by_role('dialog',name='Nuova scadenza / attività')
     proposed.wait_for()
     proposed_due=proposed.locator('input[name="due_at"]')
     assert proposed_due.get_attribute('type')=='date'
     assert proposed_due.input_value()=='2030-05-04'
     proposed.get_by_role('button',name='Annulla',exact=True).click()
     proposed.wait_for(state='detached')
     dashboard_page.unroute('**/api/extract')
     dashboard_page.locator('.metric-tomorrow').click()
     assert dashboard_page.locator('.rowtask',has_text='Dashboard tomorrow synthetic').count()==1
     assert dashboard_page.locator('.rowtask',has_text='Dashboard today synthetic').count()==0
     dashboard_page.get_by_role('button',name='Dashboard',exact=True).click()
     dashboard_page.locator('.mini-day.today').click()
     cal=dashboard_page.locator('.interactive-calendar')
     assert cal.get_by_label('Vista calendario').input_value()=='day'
     assert cal.get_by_label('Vai alla data').input_value()==date.today().isoformat()
     assert cal.locator('.calendar-event-row',has_text='Dashboard today synthetic').count()==1
     assert cal.locator('.calendar-event-row',has_text='Dashboard tomorrow synthetic').count()==0
     cal.get_by_role('button',name='Apri agenda del giorno').click()
     dashboard_page.get_by_role('button',name='← Torna al calendario').click()
     assert cal.get_by_label('Vai alla data').input_value()==date.today().isoformat()
     cal.get_by_role('button',name='Nuova nota',exact=True).click()
     dirty=dashboard_page.get_by_role('dialog',name='Nuova nota')
     dirty.get_by_label('Titolo *').fill('Unsaved synthetic')
     dashboard_page.once('dialog',lambda dialog:dialog.dismiss())
     dirty.get_by_role('button',name='Annulla',exact=True).click()
     assert dirty.is_visible()
     dashboard_page.once('dialog',lambda dialog:dialog.accept())
     dirty.get_by_role('button',name='Annulla',exact=True).click()
     dirty.wait_for(state='detached')
     dashboard_page.get_by_label('Cerca impegni professionali').fill('Dashboard private note')
     dashboard_page.get_by_label('Cerca impegni professionali').press('Enter')
     search_dialog=dashboard_page.get_by_role('dialog',name='Ricerca · Area Professionale')
     search_dialog.get_by_role('button',name='Dashboard private note',exact=False).wait_for()
     search_dialog.get_by_role('button',name='Chiudi',exact=True).click()
     dashboard_page.get_by_role('button',name='Impostazioni',exact=True).click()
     dashboard_page.locator('.settings-link',has_text='Profilo e preferenze').click()
     assert dashboard_page.locator('.settings-content',has_text='Il mio profilo').count()==1
     assert dashboard_page.locator('.settings-content',has_text='Regola automatica · Email → ICS').count()==0
     dashboard_page.locator('.settings-link',has_text='Automazioni').click()
     dashboard_page.get_by_role('heading',name='Regola automatica · Email → ICS').wait_for()
     assert dashboard_page.locator('.settings-content',has_text='Il mio profilo').count()==0
     dashboard_page.locator('.settings-link',has_text='Sicurezza e backup').click()
     dashboard_page.get_by_role('button',name='Importa backup NextDo').wait_for()
     dashboard_page.set_viewport_size({'width':390,'height':844})
     dashboard_page.get_by_role('button',name='Apri menu').click()
     dashboard_page.get_by_role('button',name='Dashboard',exact=True).click()
     assert dashboard_page.locator('.bento-upcoming').is_visible()
     assert dashboard_page.evaluate('document.documentElement.scrollWidth <= window.innerWidth+1')
     dashboard_page.get_by_role('button',name='Apri menu').click()
     dashboard_page.get_by_role('button',name='Impostazioni',exact=True).click()
     dashboard_page.locator('.settings-link',has_text='App Android').click()
     dashboard_page.get_by_role('button',name='Dispositivi e associazione').wait_for()
     # Universal creation works in settings; calendar keeps the chosen day after saving.
     dashboard_page.set_viewport_size({'width':1365,'height':930})
     dashboard_page.get_by_role('button',name='Crea impegno',exact=True).click()
     dashboard_page.get_by_role('dialog',name='Crea impegno · Area Professionale').get_by_role('button',name='Nuova nota',exact=True).click()
     assert dashboard_page.get_by_role('dialog',name='Nuova nota').locator('.quick-create-advanced').evaluate('(e)=>!e.open')
     dashboard_page.keyboard.press('Escape')
     dashboard_page.get_by_role('button',name='Calendario',exact=True).click()
     cal=dashboard_page.locator('.interactive-calendar')
     chosen=(date.today()+timedelta(days=3)).isoformat()
     cal.get_by_label('Vai alla data').fill(chosen)
     cal.get_by_label('Vista calendario').select_option('week')
     assert cal.locator('.interactive-calendar-grid .day:not(.head)').count()==7
     day_cell=cal.locator('[data-calendar-day="'+chosen+'"]')
     day_cell.locator('.calendar-day-number').click()
     assert cal.locator('.calendar-day-detail h2').evaluate('(e)=>document.activeElement===e')
     day_cell.locator('.calendar-cell-add').click()
     chooser=dashboard_page.get_by_role('dialog',name='Crea impegno · Area Professionale')
     chooser.get_by_role('button',name='Nuova nota',exact=True).click()
     note_dialog=dashboard_page.get_by_role('dialog',name='Nuova nota')
     assert note_dialog.locator('input[name="due_at"]').input_value().startswith(chosen)
     dashboard_page.keyboard.press('Escape')
     note_dialog.wait_for(state='detached')
     cal.get_by_label('Vista calendario').select_option('day')
     assert cal.locator('.interactive-calendar-grid').count()==0
     cal.get_by_role('button',name='Nuovo appuntamento',exact=True).click()
     dialog=dashboard_page.get_by_role('dialog',name='Nuovo appuntamento',exact=True)
     assert dialog.locator('input[name="due_at"]').input_value()==chosen
     dialog.get_by_label('Titolo *',exact=True).fill('Calendar synthetic new')
     dialog.get_by_role('button',name='Crea attività',exact=True).click()
     row=cal.locator('.calendar-event-row',has_text='Calendar synthetic new')
     row.wait_for()
     row.get_by_role('button',name='Riprogramma',exact=True).click()
     schedule=dashboard_page.get_by_role('dialog',name='Riprogramma · Area Professionale')
     schedule.get_by_role('button',name='Domani',exact=True).click()
     assert schedule.get_by_label('Nuova data').input_value()==(date.today()+timedelta(days=1)).isoformat()
     schedule.get_by_role('button',name='Salva nuova data').click()
     schedule.wait_for(state='detached')
     cal.get_by_label('Vai alla data').fill((date.today()+timedelta(days=1)).isoformat())
     row.wait_for()
     cal.get_by_label('Vista calendario').select_option('month')
     source=cal.locator('.interactive-calendar-grid .item',has_text='Calendar synthetic new')
     target=cal.locator('[data-calendar-day="'+chosen+'"]')
     target.wait_for()
     source.drag_to(target)
     schedule.wait_for()
     assert source.is_visible()
     assert schedule.get_by_label('Nuova data').input_value()==chosen
     schedule.get_by_role('button',name='Salva nuova data').click()
     schedule.wait_for(state='detached')
     cal.get_by_label('Vai alla data').fill(chosen)
     row.wait_for()
     dashboard_page.set_viewport_size({'width':390,'height':844})
     cal.get_by_label('Vista calendario').select_option('month')
     assert dashboard_page.evaluate('document.documentElement.scrollWidth <= window.innerWidth+1')
     dashboard_page.close()
     weather_page=browser.new_page(viewport={'width':1365,'height':930})
     weather_page.route('**/api/personal/weather/forecast',lambda route:route.fulfill(json={
      'source':'Open-Meteo','updated_at':'2027-01-01T10:00:00Z',
      'current':{'temperature':13,'icon':'cloud-sun','condition':'Parzialmente nuvoloso','time':'2027-01-01T02:00'},
      'days':[{'date':(trip_start+timedelta(days=i)).isoformat(),'min':11,'max':19,'rain':25,'icon':'rain','condition':'Pioggia'} for i in range(9)]
     }))
     weather_page.goto(base,wait_until='networkidle')
     weather_page.locator('input[name="username"]').fill('admin')
     weather_page.locator('input[name="password"]').fill('synthetic admin password 123')
     weather_page.get_by_role('button',name='Accedi').click()
     weather_page.get_by_role('button',name='Area personale',exact=True).click()
     weather_page.locator('input[name="pin"]').fill('123456')
     weather_page.get_by_role('button',name='Sblocca',exact=True).click()
     weather_page.locator('.personal-custom-shell > .toolbar').get_by_role('button',name='Nuova scadenza personale',exact=True).click()
     personal_dialog=weather_page.locator('[data-personal-modal] .modal')
     assert personal_dialog.get_by_role('heading',name='Nuova scadenza personale').is_visible()
     assert personal_dialog.locator('select[name="kind"]').input_value()=='deadline'
     assert not personal_dialog.locator('details').evaluate('(element) => element.open')
     personal_dialog.get_by_label('Titolo',exact=True).fill('Scadenza sintetica Caffè')
     personal_dialog.get_by_label('Data',exact=True).fill('2099-12-15')
     personal_dialog.get_by_role('button',name='Salva',exact=True).click()
     search=weather_page.get_by_role('searchbox',name='Cerca impegni')
     search.fill('caffe')
     weather_page.locator('.personal-agenda-results button',has_text='Scadenza sintetica Caffè').click()
     from io import BytesIO
     from pypdf import PdfWriter
     pdf=BytesIO()
     writer=PdfWriter()
     writer.add_blank_page(width=200,height=200)
     writer.write(pdf)
     panel=personal_dialog.locator('.personal-attachments')
     panel.get_by_label('Scegli un file').set_input_files({'name':'Documento sintetico.pdf','mimeType':'application/pdf','buffer':pdf.getvalue()})
     panel.get_by_role('button',name='Carica allegato').click()
     panel.get_by_text('Documento sintetico.pdf',exact=True).wait_for()
     with weather_page.expect_download() as downloaded:
      panel.get_by_role('link',name='Scarica',exact=True).click()
     assert Path(downloaded.value.path()).read_bytes()==pdf.getvalue()
     preview=os.environ.get('NEXTDO_PREVIEW_DIR')
     if preview:
      weather_page.set_viewport_size({'width':390,'height':844})
      for theme in ('classico','elegance'):
       weather_page.evaluate("(theme)=>document.body.classList.toggle('elegance-dynamic',theme==='elegance')",theme)
       panel.scroll_into_view_if_needed()
       weather_page.screenshot(path=str(Path(preview)/('NextDo-Allegati-Web-'+theme+'.png')))
      weather_page.evaluate("document.body.classList.remove('elegance-dynamic')")
      weather_page.set_viewport_size({'width':1365,'height':930})
     weather_page.once('dialog',lambda dialog:dialog.accept())
     panel.get_by_role('button',name='Elimina allegato').click()
     panel.get_by_text('Documento sintetico.pdf',exact=True).wait_for(state='detached')
     personal_dialog.get_by_label('Stato',exact=True).select_option('done')
     personal_dialog.get_by_role('button',name='Salva',exact=True).click()
     weather_page.locator('.personal-agenda-results').get_by_text('Nessun impegno corrispondente.').wait_for()
     weather_page.get_by_label('Filtra gli impegni per stato').select_option('done')
     weather_page.locator('.personal-agenda-results button',has_text='Scadenza sintetica Caffè').wait_for()
     weather_page.get_by_role('button',name='← Area personale',exact=True).click()
     cal=weather_page.locator('.personal-interactive-calendar')
     cal.wait_for()
     private_day=(date.today()+timedelta(days=4)).isoformat()
     cal.get_by_label('Vai alla data').fill(private_day)
     cal.get_by_role('button',name='Nuovo appuntamento personale',exact=True).click()
     assert personal_dialog.get_by_label('Data',exact=True).input_value()==private_day
     personal_dialog.get_by_label('Titolo',exact=True).fill('Private calendar synthetic')
     personal_dialog.get_by_role('button',name='Salva',exact=True).click()
     row=cal.locator('.calendar-event-row',has_text='Private calendar synthetic')
     row.wait_for()
     row.get_by_role('button',name='Riprogramma',exact=True).click()
     schedule=weather_page.get_by_role('dialog',name='Riprogramma · Area Personale')
     schedule.get_by_role('button',name='Domani',exact=True).click()
     schedule.get_by_role('button',name='Salva nuova data').click()
     schedule.wait_for(state='detached')
     cal.get_by_label('Vai alla data').fill((date.today()+timedelta(days=1)).isoformat())
     row.wait_for()
     weather_page.get_by_role('button',name='Crea impegno',exact=True).click()
     weather_page.get_by_role('dialog',name='Crea impegno · Area Personale').get_by_role('button',name='Nuova attività o promemoria',exact=True).click()
     assert personal_dialog.get_by_label('Data',exact=True).input_value()==(date.today()+timedelta(days=1)).isoformat()
     weather_page.keyboard.press('Escape')
     personal_dialog.wait_for(state='detached')
     weather_page.get_by_role('button',name='Apri Viaggi',exact=True).click()
     weather_page.get_by_role('button',name='Apri viaggio Synthetic weather compact',exact=True).click()
     weather_page.locator('.weather-widget').wait_for()
     weather_page.get_by_label('Cerca impegni personali').fill('Private calendar synthetic')
     weather_page.get_by_label('Cerca impegni personali').press('Enter')
     search_dialog=weather_page.get_by_role('dialog',name='Ricerca · Area Personale')
     search_dialog.get_by_role('button',name='Private calendar synthetic',exact=False).wait_for()
     search_dialog.get_by_role('button',name='Chiudi',exact=True).click()
     weather_page.get_by_role('button',name='Crea impegno',exact=True).click()
     weather_page.get_by_role('dialog',name='Crea impegno · Area Personale').get_by_role('button',name='Nuova attività o promemoria').click()
     personal_dialog.get_by_label('Titolo',exact=True).fill('Created while in trip')
     personal_dialog.get_by_role('button',name='Salva',exact=True).click()
     personal_dialog.wait_for(state='detached')
     assert weather_page.locator('.weather-widget').is_visible()
     weather_page.get_by_role('button',name='+ Prenotazione',exact=True).click()
     booking_dialog=weather_page.get_by_role('dialog',name='Prenotazione',exact=True)
     booking_dialog.locator('input[name="title"]').fill('Prenotazione sintetica non salvata')
     weather_page.once('dialog',lambda dialog:dialog.dismiss())
     booking_dialog.get_by_role('button',name='Annulla',exact=True).click()
     assert booking_dialog.is_visible()
     assert booking_dialog.locator('input[name="title"]').input_value()=='Prenotazione sintetica non salvata'
     weather_page.once('dialog',lambda dialog:dialog.accept())
     booking_dialog.get_by_role('button',name='Annulla',exact=True).click()
     booking_dialog.wait_for(state='detached')
     weather_page.get_by_role('button',name='Roadmap',exact=True).click()
     weather_page.get_by_role('heading',name='Mappa della giornata',exact=True).wait_for()
     weather_page.get_by_role('heading',name='Prenotazioni della giornata',exact=True).wait_for()
     weather_page.get_by_role('heading',name='Synthetic hotel roadmap',exact=True).wait_for()
     assert 'Check-in' in weather_page.locator('.travel-card',has=weather_page.get_by_role('heading',name='Synthetic hotel roadmap',exact=True)).last.inner_text()
     tile_requests=[];geocode_requests=[]
     tile_image=io.BytesIO()
     Image.new('RGB',(768,768),(220,230,238)).save(tile_image,format='PNG')
     tile_png=tile_image.getvalue()
     def fake_map_tile(route):
      tile_requests.append(route.request.url)
      route.fulfill(status=200,content_type='image/png',body=tile_png)
     def fake_geocode(route):
      query=route.request.post_data_json['query']
      geocode_requests.append(query)
      if 'Triestina' in query:
       results=[{'address':"Via Triestina 216, Ca' Noghera, Venezia, Italy",'lat':45.5,'lon':12.35,'map':'https://www.google.com/maps/search/?api=1&query=45.5%2C12.35','source':'Geoapify / OpenStreetMap'}]
      else:
       results=[
        {'address':'5251 West 98th Street, Los Angeles, CA 90045, USA','lat':33.95,'lon':-118.38,'map':'https://www.google.com/maps/search/?api=1&query=33.95%2C-118.38','source':'Geoapify / OpenStreetMap'},
        {'address':'Alternate rental location, Los Angeles, CA, USA','lat':34.1,'lon':-118.2,'map':'https://www.google.com/maps/search/?api=1&query=34.1%2C-118.2','source':'Geoapify / OpenStreetMap'}
       ]
      route.fulfill(status=200,content_type='application/json',body=json.dumps(results))
     weather_page.route('**/api/personal/geocode',fake_geocode)
     weather_page.route('**/api/personal/trips/*/timeline/map/*/*/*',fake_map_tile)
     weather_page.get_by_role('button',name='Prepara mappa della giornata',exact=True).click()
     ambiguous=weather_page.get_by_role('dialog',name='Conferma località ambigue')
     ambiguous.wait_for()
     assert len(geocode_requests)==2,'Only the two unlocated destinations should be geocoded'
     assert ambiguous.locator('select').count()==1,'Only the ambiguous result should require confirmation'
     ambiguous.locator('select').select_option('0')
     ambiguous.get_by_role('button',name='Conferma e salva mappa',exact=True).click()
     ambiguous.wait_for(state='detached')
     weather_page.get_by_text('Geoapify · © OpenMapTiles · © OpenStreetMap contributors',exact=True).wait_for()
     assert weather_page.locator('.roadmap-map .roadmap-marker').count()==3
     assert len(tile_requests)>=1,'Map tiles must load automatically after preparation'
     weather_page.get_by_role('button',name='Venezia',exact=True).click()
     assert weather_page.locator('.roadmap-map .roadmap-marker').count()==1
     weather_page.get_by_role('button',name='Los Angeles',exact=True).click()
     assert weather_page.locator('.roadmap-map .roadmap-marker').count()==2
     weather_page.locator('.roadmap-area-tabs').get_by_role('button',name='Panoramica',exact=True).click()
     assert weather_page.locator('.roadmap-map .roadmap-marker').count()==3
     weather_page.locator('.roadmap-map .roadmap-marker').first.click()
     selected=weather_page.locator('.roadmap-selected-detail')
     selected.get_by_role('button',name='Segna raggiunta',exact=True).click()
     weather_page.locator('.roadmap-selected-detail').get_by_text('Raggiunta',exact=True).wait_for()
     def browser_trip():
      result=weather_page.evaluate("async url=>{const response=await fetch(url,{credentials:'same-origin'});return {status:response.status,data:await response.json()}}",trip_url)
      assert result['status']==200,result
      return result['data']
     persisted=browser_trip()
     assert persisted['manifest']['days'][0]['route_points'][0]['reached'] is True
     assert persisted['manifest']['bookings'][0]['price']=='EUR 120,50'
     assert persisted['manifest']['bookings'][0]['place']=='Synthetic address'
     parking=next(x for x in persisted['manifest']['bookings'] if x['id']=='synthetic-parking')
     assert parking['place']=="Via Triestina 216, Ca' Noghera, Venezia, Italy"
     assert parking['date']==trip_start.isoformat()
     weather_page.locator('.roadmap-selected-detail').get_by_role('button',name='Segna da raggiungere',exact=True).click()
     weather_page.locator('.roadmap-selected-detail').get_by_text('Da raggiungere',exact=True).wait_for()
     persisted=browser_trip()
     assert persisted['manifest']['days'][0]['route_points'][0]['reached'] is False
     weather_page.locator('.roadmap-tools > summary').click()
     route_tools=weather_page.locator('.roadmap-tools')
     assert route_tools.get_by_role('button',name='Calcola distanza e tempi',exact=True).is_disabled()
     assert 'aree geografiche distanti' in route_tools.inner_text()
     for width in (390,360):
      weather_page.set_viewport_size({'width':width,'height':844})
      assert weather_page.locator('.roadmap-next').is_visible()
      assert weather_page.locator('.roadmap-map svg').is_visible()
      assert weather_page.evaluate('document.documentElement.scrollWidth <= window.innerWidth+1')
     weather_page.unroute('**/api/personal/geocode',fake_geocode)
     weather_page.unroute('**/api/personal/trips/*/timeline/map/*/*/*',fake_map_tile)
     weather_page.set_viewport_size({'width':1365,'height':930})
     weather_page.get_by_role('button',name='Budget',exact=True).click()
     weather_page.get_by_role('heading',name='Importi delle prenotazioni da riconciliare',exact=True).wait_for()
     weather_page.get_by_role('button',name='Registra importo',exact=True).click()
     expense_dialog=weather_page.get_by_role('dialog',name='Ricevuta / spesa')
     assert expense_dialog.locator('input[name="amount"]').input_value()=='120.50'
     expense_dialog.get_by_role('button',name='Annulla',exact=True).click()
     expense_dialog.wait_for(state='detached')
     weather_page.get_by_role('button',name='Panoramica',exact=True).click()
     card=weather_page.locator('.weather-widget')
     card.locator('.weather-temperature',has_text='13°C').wait_for()
     assert card.locator('.weather-compact-day').count()==5
     assert not card.locator('.weather-search-panel').is_visible()
     assert not card.locator('.weather-full-content').is_visible()
     assert card.bounding_box()['height']<=210
     next_card=weather_page.locator('.classic-weather-next')
     assert next_card.is_visible()
     assert abs(card.bounding_box()['y']-next_card.bounding_box()['y'])<=2
     assert next_card.bounding_box()['x']>=card.bounding_box()['x']+card.bounding_box()['width']
     assert weather_page.locator('.travel-overview-actions .elegance-extra').is_hidden()
     weather_page.evaluate("document.body.classList.add('elegance-dynamic')")
     assert next_card.is_hidden()
     assert weather_page.locator('.travel-overview-actions .elegance-extra').is_visible()
     weather_page.evaluate("document.body.classList.add('light')")
     assert next_card.is_visible()
     weather_page.evaluate("document.body.classList.remove('light','elegance-dynamic')")
     card.get_by_text('Previsioni complete',exact=True).click()
     assert card.locator('.weather-full-content').is_visible()
     assert card.locator('.weather-full-content .weather-day').count()==9
     card.get_by_text('Previsioni complete',exact=True).click()
     assert not card.locator('.weather-full-content').is_visible()
     card.get_by_role('button',name='Impostazioni meteo').click()
     assert card.locator('input[name="weather-city"]').is_visible()
     card.get_by_role('button',name='Impostazioni meteo').click()
     assert not card.locator('input[name="weather-city"]').is_visible()
     weather_page.set_viewport_size({'width':390,'height':844})
     assert next_card.bounding_box()['y']>=card.bounding_box()['y']+card.bounding_box()['height']
     assert weather_page.evaluate('document.documentElement.scrollWidth <= window.innerWidth+1')
     weather_page.close()
     page=browser.new_page(viewport={'width':1365,'height':930})
     page.goto(base,wait_until='networkidle')
     page.locator('input[name="username"]').fill('alice')
     page.locator('input[name="password"]').fill('synthetic colleague password 123')
     page.get_by_role('button',name='Accedi').click()
     page.get_by_role('button',name='Progetti',exact=True).wait_for()
     assert page.locator('.dashboard-work').count()==0
     page.get_by_role('button',name='Progetti',exact=True).click()
     page.get_by_role('button',name='Avanzamenti e Gantt in evidenza').click()
     page.locator('.dashboard-work').wait_for()
     page.get_by_role('button',name='Torna ai progetti').click()
     assert page.locator('.project-list-row').count()==2,'Two projects must fit in the compact index'
     assert 'Indipendente dai CdS' in page.locator('.project-list-row',has_text='Synthetic team project').inner_text()
     assert page.locator('.kanban-board').count()==0,'Kanban must open only within a project'
     page.get_by_label('Cerca progetti').fill('Synthetic team project')
     assert page.locator('.project-list-row').count()==1
     page.get_by_label('Cerca progetti').fill('')
     page.get_by_label('Filtra per CdS').select_option(str(course_id))
     assert page.locator('.project-list-row').count()==1
     assert 'Synthetic course project' in page.locator('.project-list-row').inner_text()
     page.get_by_label('Filtra per CdS').select_option('')
     page.get_by_role('button',name='Completati',exact=True).click()
     assert page.locator('.project-list-row').count()==0
     page.get_by_role('button',name='Attivi',exact=True).click()
     page.locator('.project-list-row',has_text='Synthetic team project').click()
     assert page.locator('.kanban-board').count()==1
     page.get_by_role('button',name='Crea impegno',exact=True).click()
     chooser=page.get_by_role('dialog',name='Crea impegno · Area Professionale')
     assert chooser.get_by_text('Progetto: Synthetic team project').is_visible()
     chooser.get_by_role('button',name='Nuova scadenza / attività',exact=True).click()
     context_dialog=page.get_by_role('dialog',name='Nuova scadenza / attività')
     assert context_dialog.locator('select[name="scope"]').input_value()=='project'
     assert context_dialog.locator('select[name="project_id"]').input_value()==str(pid)
     page.keyboard.press('Escape')
     context_dialog.wait_for(state='detached')
     page.get_by_role('button',name='Torna ai progetti').click()
     assert page.locator('.project-list-row').count()==2
     assert page.locator('.kanban-board').count()==0
     page.locator('.project-list-row',has_text='Synthetic team project').click()
     card=page.locator('.kanban-task',has_text='Unassigned drag test')
     card.wait_for(timeout=10000)
     assert card.get_attribute('draggable')=='true','Team member must be able to drag unassigned card'
     readonly=page.locator('.kanban-task',has_text='Bob private assignment')
     assert readonly.get_attribute('draggable')=='false','Other colleague work must remain read-only'
     assert readonly.locator('.kanban-status-select').count()==0
     in_progress=page.locator('.kanban-col').nth(1)
     card.drag_to(in_progress,timeout=15000)
     page.wait_for_function("""() => {
       const columns=document.querySelectorAll('.kanban-col');
       return columns[1]?.textContent.includes('Unassigned drag test');
     }""",timeout=15000)
     assert check(client.get('/api/tasks/'+str(unassigned['id'])))['status']=='doing'
     moved=page.locator('.kanban-task',has_text='Unassigned drag test')
     moved.locator('.kanban-status-select').select_option('waiting')
     page.wait_for_function("""() => {
       const columns=document.querySelectorAll('.kanban-col');
       return columns[2]?.textContent.includes('Unassigned drag test');
     }""",timeout=15000)
     assert check(client.get('/api/tasks/'+str(unassigned['id'])))['status']=='waiting'
     assert check(client.get('/api/tasks/'+str(assigned['id'])))['status']=='todo'
     print('PASS: real Chromium drag-and-drop and status menu; team permissions enforced')
    finally:browser.close()
  finally:
   server.terminate()
   try:server.communicate(timeout=5)
   except subprocess.TimeoutExpired:
    server.kill();server.communicate()
   client.close()

if __name__=='__main__':main()
