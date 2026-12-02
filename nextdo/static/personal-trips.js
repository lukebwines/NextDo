/* Private, native NextDo view. No localStorage, no work task integration. */
const NextDoPersonal=(()=>{
 let generation=0,timer=null,keepAliveTimer=null,main=null,trip=null,selected='',tab='panoramica',busy=false,section='home',templates=[],focusBooking='',unlocked=false,lastActivity=0;
 const path='/personal';
 const kinds=[['task','Attività e promemoria','note'],['deadline','Scadenze','bell'],['appointment','Appuntamenti','calendar'],['note','Note personali','note']];
 let personalCalendarState=null,activeCreate=null,pendingCreate=null;
 const dayNoteDrafts=new Map();
 function canLeave(){if(busy){msg('Operazione in corso.',true);return false}if(!dayNoteDrafts.size)return true;if(!confirm('Ci sono note della giornata non salvate. Abbandonarle?'))return false;dayNoteDrafts.clear();return true}
 let pendingReminderLink=new URLSearchParams(location.search).get('nextdo')==='reminders';
 const clone=x=>JSON.parse(JSON.stringify(x));
 const uid=()=>crypto.getRandomValues(new Uint32Array(2)).join('-');
 const card=(title,...children)=>el('section',{class:'card travel-card'},[node('h2','',title),...children]);
 const toolbar=(...children)=>el('div',{class:'toolbar'},children);
 const safeLink=(url,label)=>{try{const p=new URL(url);if(p.protocol==='https:'&&!p.username&&!p.password)return el('a',{class:'btn small',href:p.href,target:'_blank',rel:'noopener noreferrer',text:label})}catch{}return null};
 const doc=(name,label='Apri PDF')=>name?el('a',{class:'btn small',href:'api/personal/trips/'+encodeURIComponent(trip.manifest.trip.id)+'/documents/'+encodeURIComponent(name),target:'_blank',rel:'noopener noreferrer',text:label}):null;
 const paragraph=(s)=>node('p','sub',s||'');
 const lines=a=>el('div',{},(a||[]).map(([k,v])=>el('p',{},[node('strong','',k+': '),String(v)])));
 const report=e=>{msg(e.message,true);if(e.message.includes('bloccata')){trip=null;render(main)}};
 const IDLE_MS=300000;
 function scheduleKeepAlive(){
  clearTimeout(keepAliveTimer);keepAliveTimer=null;
  if(!unlocked||S.view!=='personal')return;
  keepAliveTimer=setTimeout(async()=>{
   keepAliveTimer=null;
   if(!unlocked||S.view!=='personal')return;
   if(Date.now()-lastActivity>=IDLE_MS)return;
   try{await api(path+'/keepalive',{method:'POST'})}
   catch(e){if(e.status===423||String(e.message||'').toLowerCase().includes('bloccata')){unlocked=false;if(S.view==='personal'&&main?.isConnected)render(main);return}}
   scheduleKeepAlive();
  },60000);
 }
 function resetTimer(){
  if(!unlocked)return;
  lastActivity=Date.now();clearTimeout(timer);
  timer=setTimeout(async()=>{await lock();if(S.view==='personal'&&main?.isConnected)render(main)},IDLE_MS);
  scheduleKeepAlive();
 }
 function noteActivity(){if(S.view==='personal'&&unlocked)resetTimer()}
 for(const event of ['pointerdown','keydown','input','change','wheel'])document.addEventListener(event,noteActivity,{passive:true});
 document.addEventListener('visibilitychange',async()=>{
  if(document.hidden||S.view!=='personal'||!unlocked)return;
  if(Date.now()-lastActivity>=IDLE_MS){await lock();if(S.view==='personal'&&main?.isConnected)render(main);return}
  try{
   const status=await api(path+'/status');
   if(!status.unlocked){unlocked=false;clearTimeout(timer);clearTimeout(keepAliveTimer);if(S.view==='personal'&&main?.isConnected)render(main);return}
   noteActivity();
  }catch{}
 });
 function suspend(){
  personalCalendarState=null;activeCreate=null;pendingCreate=null;dayNoteDrafts.clear();
  geoKey='';generation++;trip=null;selected='';section='home';templates=[];focusBooking='';busy=false;
  document.querySelectorAll('[data-personal-modal]').forEach(x=>x.remove());
  if(main?.isConnected)main.querySelector('#personal-content')?.replaceChildren();
 }
 async function lock(){
  personalCalendarState=null;activeCreate=null;pendingCreate=null;dayNoteDrafts.clear();
  geoKey='';generation++;unlocked=false;clearTimeout(timer);clearTimeout(keepAliveTimer);timer=null;keepAliveTimer=null;
  trip=null;selected='';section='home';templates=[];focusBooking='';busy=false;
  document.querySelectorAll('[data-personal-modal]').forEach(x=>x.remove());
  if(main?.isConnected)main.querySelector('#personal-content')?.replaceChildren();
  try{await api(path+'/lock',{method:'POST'})}catch{}
 }
 async function render(m){
  activeCreate=null;main=m;const token=++generation;let root=main.querySelector('#personal-content');if(!root){root=el('div',{id:'personal-content'});main.append(root)}root.replaceChildren(paragraph('Caricamento…'));
  try{
   const status=await api(path+'/status');if(token!==generation||!root.isConnected)return;
   if(!status.unlocked){dayNoteDrafts.clear();unlocked=false;clearTimeout(timer);clearTimeout(keepAliveTimer);timer=null;keepAliveTimer=null;trip=null;section='home';root.classList.remove('travel-shell','personal-hub-shell');const pin=input('pin','4–12 cifre','','password');pin.setAttribute('inputmode','numeric');pin.maxLength=12;pin.minLength=4;pin.pattern='[0-9]{4,12}';pin.required=true;pin.autocomplete=status.configured?'current-password':'new-password';const confirmPin=input('confirm','Conferma PIN','','password');confirmPin.setAttribute('inputmode','numeric');confirmPin.maxLength=12;confirmPin.minLength=4;confirmPin.pattern='[0-9]{4,12}';confirmPin.required=!status.configured;confirmPin.autocomplete='new-password';
    const f=el('form',{},[paragraph(status.configured?'Inserisci il PIN personale per accedere.':'Crea un PIN personale da 4 a 12 cifre. Potrai modificarlo in Sicurezza e accesso.'),field('PIN (4–12 cifre)',pin),...(status.configured?[]:[field('Conferma PIN',confirmPin)]),el('button',{class:'btn primary',type:'submit',text:status.configured?'Sblocca':'Imposta PIN'})]);
    f.addEventListener('submit',async e=>{e.preventDefault();try{await api(path+'/unlock',{method:'POST',body:JSON.stringify({pin:pin.value,confirm:confirmPin.value})});if(token===generation)render(main)}catch(e){report(e)}});root.replaceChildren(card('Area personale protetta',f));return;
   }
   unlocked=true;if(pendingReminderLink){section='task';pendingReminderLink=false}resetTimer();await overview(root,token);
  }catch(e){if(token===generation)root.replaceChildren(paragraph(e.message))}
 }
  function editItem(kind,item={},options={}){
   const token=generation;
   if(!unlocked||busy||S.view!=='personal')return;
   const isNote=kind==='note';
   const createLabels={task:'Nuova attività o promemoria',deadline:'Nuova scadenza personale',appointment:'Nuovo appuntamento personale',note:'Nuova nota personale'};
   const {box,back}=modal(item.id?(isNote?'Modifica nota personale':'Modifica impegno'):createLabels[kind]);back.setAttribute('data-personal-modal','');
   const title=input('title','Titolo',item.title||''),desc=el('textarea',{class:'field',rows:'5',value:item.description||''});title.maxLength=250;
   const day=input('date','',String(item.due_at||'').slice(0,10),'date'),clock=input('time','',String(item.due_at||'').slice(11,16),'time');
   const initialDay=day.value,initialClock=clock.value;
   const type=select('kind',kinds.filter(([k])=>isNote?k==='note':k!=='note').map(([k,l])=>[k,l]),item.kind||kind);
   const status=select('status',[['review','Da verificare'],['todo',item.status==='review'?'Conferma · Da fare':'Da fare'],['done',item.status==='review'?'Conferma e completa':'Completato']],item.status||'todo');
   const priority=select('priority',[['low','Bassa'],['normal','Normale'],['high','Alta'],['urgent','Urgente']],item.priority||'normal');
   const repeat=select('recurrence',[['none','Mai'],['daily','Ogni giorno'],['weekly','Ogni settimana'],['monthly','Ogni mese'],['yearly','Ogni anno']],item.recurrence||'none');
   const commit=btn('Salva',async()=>{if(busy||token!==generation)return;if(!title.value.trim()){msg('Inserisci il titolo',true);title.focus();return}if(item.status==='review'&&status.value==='done'&&!confirm('Confermare e completare questo impegno?'))return;busy=true;try{
    const due=isNote?null:item.id&&day.value===initialDay&&clock.value===initialClock?(item.due_at??null):day.value?(day.value+(clock.value?'T'+clock.value+':00':'')):null;
    if(clock.value&&!day.value)throw Error('Inserisci anche la data');
    await api(path+'/items'+(item.id?'/'+item.id:''),{method:'POST',body:JSON.stringify({title:title.value,description:desc.value,kind:type.value,due_at:due,status:status.value,priority:priority.value,recurrence:type.value==='task'&&due?repeat.value:'none',expected_due:item.due_at??null})});
    back.remove();if(token===generation){if(!options.stay)section=type.value;if(section!=='trips')render(main);else msg('Impegno salvato')}
   }catch(e){if(token===generation)report(e)}finally{busy=false}},'primary');
   const advanced=el('details',{class:'personal-appearance-details',...(item.id?{open:''}:{})},[node('summary','','Impostazioni avanzate'),field('Tipo',type),field('Ripetizione (solo attività con data)',repeat),field('Stato',status),field('Priorità',priority),field('Descrizione / email originale',desc)]);
   box.append(field('Titolo',title),...(isNote?[field('Testo della nota',desc)]:[field('Data',day),field('Ora (facoltativa)',clock),advanced]),toolbar(commit,btn('Annulla',()=>{if(nextDoCanDismissModal(back))back.remove()},'small')));
   if(!isNote&&item.id&&item.status!=='done')box.append(btn('Riprogramma',()=>{if(nextDoCanDismissModal(back)){back.remove();rescheduleItem(item)}},'small'));
   if(item.id){
    const endpoint=path+'/items/'+item.id+'/attachments';
    const panel=el('section',{class:'card personal-attachments'},[node('h3','','Allegati')]);
    const contents=el('div',{'aria-live':'polite'},[paragraph('Caricamento…')]);
    panel.append(contents);
    box.append(panel);
    const active=()=>token===generation&&back.isConnected;
    const size=bytes=>new Intl.NumberFormat('it-IT',{maximumFractionDigits:1}).format(bytes/1024)+' KB';
    const link=(url,label,preview=false)=>el('a',{class:'btn small',href:'api'+url,text:label,
     ...(preview?{target:'_blank',rel:'noopener noreferrer'}:{download:''})});
    async function change(url,method,body){
     if(busy||!active())return;
     busy=true;
     try{await api(url,{method,body});await read()}catch(e){if(active())report(e)}
     finally{busy=false}
    }
    async function read(){
     try{
      const data=await api(endpoint);
      if(!active())return;
      const picker=el('input',{type:'file',accept:data.accept,class:'field'});
      const rows=data.items.map(a=>{
       const url=endpoint+'/'+a.id;
       return el('div',{class:'personal-attachment-row'},[
        node('strong','',a.name),paragraph(size(a.size)),
        toolbar(...(a.mime==='application/pdf'?[link(url,'Apri PDF',true)]:[]),link(url+'?download=true','Scarica'),
         btn('Elimina allegato',()=>{if(confirm('Eliminare '+a.name+'?'))change(url,'DELETE')},'small'))
       ]);
      });
      contents.replaceChildren(paragraph(size(data.used)+' di '+size(data.limit)+' utilizzati nell’Area Personale'),
       field('Scegli un file',picker),toolbar(btn('Carica allegato',()=>{
        const file=picker.files[0];if(!file)return;
        if(file.size>data.file_limit){report(Error('Allegato oltre 5 MB'));return}
        const form=new FormData();form.append('file',file);
        change(endpoint,'POST',form);
       },'primary'),...(rows.length?[link(endpoint+'/export','Esporta allegati ZIP')]:[])),...rows);
     }catch(e){if(active())contents.replaceChildren(paragraph(e.message),btn('Riprova',read,'small'))}
    }
    read();
   }
   if(item.id&&item.kind==='task'&&item.status!=='done'){
    const postpone=async minutes=>{if(busy||token!==generation)return;busy=true;try{await api(path+'/items/'+item.id+'/snooze',{method:'POST',body:JSON.stringify({minutes})});back.remove();if(token===generation&&section!=='trips')render(main)}catch(e){report(e)}finally{busy=false}};
    box.append(card('Rinvia promemoria',paragraph(item.snoozed_until?'Rinviato fino al '+fmt(item.snoozed_until):'Non cambia la data originaria.'),toolbar(...[[10,'10 min'],[30,'30 min'],[60,'1 ora'],[1440,'24 ore'],[0,'Annulla rinvio']].map(([n,l])=>btn(l,()=>postpone(n),'small')))));
   }
   if(item.status==='review')box.append(toolbar(btn('Conferma',()=>{status.value='todo';commit.click()},'small'),btn('Conferma e completa',()=>{status.value='done';commit.click()},'primary')));
   if(item.id)box.append(btn('Sposta in Professionale',async()=>{if(busy||!confirm('Spostare nell’area Professionale? Titolo e descrizione saranno gestiti come dati professionali.'))return;busy=true;try{await api(path+'/transfers',{method:'POST',body:JSON.stringify({action:'to_work',id:item.id,confirm:true})});back.remove();if(token===generation&&section!=='trips')render(main)}catch(e){report(e)}finally{busy=false}},'small'));
   if(item.id)box.append(btn('Elimina',async()=>{if(busy||!confirm('Eliminare questo impegno personale?'))return;busy=true;try{await api(path+'/items/'+item.id,{method:'DELETE'});back.remove();if(token===generation&&section!=='trips')render(main)}catch(e){report(e)}finally{busy=false}},'small'));
  }
  function rescheduleItem(item,day=''){
   const token=generation;
   if(busy||token!==generation||!unlocked||item.status==='done'||item.kind==='note')return;
   quickReschedule(item,day,true,async due=>{
    if(busy||token!==generation||!unlocked)throw Error('Area personale non disponibile');
    busy=true;try{await api(path+'/items/'+item.id+'/reschedule',{method:'POST',body:JSON.stringify({due_at:due,expected_due:item.due_at??null})})}finally{busy=false}
   },async()=>{if(token===generation&&section!=='trips')await render(main)},report);
  }
 async function overview(root,token){
  const list=await api(path+'/trips');if(token!==generation||!root.isConnected)return;
  if(section==='trips'){const catalog=await api(path+'/booking-templates');if(token!==generation||!root.isConnected)return;templates=catalog;travelOverview(root,token,list);return}
  root.classList.remove('travel-shell');root.classList.add('personal-hub-shell');
  let appearance;
  try{appearance=await api(path+'/appearance')}catch(e){if(token!==generation||!root.isConnected)return;appearance={theme:'dark',palette:'ocean',background:'gradient',photo:null};msg('Preferenze personali non disponibili',true)}
  if(token!==generation||!root.isConnected)return;
  const openTrips=()=>{section='trips';render(main)};
  let items=null;try{items=(await api(path+'/items')).items}catch(e){if(token===generation)msg('Agenda personale non disponibile',true)}
  if(token!==generation||!root.isConnected)return;

  const hubCard=(title,subtitle,icon,action)=>{const head=el('div',{class:'personal-hub-card-head'},[
   el('span',{class:'personal-hub-icon'},[ico(icon)]),
   el('div',{class:'personal-hub-copy'},[node('h2','',title),node('p','sub',subtitle)]),
   ...(action?[ico('chevron')]:[])
  ]);const item=el('section',{class:'personal-hub-card'+(action?' is-available':'')},[head]);
   item.append(action?btn('Apri '+title,action,'primary'):node('span','personal-hub-status','Non disponibile'));
   return item;
  };
  const grid=el('div',{class:'personal-hub-grid'},[
   ...kinds.map(([key,label,icon])=>{const subset=items?.filter(x=>x.kind===key&&x.status!=='done');return hubCard(label,subset?(key==='note'?subset.length+' note':subset.length+' aperte · '+subset.filter(x=>x.status==='review').length+' da verificare'):'Agenda non disponibile',icon,()=>{section=key;render(main)})}),
   hubCard('Viaggi','Itinerari, prenotazioni, PDF, guide e Diario di bordo','plane',openTrips)
  ]);
  const lockAction=el('div',{class:'personal-hub-toolbar'},[btn('Blocca',async()=>{await lock();render(main)},'small')]);
  const hero=el('section',{class:'personal-hero'},[node('h2','','Area personale')]);
  const panel=el('section',{class:'personal-appearance-settings'});
  const theme=select('personal-theme',[['dark','Scuro'],['light','Chiaro']],appearance.theme);
  const palette=select('personal-palette',[['ocean','Oceano'],['forest','Bosco'],['sunset','Tramonto'],['lavender','Lavanda']],appearance.palette);
  const background=select('personal-background',[['gradient','Sfumatura'],['plain','Tinta unita'],...(appearance.photo?[['photo','Fotografia']]:[])],appearance.background);
  const file=el('input',{type:'file',accept:'image/jpeg,image/png,image/webp',class:'field'});
  const shell=el('div',{class:'personal-custom-shell','data-theme':appearance.theme,'data-palette':appearance.palette,'data-background':appearance.background});
  function paint(){
   shell.dataset.theme=theme.value;shell.dataset.palette=palette.value;shell.dataset.background=background.value;
   hero.style.backgroundImage=background.value==='photo'&&appearance.photo&&/^[A-Za-z0-9+/=]+$/.test(appearance.photo)?'linear-gradient(90deg,#071526d9,#07152666),url("data:image/jpeg;base64,'+appearance.photo+'")':'';
  }
  for(const control of [theme,palette,background])control.addEventListener('change',paint);
  let saving=false;
  async function changeAppearance(endpoint,body){
   if(saving||token!==generation)return;
   saving=true;
   try{await api(path+endpoint,{method:'POST',body});if(token===generation&&root.isConnected){msg('Aspetto personale salvato');await render(main)}}catch(e){if(token===generation)report(e)}finally{saving=false}
  }
  const save=btn('Salva aspetto',()=>changeAppearance('/appearance',JSON.stringify({theme:theme.value,palette:palette.value,background:background.value})),'primary');
  const upload=btn('Carica fotografia',()=>{const f=file.files[0];if(!f)return msg('Seleziona una fotografia',true);if(f.size>5*1024*1024)return msg('Foto oltre 5 MB',true);const body=new FormData();body.append('file',f);changeAppearance('/appearance/photo',body)},'small');
  const reset=btn('Ripristina aspetto',()=>changeAppearance('/appearance',JSON.stringify({theme:'dark',palette:'ocean',background:'gradient',clear_photo:true})),'small');
  panel.append(node('h2','','Personalizza'),el('div',{class:'personal-appearance-options'},[field('Tema',theme),field('Colore',palette),field('Sfondo',background)]),toolbar(save,reset),field('Fotografia privata (max 5 MB)',file),toolbar(upload,...(appearance.photo?[btn('Rimuovi foto',()=>changeAppearance('/appearance',JSON.stringify({clear_photo:true})),'small')]:[])));
  const settings=el('details',{class:'personal-appearance-details'},[node('summary','','Personalizza il tuo spazio'),panel]);
  const securityPanel=el('section',{class:'personal-appearance-settings'});
  const currentPin=input('current-pin','PIN attuale','','password'),newPin=input('new-pin','Nuovo PIN (4–12 cifre)','','password'),confirmNewPin=input('confirm-new-pin','Conferma nuovo PIN','','password');
  for(const control of [currentPin,newPin,confirmNewPin]){
   control.setAttribute('inputmode','numeric');control.maxLength=12;control.minLength=4;control.pattern='[0-9]{4,12}';control.required=true;control.autocomplete='off';
  }
  const pinForm=el('form',{},[
   paragraph('Scegli un codice numerico personale da 4 a 12 cifre. Il nuovo PIN sarà richiesto anche quando dovrai autorizzare nuovamente l’app Android.'),
   field('PIN attuale',currentPin),field('Nuovo PIN',newPin),field('Conferma nuovo PIN',confirmNewPin),
   el('button',{class:'btn primary',type:'submit',text:'Aggiorna PIN'})
  ]);
  pinForm.addEventListener('submit',async e=>{
   e.preventDefault();
   if(!/^[0-9]{4,12}$/.test(currentPin.value))return msg('Il PIN attuale deve contenere da 4 a 12 cifre',true);
   if(!/^[0-9]{4,12}$/.test(newPin.value))return msg('Il nuovo PIN deve contenere da 4 a 12 cifre',true);
   if(newPin.value!==confirmNewPin.value)return msg('La conferma del nuovo PIN non corrisponde',true);
   if(newPin.value===currentPin.value)return msg('Il nuovo PIN deve essere diverso da quello attuale',true);
   try{
    await api(path+'/change-pin',{method:'POST',body:JSON.stringify({current_pin:currentPin.value,new_pin:newPin.value,confirm:confirmNewPin.value})});
    currentPin.value='';newPin.value='';confirmNewPin.value='';
    msg('PIN aggiornato correttamente');
   }catch(e){report(e)}
  });
  securityPanel.append(node('h2','','Sicurezza e accesso'),pinForm,btn('Campanella Home Assistant',async()=>{
   const {box,back}=modal('Campanella Home Assistant');back.setAttribute('data-personal-modal','');
   const state=el('div'),credential=el('textarea',{class:'field',rows:'3',readonly:true});credential.hidden=true;
   box.append(paragraph('Condivide solo la presenza di un avviso, senza dati personali. La credenziale è revocabile.'),state,credential);
   try{const x=await api(path+'/ha-indicator/settings');if(!back.isConnected)return;state.textContent=x.enabled?'Indicatore attivo':'Indicatore disattivato'}catch(e){report(e)}
   async function configure(action){if(busy||token!==generation||!confirm(action==='generate'?'Generare una nuova credenziale? La precedente verrà revocata.':'Disattivare la campanella?'))return;busy=true;try{const x=await api(path+'/ha-indicator/settings',{method:'POST',body:JSON.stringify({action})});if(!back.isConnected)return;state.textContent=x.enabled?'Indicatore attivo':'Indicatore disattivato';credential.value=x.credential?'Bearer '+x.credential:'';credential.hidden=!x.credential;if(x.credential)credential.select()}catch(e){report(e)}finally{busy=false}}
   box.append(toolbar(btn('Genera credenziale',()=>configure('generate'),'primary'),btn('Disattiva',()=>configure('revoke'),'small')),paragraph('Conserva la credenziale in secrets.yaml di Home Assistant; non inserirla nella card.'));
  },'small'));
  securityPanel.append(btn('Accessi NextDo Connect',async()=>{
   const {box,back}=modal('Accessi NextDo Connect');back.setAttribute('data-personal-modal','');
   const grants=[['access','personal','Lettura · Area Personale'],['access','professional','Lettura · Area Professionale']];
   try{
    if((await api(path+'/connect/write/available')).enabled)grants.push(
     ['write','personal','Proposte · Area Personale'],['write','professional','Proposte · Area Professionale']);
   }catch{}
   if(!back.isConnected)return;
   box.append(paragraph('Le credenziali sono separate per area e funzione e scadono dopo 30 giorni. Le credenziali per le proposte richiedono anche una conferma nel Web NextDo. Copiale solo nella configurazione protetta del Site privato.'));
   for(const [operation,area,label] of grants){
    const state=paragraph('Caricamento…');
    const credential=el('input',{class:'field',readonly:true,autocomplete:'off',hidden:true,'aria-label':'Credenziale '+label});
    const url=path+'/connect/'+operation+'/'+area;
    async function configure(action){
     if(busy||token!==generation)return;
     const question=action==='grant'?'Generare una credenziale per '+label+'?':'Revocare la credenziale per '+label+'?';
     if(!confirm(question))return;
     busy=true;
     try{
      const x=await api(url+'?action='+action,{method:'POST'});
      if(!back.isConnected)return;
      state.textContent=x.enabled?'Accesso attivo':'Accesso disattivato';
      credential.value=x.token||'';credential.hidden=!x.token;
      if(x.token)credential.select();
     }catch(e){if(back.isConnected)report(e)}finally{busy=false}
    }
    box.append(card(label,state,credential,toolbar(btn('Genera credenziale',()=>configure('grant'),'small'),btn('Revoca',()=>configure('revoke'),'small'))));
    try{const x=await api(url);if(back.isConnected)state.textContent=x.enabled?'Accesso attivo':'Accesso disattivato'}catch(e){if(back.isConnected)report(e)}
   }
  },'small'));
  const securitySettings=el('details',{class:'personal-appearance-details'},[node('summary','','Sicurezza e accesso'),securityPanel]);
  const agenda=el('section',{class:'personal-agenda'});
  async function transfers(){
   const {box,back}=modal('Sposta impegni · riclassifica email');back.setAttribute('data-personal-modal','');
   const out=el('div');box.append(paragraph('Solo elementi individuali compatibili. Le email vengono spostate insieme a tutte le attività collegate. Invii e copie già esportate non si possono ritirare.'),out);
   try{
    const data=await api(path+'/transfers');if(token!==generation||!back.isConnected)return;
    async function move(body){
     if(busy||!confirm('Confermi lo spostamento? L’elemento non sarà più presente nell’area di origine.'))return;
     busy=true;try{await api(path+'/transfers',{method:'POST',body:JSON.stringify({...body,confirm:true})});back.remove();if(token===generation)render(main)}catch(e){report(e)}finally{busy=false}
    }
    out.append(node('h3','','Email personali già acquisite'),...data.mail.map(x=>card(x.titles.join(' · ')||'Email senza impegni',paragraph(x.received_at),x.reason?paragraph(x.reason):btn('Sposta in Personale',()=>move({action:'mail',digest:x.digest}),'primary'))),node('h3','','Altri impegni professionali individuali'),...data.tasks.map(x=>card(x.title,x.reason?paragraph(x.reason):btn('Sposta in Personale',()=>move({action:'to_private',id:x.id}),'small'))));
    if(!data.mail.length&&!data.tasks.length)out.append(paragraph('Nessun elemento individuato.'));
   }catch(e){report(e)}
  }
  function protectedBackup(){
   const {box,back}=modal('Backup protetto');back.setAttribute('data-personal-modal','');
   const file=el('input',{type:'file',accept:'.zip',class:'field'}),confirmation=input('confirm','RIPRISTINA','');
   box.append(paragraph('Solo amministratore proprietario dei dati personali. Il backup contiene l’agenda privata e il gestionale professionale, non il database Viaggi o le chiavi locali. Conservare il file in modo sicuro. Per un backup completo usare Home Assistant.'),el('a',{class:'btn primary',href:'api/backup',download:'nextdo-backup.zip',text:'Esporta backup gestionale'}),field('Archivio ZIP da ripristinare',file),field('Scrivi RIPRISTINA',confirmation),btn('Ripristina backup',async()=>{
    if(busy||!file.files[0]||confirmation.value!=='RIPRISTINA'||!confirm('Ripristinare il database e gli allegati del gestionale? Le modifiche successive al backup saranno sostituite.'))return;
    busy=true;try{const data=new FormData();data.append('file',file.files[0]);data.append('confirm',confirmation.value);await api('/backup/import',{method:'POST',body:data});location.reload()}catch(e){report(e)}finally{busy=false}
   },'small'));
  }
  function personalCalendar(){
   if(!personalCalendarState){personalCalendarState=calendarState();personalCalendarState.status='open'}
   const panel=el('section',{class:'interactive-calendar personal-interactive-calendar'});
   interactiveCalendar(panel,personalCalendarState,{
    items:(items||[]).filter(x=>x.kind!=='note'),personal:true,kinds:[['deadline','Nuova scadenza personale'],['appointment','Nuovo appuntamento personale'],['task','Nuova attività o promemoria']],
    day:x=>String(x.due_at||'').slice(0,10),create:(kind,day)=>editItem(kind,{due_at:day},{stay:true}),edit:x=>editItem(x.kind,x,{stay:true}),
    canMove:x=>x.status!=='done',move:rescheduleItem
   });
   return panel;
  }
  const selectedKind=kinds.find(x=>x[0]===section);
  if(selectedKind){
   agenda.append(toolbar(btn('← Area personale',()=>{section='home';render(main)},'small'),btn('+ Nuovo',()=>editItem(section),'primary'),btn('Aggiorna',()=>render(main),'small')));
   agenda.append(node('h2','',selectedKind[1]));
   if(items===null)agenda.append(paragraph('Agenda non disponibile. Riprova.'));
   else{
    const rows=items.filter(x=>x.kind===section);
    const search=input('personal-search',section==='note'?'Cerca note':'Cerca impegni','','search');
    search.setAttribute('aria-label','Cerca impegni');
    const status=select('personal-status',[['open','Aperti'],['review','Da verificare'],['done','Completati'],['all','Tutti']],'open');
    status.setAttribute('aria-label','Filtra gli impegni per stato');
    const results=el('div',{class:'personal-agenda-results'});
    const normalize=value=>String(value||'').normalize('NFD').replace(/\p{M}/gu,'').toLocaleLowerCase('it');
    let resultPage=1;const pageSize=50;
    function showItems(){
     const q=normalize(search.value.trim());
     const matches=rows.filter(x=>
      (status.value==='all'||(status.value==='open'?x.status!=='done':x.status===status.value))&&
      normalize(x.title+' '+(x.description||'')).includes(q)
     );
     results.replaceChildren();
     if(!matches.length)results.append(paragraph('Nessun impegno corrispondente.'));
     const pageCount=Math.max(1,Math.ceil(matches.length/pageSize));resultPage=Math.min(Math.max(1,resultPage),pageCount);
     for(const x of matches.slice((resultPage-1)*pageSize,resultPage*pageSize)){
      const statusLabel={review:'Da verificare',todo:'Da fare',done:'Completato'}[x.status];
      results.append(el('div',{class:'personal-agenda-row'},[el('button',{class:'personal-item-row',type:'button',onclick:()=>editItem(x.kind,x)},[
       el('div',{},[node('strong','',x.title),node('p','sub',x.kind==='note'?(x.description||'Nota libera').slice(0,160):[x.due_at?fmt(x.due_at):'Senza data',statusLabel,x.recurrence&&x.recurrence!=='none'?'Ricorrente':'',x.snoozed_until?'Rinviato: '+fmt(x.snoozed_until):'',x.priority==='urgent'?'Urgente':''].filter(Boolean).join(' · '))]),ico('chevron')]),...(x.kind!=='note'&&x.status!=='done'?[btn('Riprogramma',()=>rescheduleItem(x),'small')]:[])]));
     }
     if(pageCount>1){const prev=btn('← Precedente',()=>{resultPage--;showItems()},'small'),next=btn('Successiva →',()=>{resultPage++;showItems()},'small');prev.disabled=resultPage===1;next.disabled=resultPage===pageCount;results.append(toolbar(prev,paragraph('Pagina '+resultPage+' di '+pageCount+' · '+matches.length+' elementi'),next))}
    }
    search.addEventListener('input',()=>{resultPage=1;showItems()});
    status.addEventListener('change',()=>{resultPage=1;showItems()});
    agenda.append(section==='note'?toolbar(search):toolbar(search,status),results);
    showItems();
   }
   shell.append(hero,agenda);
  }else{
   const today=localDay(new Date());
   const activeTrips=list.filter(t=>t.start&&t.end&&t.start<=today&&t.end>=today);
    const upcomingTrip=list.filter(t=>t.start&&t.start>today).sort((a,b)=>a.start.localeCompare(b.start))[0];
   const actions=toolbar(
    btn('Nuova scadenza personale',()=>editItem('deadline'),'primary'),
    btn('Nuovo appuntamento personale',()=>editItem('appointment')),
    btn('Nuova attività o promemoria',()=>editItem('task')),
    btn('Nuova nota personale',()=>editItem('note')),
    ...(activeTrips.length===1?[btn('Apri viaggio in corso',()=>load(activeTrips[0].id))]:!activeTrips.length&&upcomingTrip?[btn('Apri prossimo viaggio',()=>load(upcomingTrip.id))]:[])
   );
   shell.append(actions,hero,grid);
   if(items){
    shell.append(personalCalendar());
    const alerts=items.filter(x=>x.kind!=='note'&&x.status!=='done'&&(x.status==='review'||x.priority==='urgent'||(x.due_at&&x.due_at.slice(0,10)<=today)));
    if(alerts.length)shell.append(el('section',{class:'personal-agenda'},[node('h2','','Promemoria'),paragraph(alerts.length+' impegni da verificare, urgenti o in scadenza'),...alerts.slice(0,5).map(x=>el('button',{class:'personal-item-row',type:'button',onclick:()=>editItem(x.kind,x)},[node('strong','',x.title),ico('chevron')]))]));
    const upcoming=items.filter(x=>x.kind!=='note'&&x.status!=='done'&&(x.status==='review'||x.due_at)).slice(0,5);
    if(upcoming.length){agenda.append(node('h2','','I tuoi impegni'),...upcoming.map(x=>el('button',{class:'personal-item-row',type:'button',onclick:()=>editItem(x.kind,x)},[el('div',{},[node('strong','',x.title),node('p','sub',(x.due_at?fmt(x.due_at):'Senza data')+(x.status==='review'?' · Da verificare':''))]),ico('chevron')])));shell.append(agenda)}
   }
   shell.append(settings,securitySettings,toolbar(btn('Sposta / riclassifica impegni',transfers,'small'),btn('Backup protetto',protectedBackup,'small')));
  }
  paint();root.replaceChildren(lockAction,shell);
  activeCreate=(kind,day)=>editItem(kind,day?{due_at:day}:{},{stay:true});
  if(pendingCreate){const request=pendingCreate;pendingCreate=null;activeCreate(request.kind,request.day)}
 }
 function travelOverview(root,token,list){
  root.classList.remove('personal-hub-shell');root.classList.add('travel-shell');
  const today=localDay(new Date());
  const dateLabel=d=>new Date(d+'T12:00:00').toLocaleDateString('it-IT',{day:'numeric',month:'short',year:'numeric'});
  const tripStatus=t=>{
   if(t.start>today){const days=Math.round((Date.parse(t.start+'T12:00:00Z')-Date.parse(today+'T12:00:00Z'))/86400000);return {label:days===1?'Partenza domani':'Tra '+days+' giorni',kind:'upcoming'}}
   if(t.end>=today)return {label:'In viaggio',kind:'active'};
   return {label:'Concluso',kind:'past'};
  };
  const back=()=>{if(canLeave()){trip=null;render(main)}};
  const home=()=>{if(canLeave()){section='home';trip=null;render(main)}};
  const lockNow=async()=>{if(canLeave()){await lock();render(main)}};
  const top=el('div',{class:'travel-library-top'},[
   el('div',{class:'travel-breadcrumb'},[btn('← Area personale',home,'small'),...(trip?[btn('Tutti i viaggi',back,'small')]:[])]),
   el('div',{class:'travel-library-tools'},[btn('Tipologie',templateManager,'small'),btn('Servizi Viaggi',servicesEditor,'small'),btn('App Android',mobileEditor,'small'),btn('Blocca',lockNow,'small')])
  ]);
  const file=el('input',{type:'file',accept:'.zip',class:'field'});
  const importBtn=btn('Importa ZIP',async()=>{if(!file.files[0])return msg('Seleziona un archivio ZIP',true);importBtn.disabled=true;const data=new FormData();data.append('file',file.files[0]);try{const r=await api(path+'/trips/import',{method:'POST',body:data});if(token!==generation)return;await load(r.id);msg('Importato: '+r.bookings+' prenotazioni, '+r.days+' giornate, '+r.pdfs+' PDF')}catch(e){report(e)}finally{importBtn.disabled=false}},'primary');
  const imports=el('details',{class:'travel-library-import'},[node('summary','','Importa / trasferisci viaggio'),paragraph('Importa un archivio ZIP di NextDo. Gli ZIP con diario ripristinano anche la cronologia privata inclusa.'),toolbar(file,importBtn)]);
  root.replaceChildren(top);
  if(trip){
   const pick=select('trip',[['','Tutti i viaggi'],...list.map(t=>[t.id,t.title+' · '+dateLabel(t.start)])],trip.manifest.trip.id);
   pick.setAttribute('aria-label','Cambia viaggio');pick.addEventListener('change',()=>pick.value?load(pick.value):back());
   root.append(el('div',{class:'travel-detail-actions'},[pick,btn('+ Nuovo viaggio',newTrip,'primary')]),imports);
   show(root);return;
  }
  const current=list.filter(t=>t.start<=today&&t.end>=today).sort((a,b)=>a.start.localeCompare(b.start));
  const upcoming=list.filter(t=>t.start>today).sort((a,b)=>a.start.localeCompare(b.start));
  const past=list.filter(t=>t.end<today).sort((a,b)=>b.end.localeCompare(a.end));
  const next=current[0]||upcoming[0];
  const hero=el('section',{class:'travel-library-hero'},[
   el('div',{class:'travel-library-hero-copy'},[
    node('div','travel-kicker','IL TUO SPAZIO PERSONALE'),node('h2','','Il mondo, a portata di viaggio.'),
    node('p','','Organizza itinerari, prenotazioni, documenti e ricordi in un unico posto.'),
    el('div',{class:'travel-library-hero-actions'},[btn('+ Nuovo viaggio',newTrip,'primary'),btn('Importa un viaggio',()=>{imports.open=true;imports.scrollIntoView({block:'nearest'})},'small')])
   ]),
   el('div',{class:'travel-library-hero-side'},[el('span',{class:'travel-library-plane','aria-hidden':'true'},[ico('plane')]),...(next?[node('span','travel-library-next-label',current.length?'VIAGGIO IN CORSO':'PROSSIMA PARTENZA'),node('strong','',next.title),node('span','',tripStatus(next).label),btn('Apri viaggio',()=>load(next.id),'primary')]:[node('span','travel-library-next-label','IL PROSSIMO CAPITOLO'),node('strong','','Pronto a partire?')])])
  ]);
  root.append(hero,el('div',{class:'travel-library-stats'},[
   ...[[list.length,'Viaggi totali','plane'],[upcoming.length,'In programma','calendar'],[current.length,'In corso','clock'],[past.length,'Conclusi','check']].map(([n,label,icon])=>el('div',{class:'travel-library-stat'},[ico(icon),el('div',{},[node('strong','',String(n)),node('span','',label)])]))
  ]),imports);
  function tripCard(t){
   const state=tripStatus(t);
   const img=el('img',{class:'travel-library-photo',src:'api/personal/trips/'+encodeURIComponent(t.id)+'/cover-image',alt:'',loading:'lazy'});
   img.addEventListener('error',()=>img.remove(),{once:true});
   const art=el('div',{class:'travel-library-art'},[ico('plane'),img,node('span','travel-library-state '+state.kind,state.label)]);
   const duration=Math.round((Date.parse(t.end+'T12:00:00Z')-Date.parse(t.start+'T12:00:00Z'))/86400000)+1;
   return el('button',{type:'button',class:'travel-library-card',onclick:()=>load(t.id),'aria-label':'Apri viaggio '+t.title},[
    art,el('div',{class:'travel-library-card-body'},[node('strong','travel-library-title',t.title),el('div',{class:'travel-library-date'},[ico('calendar'),node('span','',dateLabel(t.start)+' — '+dateLabel(t.end))]),el('div',{class:'travel-library-card-foot'},[node('span','',duration===1?'1 giorno':duration+' giorni'),node('span','travel-library-open','Apri viaggio →')])])
   ]);
  }
  for(const [label,items] of [['In viaggio',current],['Prossimi viaggi',upcoming],['Viaggi conclusi',past]]){
   if(!items.length)continue;
   root.append(el('section',{class:'travel-library-section'},[el('div',{class:'travel-library-section-head'},[node('h2','',label),node('span','',String(items.length))]),el('div',{class:'travel-library-grid'},items.map(tripCard))]));
  }
  if(!list.length)root.append(el('section',{class:'travel-library-empty'},[el('span',{class:'travel-library-empty-icon'},[ico('plane')]),node('h2','','La tua prossima avventura inizia qui'),paragraph('Non hai ancora viaggi salvati. Creane uno oppure importa un archivio NextDo.'),btn('Crea il primo viaggio',newTrip,'primary')]));
 }
 async function load(id){if(trip&&trip.manifest.trip.id!==id&&!canLeave())return;section='trips';const token=generation;try{const result=await api(path+'/trips/'+encodeURIComponent(id));if(token!==generation||S.view!=='personal')return;trip=result;selected=trip.manifest.days[0]?.date||'';tab='panoramica';render(main)}catch(e){report(e)}}
 function freezeTripEditor(form,back){
  const controls=[...form.querySelectorAll('input,textarea,select,button')].map(c=>[c,c.disabled]);
  controls.forEach(([c])=>{c.disabled=true});
  back.setAttribute('data-nextdo-saving','');
  return ()=>{controls.forEach(([c,wasDisabled])=>{c.disabled=wasDisabled});back.removeAttribute('data-nextdo-saving')};
 }
 function editor(title,fields,submit){
  const {box,back}=modal(title);back.setAttribute('data-personal-modal','');const f=el('form',{class:'formgrid'});const controls={};
  for(const [key,label,value,kind] of fields){const c=Array.isArray(kind)?select(key,kind):kind==='textarea'?el('textarea',{class:'field',rows:'4',value:value??''}):input(key,'',value??'',kind||'text');if(Array.isArray(kind))c.value=value??'';controls[key]=c;f.append(field(label,c))}
  f.append(el('div',{class:'actions full'},[btn('Annulla',()=>{if(nextDoCanDismissModal(back))back.remove()}),el('button',{class:'btn primary',type:'submit',text:'Salva'})]));
  f.addEventListener('submit',async e=>{
   e.preventDefault();if(busy||!back.isConnected)return;
   const values=Object.fromEntries(Object.entries(controls).map(([k,c])=>[k,c.value]));
   const restore=freezeTripEditor(f,back);
   busy=true;
   try{await submit(values);back.remove()}catch(e){report(e)}finally{busy=false;restore()}
  });box.append(f)
 }
 function newTrip(){editor('Nuovo viaggio',[['title','Titolo',''],['subtitle','Destinazioni',''],['start','Partenza','','date'],['end','Rientro','','date']],async b=>{const r=await api(path+'/trips',{method:'POST',body:JSON.stringify(b)});await load(r.id)})}
 async function save(change,onSaved=()=>{}){if(!trip)throw Error('Viaggio non selezionato');const token=generation,copy=clone(trip);change(copy);const r=await api(path+'/trips/'+encodeURIComponent(copy.manifest.trip.id),{method:'PUT',body:JSON.stringify(copy)});if(token!==generation||!trip)return;copy.revision=r.revision;trip=copy;onSaved();resetTimer();render(main)}
 const fieldlist=(obj,spec)=>spec.map(([k,l,t])=>[k,l,obj[k]||'',t]);
 const pairsText=a=>(a||[]).map(x=>x.join(' | ')).join('\n');
 const readPairs=s=>s.split('\n').filter(x=>x.trim()).map(x=>{const n=x.indexOf('|');return n<0?[x.trim(),'']:[x.slice(0,n).trim(),x.slice(n+1).trim()]});
 const builtInIds=new Set(["flight","hotel","car","train","attraction","restaurant","insurance","parking","esim","other"]);
 const iconChoices=[['plane','Aereo'],['hotel','Hotel'],['car','Auto'],['train','Treno'],['ticket','Biglietto'],['restaurant','Ristorante'],['shield','Protezione'],['parking','Parcheggio'],['phone','Telefono'],['folder','Cartella'],['calendar','Calendario'],['note','Nota'],['bell','Promemoria']];
 const customIcons={hotel:['M3 18v-9M21 18v-6a3 3 0 0 0-3-3H8v9M3 15h18M5 9h3v6'],car:['M5 17H3V12l3-5h12l3 5v5h-2M5 12h14M5 17h14M5 17v2M19 17v2'],train:['M7 4h10a2 2 0 0 1 2 2v11H5V6a2 2 0 0 1 2-2ZM5 11h14M9 20l-2 2M15 20l2 2'],ticket:['M3 7h18v4a2 2 0 0 0 0 4v2H3v-2a2 2 0 0 0 0-4ZM15 7v2M15 11v2M15 15v2'],restaurant:['M5 3v7a3 3 0 0 0 6 0V3M8 3v18M19 3c-4 3-4 10 0 10v8M19 3v10'],shield:['M12 3l8 3v6c0 5-8 9-8 9s-8-4-8-9V6ZM8 12l3 3 5-6'],parking:['M4 3h16v18H4ZM9 17V7h4a3 3 0 0 1 0 6H9'],phone:['M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2ZM10 18h4']};
 function bookingIcon(name){
  if(!iconChoices.some(([k])=>k===name))return ico('folder');
  if(!Object.prototype.hasOwnProperty.call(customIcons,name))return ico(name);
  const s=document.createElementNS('http://www.w3.org/2000/svg','svg');
  for(const [k,v] of Object.entries({viewBox:'0 0 24 24',fill:'none',stroke:'currentColor','stroke-width':'1.8','stroke-linecap':'round','stroke-linejoin':'round',class:'ico','aria-hidden':'true'}))s.setAttribute(k,v);
  for(const d of customIcons[name]){const p=document.createElementNS(s.namespaceURI,'path');p.setAttribute('d',d);s.append(p)}return s;
 }
 function bookingKind(b){
  if(typeof b.kind==='string'&&b.kind)return b.kind;
  const v=String(b.type||'').toLowerCase();
  const match=templates.find(t=>t.id!=='other'&&t.label.toLowerCase()===v.trim());if(match)return match.id;
  if(/assicurazion|polizza|insurance/.test(v))return 'insurance';
  if(/parcheggio|parking/.test(v))return 'parking';
  if(/esim|e-sim|connettivit/.test(v))return 'esim';
  if(/vol[io]|flight|aere/.test(v))return 'flight';
  if(/hotel|alloggio|accommodation|albergo/.test(v))return 'hotel';
  if(/auto|car rental|noleggio/.test(v))return 'car';
  if(/tren[oi]|train/.test(v))return 'train';
  if(/attrazion|bigliett|attraction/.test(v))return 'attraction';
  if(/ristorant|restaurant/.test(v))return 'restaurant';
  return 'other';
 }
 function bookingTemplate(b){
  const id=bookingKind(b),found=templates.find(t=>t.id===id);
  if(found)return found;
  return {id,label:typeof b.template_label==='string'?b.template_label:String(b.type||id),icon:typeof b.template_icon==='string'?b.template_icon:'folder',fields:[],roles:['Tappa']};
 }
 function templateManager(){
  const {box,back}=modal('Tipologie di prenotazione');back.setAttribute('data-personal-modal','');
  const token=generation,list=el('div',{class:'travel-template-list'});
  function redraw(){
   list.replaceChildren(...templates.map(t=>el('div',{class:'travel-template-row'},[
    el('span',{class:'travel-booking-icon'},[bookingIcon(t.icon)]),
    el('div',{class:'travel-template-copy'},[node('strong','',t.label),paragraph(t.fields.length+' campi specifici'+(builtInIds.has(t.id)?' · Predefinita':''))]),
    btn('Modifica',()=>editTemplate(t),'small'),btn(builtInIds.has(t.id)?'Ripristina':'Rimuovi',async()=>{
     if(!confirm(builtInIds.has(t.id)?'Ripristinare il modello predefinito?':'Rimuovere il modello dal catalogo? Le prenotazioni salvate rimangono inalterate.'))return;
     try{const result=await api(path+'/booking-templates/'+encodeURIComponent(t.id),{method:'DELETE'});if(token!==generation||!back.isConnected)return;templates=result;redraw();msg('Catalogo aggiornato')}catch(e){report(e)}
    },'small')
   ])));
  }
  function editTemplate(t={}){
   const {box:editorBox,back:editorBack}=modal(t.id?'Modifica tipologia':'Nuova tipologia');editorBack.setAttribute('data-personal-modal','');
   const label=input('label','Es. Trasferimento privato',t.label||'');
   const icon=select('icon',iconChoices,t.icon||'folder');
   const fields=el('textarea',{class:'field',rows:'6',value:(t.fields||[]).join('\n')});
   const roles=el('textarea',{class:'field',rows:'3',value:(t.roles||[]).join('\n')});
   const parse=v=>v.split('\n').map(x=>x.trim()).filter(Boolean);
   const submit=btn('Salva tipologia',async()=>{
    if(submit.disabled)return;submit.disabled=true;
    try{const result=await api(path+'/booking-templates',{method:'POST',body:JSON.stringify({id:t.id||'',label:label.value,icon:icon.value,fields:parse(fields.value),roles:parse(roles.value)})});if(token!==generation||!editorBack.isConnected)return;templates=result;editorBack.remove();redraw();msg('Tipologia salvata')}catch(e){report(e)}finally{submit.disabled=false}
   },'primary');
   editorBox.append(paragraph('Il modello vale per tutti i tuoi viaggi. I campi già salvati nelle prenotazioni non vengono modificati.'),field('Nome tipologia',label),field('Icona',icon),field('Campi specifici · uno per riga',fields),field('Ruoli dei luoghi (facoltativi) · uno per riga',roles),toolbar(btn('Annulla',()=>editorBack.remove(),'small'),submit));
  }
  box.append(paragraph('Crea, modifica e riutilizza le tipologie in tutti i tuoi viaggi. Nessuna nuova sezione e nessuna modifica al codice.'),btn('+ Nuova tipologia',()=>editTemplate(),'primary'),list,btn('Chiudi',()=>{back.remove();render(main)},'small'));redraw();
 }
 const bookingDocs=b=>[...(b.doc?[{file:b.doc,label:b.doc_label||(b.original?'Documento originale':'Documento già presente'),primary:true}]:[]),...(b.attachments||[]).map(a=>({...a,primary:false}))];
 function manageBookingDocs(b){
  const {box,back}=modal('Documenti · '+b.title);back.setAttribute('data-personal-modal','');
  const token=generation,id=trip.manifest.trip.id,bid=b.id,revision=trip.revision;
  const current=bookingDocs(b),known=new Set(current.map(a=>a.file));
  const label=input('label','Etichetta','Documento originale');
  const pick=el('input',{type:'file',accept:'.pdf,application/pdf',class:'field'});
  const existing=select('existing',[['','Seleziona un PDF'],...[...allDocs(trip.manifest)].filter(([name])=>!known.has(name)).map(([name,title])=>[name,title+' · '+name])],'');
  function validLabel(v){if(!v.trim()||v.trim().length>120)throw Error('Inserire un’etichetta da 1 a 120 caratteri');return v.trim()}
  async function change(action){
   if(busy)return;busy=true;
   try{
    if(token!==generation||trip?.revision!==revision)throw Error('Riaprire la gestione documenti');
    focusBooking=bid;
    await action();
    back.remove();
   }catch(e){if(token===generation)report(e)}
   finally{busy=false}
  }
  function booking(t){const item=t.manifest.bookings.find(x=>x.id===bid);if(!item)throw Error('Prenotazione non trovata');return item}
  box.append(paragraph('Conserva il riepilogo esistente e aggiungi i PDF originali o altri documenti.'));
  for(const a of current){
   const edit=input('label','Etichetta',a.label);
   box.append(card(a.label,paragraph(a.file),toolbar(doc(a.file,'Apri PDF'),btn('Sostituisci PDF',()=>{back.remove();replaceDocument(a.file)},'small')),field('Etichetta',edit),toolbar(btn('Salva etichetta',()=>change(()=>save(t=>{const x=booking(t),v=validLabel(edit.value);if(a.primary)x.doc_label=v;else x.attachments.find(y=>y.file===a.file).label=v})),'small'),a.primary?null:btn('Scollega',()=>{if(confirm('Scollegare il PDF? Il documento resta in archivio.'))change(()=>save(t=>{const x=booking(t);x.attachments=x.attachments.filter(y=>y.file!==a.file);if(!t.manifest.documents.some(y=>y.file===a.file))t.manifest.documents.push({file:a.file,title:a.label})}))},'small'))));
  }
  pick.addEventListener('change',()=>{if(pick.files[0])existing.value=''});
  existing.addEventListener('change',()=>{if(existing.value)pick.value=''});
  box.append(card('Aggiungi PDF',field('Etichetta',label),toolbar(...['Documento originale','Documento integrativo','Ricevuta','Altro'].map(x=>btn(x,()=>{label.value=x},'small'))),field('Carica PDF',pick),field('Oppure collega un PDF in archivio',existing),btn('Aggiungi',()=>change(async()=>{
   const v=validLabel(label.value),f=pick.files[0],name=f?f.name:existing.value;
   if(!name||known.has(name))throw Error('Selezionare un PDF non ancora associato');
   if((b.attachments||[]).length>=30)throw Error('Limite di 30 allegati aggiuntivi raggiunto');
   if(f){
    const data=new FormData();data.append('file',f);
    const result=await api(path+'/trips/'+encodeURIComponent(id)+'/documents',{method:'POST',body:data});
    if(token!==generation||!back.isConnected)return;
    const latest=await api(path+'/trips/'+encodeURIComponent(id));
    if(token!==generation||!back.isConnected)return;
    trip=latest;
    if(result.revision!==revision+1||latest.revision!==result.revision){back.remove();render(main);throw Error('PDF conservato in Documenti. Il viaggio è cambiato: ricollegarlo dalla prenotazione.')}
   }
   try{await save(t=>{const x=booking(t);if(bookingDocs(x).some(a=>a.file===name))throw Error('PDF già associato');(x.attachments||(x.attachments=[])).push({file:name,label:v})})}
   catch(e){if(f){back.remove();render(main);msg('PDF conservato in Documenti. Riapri la prenotazione per collegarlo.',true)}throw e}
  }),'primary')),btn('Chiudi',()=>{if(!busy)back.remove()},'small'));
 }
 function replaceDocument(name){
  if(!name||!trip)return;
  const {box,back}=modal('Sostituisci PDF');back.setAttribute('data-personal-modal','');
  const token=generation,revision=trip.revision,target=tripURL(),m=trip.manifest;
  const references=[...m.bookings.flatMap(b=>bookingDocs(b).filter(a=>a.file===name).map(a=>({type:'Prenotazione',item:b,primary:a.primary}))),...m.guides.filter(g=>g.doc===name).map(g=>({type:'Guida',item:g})),...(m.expenses||[]).filter(e=>e.doc===name).map(e=>({type:'Spesa',item:e}))];
  const pick=el('input',{type:'file',accept:'.pdf,application/pdf',class:'field'});
  const info=paragraph('Nessun file selezionato'),original=el('input',{type:'checkbox',checked:true});
  const shared=el('input',{type:'checkbox'}),preview=btn('Anteprima nuovo PDF',()=>{
   const f=pick.files[0];if(!f)return;
   const url=URL.createObjectURL(f);
   const a=el('a',{href:url,target:'_blank',rel:'noopener noreferrer'});a.click();
   setTimeout(()=>URL.revokeObjectURL(url),60000);
  },'small');
  const submit=btn('Conferma sostituzione',async()=>{
   const f=pick.files[0];if(!f||submit.disabled||busy)return;
   if(references.length>1&&!shared.checked)return;
   if(!confirm('Sostituire definitivamente il PDF '+name+' con '+f.name+'? Il precedente verrà rimosso dall’archivio del viaggio; i collegamenti saranno aggiornati.'))return;
   busy=true;submit.disabled=true;pick.disabled=true;
   try{
    const data=new FormData();data.append('file',f);
    await api(target+'/documents/'+encodeURIComponent(name)+'/replace?revision='+revision+'&confirm_shared='+shared.checked+'&original='+original.checked,{method:'POST',body:data});
    if(token!==generation||!trip)return;
    back.remove();await reloadView();msg('PDF sostituito. Aggiorna la copia offline nell’app Android.');
   }catch(e){if(token===generation&&back.isConnected)report(e)}
   finally{busy=false;if(back.isConnected){pick.disabled=false;refresh()}}
  },'primary');
  function refresh(){const f=pick.files[0];info.textContent=f?f.name+' · '+(f.size/1024).toLocaleString('it-IT',{maximumFractionDigits:0})+' KB':'Nessun file selezionato';preview.disabled=!f;submit.disabled=!f||(references.length>1&&!shared.checked)}
  pick.addEventListener('change',refresh);shared.addEventListener('change',refresh);
  box.append(paragraph('Documento attuale: '+name),doc(name,'Apri PDF attuale'),paragraph('Il nuovo file sostituirà il precedente, mantenendo i collegamenti e gli altri dati del viaggio.'),
   ...(references.length?[paragraph('Elementi collegati: '+references.length),...references.map(x=>paragraph(x.type+' · '+x.item.title))]:[paragraph('Documento non associato a prenotazioni, guide o spese.')]),
   ...(references.length>1?[el('label',{class:'rowtask'},[shared,' Confermo la sostituzione per tutti gli elementi collegati.'])]:[]),
   field('Nuovo PDF',pick),info,preview,
   ...(references.some(x=>x.type==='Prenotazione'&&x.primary)?[el('label',{class:'rowtask'},[original,' Contrassegna come documento originale della prenotazione'])]:[]),
   paragraph('Le copie offline Android e i PDF già esportati non cambiano automaticamente. Aggiorna il viaggio offline dopo la sostituzione.'),
   toolbar(btn('Annulla',()=>{if(!busy)back.remove()},'small'),submit));refresh();
 }
 function flightDetail(b){
  const {box,back}=modal(b.title||'Prenotazione volo');back.setAttribute('data-personal-modal','');
  const token=generation,revision=trip.revision,base=tripURL()+'/bookings/'+encodeURIComponent(b.id);
  const explicit=Array.isArray(b.flight_segments),segments=explicit?b.flight_segments:[null];
  const cards=el('div'),controls=[],rows=[],buttons=[];
  let running=false,suggestions=[],suggestionNotice='';
  const alive=()=>token===generation&&back.isConnected&&trip?.revision===revision;
  function setBusy(v){running=v;buttons.forEach(x=>x.disabled=v)}
  function show(display,r){
   const items=[node('strong','',r.state||'Stato non disponibile')];
   if(r.arrival_state)items.push(paragraph(r.arrival_state));
   if(r.needs_identity)items.push(paragraph('Aggiungi le singole tratte tramite Gestisci tratte.'));
   for(const [label,k] of [['Partenza','departure'],['Arrivo','arrival']]){
    const x=r[k];if(!x)continue;
    const fmt=v=>typeof v==='string'&&v.length>=16?v.slice(0,10).split('-').reverse().join('/')+' '+v.slice(11,16):'';
    const times=[['Programmato',x.scheduled],['Stimato',x.estimated],['Effettivo',x.actual]].filter(([,v])=>v).map(([l,v])=>l+' '+fmt(v));
    if(times.length)items.push(paragraph(label+' · '+times.join(' · ')));
    if(x.terminal||x.gate)items.push(paragraph([x.terminal?'Terminal '+x.terminal:'',x.gate?'Gate '+x.gate:''].filter(Boolean).join(' · ')));
   }
   if(r.checked_at)items.push(paragraph('Consultato '+new Date(r.checked_at).toLocaleString('it-IT')+(r.cached?' · Risultato in cache':'')));
   display.replaceChildren(...items);
  }
  async function check(indices,force){
   if(running||!alive())return;
   setBusy(true);
   try{
    let nextAt=0;
    for(const i of indices){
     if(!alive())break;
     if(Date.now()<nextAt)await new Promise(resolve=>setTimeout(resolve,nextAt-Date.now()));
     if(!alive())break;
     const display=rows[i];display.replaceChildren(paragraph('Consultazione Airportia in corso…'));
     const payload={force};if(explicit)Object.assign(payload,{segment:i,revision});
     const r=await api(base+'/flight-status',{method:'POST',body:JSON.stringify(payload)});
     if(!alive())break;
     show(display,r);
     if(r.checked_at&&!r.cached)nextAt=Date.now()+10000;
     if(r.state==='Servizio temporaneamente non disponibile'||r.state==='Attendere prima di un nuovo controllo')break;
    }
   }catch(e){if(alive())msg('Verifica non riuscita. Ricarica la prenotazione o consulta la compagnia.',true)}
   finally{setBusy(false)}
  }
  function editSegments(){
   if(running||!alive())return;
   const editor=el('div'),entries=[];let saving=false;
   const {box:eb,back:ex}=modal('Gestisci tratte aeree');ex.setAttribute('data-personal-modal','');
   const add=(value={})=>{
    if(entries.length>=8)return;
    const fields={};const row=el('div',{class:'travel-card'});
    for(const [k,l] of [['number','Numero volo'],['date','Data locale di partenza'],['from','Partenza (IATA)'],['to','Arrivo (IATA)']]){
     const c=input(k,'',value[k]||'');if(k==='date')c.type='date';fields[k]=c;row.append(field(l,c));
    }
    const entry={row,fields};entries.push(entry);
    row.append(btn('Elimina tratta',()=>{if(!saving){entries.splice(entries.indexOf(entry),1);row.remove()}},'small'));editor.append(row);
   };
   if(explicit)b.flight_segments.forEach(add);else if(suggestions.length)suggestions.forEach(add);else add();
   const addBtn=btn('+ Aggiungi tratta',()=>{if(!saving)add()},'small');
   const submit=btn('Salva tratte',async()=>{
    if(saving||!alive())return;
    if(!entries.length&&!confirm('Rimuovere tutte le tratte di Flight Status? I documenti restano invariati.'))return;
    saving=true;submit.disabled=true;
    try{
     const segments=entries.map(e=>Object.fromEntries(Object.entries(e.fields).map(([k,c])=>[k,c.value.trim()])));
     const result=await api(base+'/flight-segments',{method:'POST',body:JSON.stringify({revision,segments})});
     if(!alive()||!ex.isConnected)return;
     trip={...trip,...result};ex.remove();back.remove();render(main);msg('Tratte salvate.');
     const updated=trip.manifest.bookings.find(x=>x.id===b.id);if(updated&&token===generation)flightDetail(updated);
    }catch(e){if(ex.isConnected)report(e)}
    finally{saving=false;submit.disabled=false}
   },'primary');
   eb.append(paragraph(explicit?'Modifica le tratte già salvate.':'NextDo ha cercato automaticamente i dati già presenti nella prenotazione e nei PDF collegati. Conferma o completa le informazioni rilevate.'),suggestionNotice?paragraph(suggestionNotice):null,paragraph('La data è quella locale dell’aeroporto di partenza. I PDF originali non cambiano.'),editor,addBtn,submit);
  }
  for(const [i,f] of segments.entries()){
   const display=el('div',{class:'travel-card'},[paragraph('Stato non ancora consultato')]);rows.push(display);
   const button=btn(explicit?'Controlla volo':'Conferma tratte',()=>explicit?check([i],true):editSegments(),'small');buttons.push(button);
   cards.append(card(f?f.number+' · '+f.from+' → '+f.to:'Stato volo',f?paragraph(dayFmt(f.date)):null,display,button));
  }
  const all=btn('Controlla tutti i voli',()=>check(segments.map((_,i)=>i),true),'primary');buttons.push(all);
  const manage=btn('Gestisci tratte',editSegments,'primary');buttons.push(manage);
  box.append(paragraph([b.type,b.date,b.place].filter(Boolean).join(' · ')),lines(b.lines),lines(b.fields),
   toolbar(...bookingDocs(b).map(a=>doc(a.file,a.label)),safeLink(b.source,'Fonte prenotazione')),
   paragraph('Stato dei voli · Sperimentale'),manage,cards,segments.length>1?all:null,safeLink('https://www.airportia.com/','Fonte: Airportia'),
   paragraph('Dati indicativi. Verifica con la compagnia. Nessun controllo in background; le tratte vengono consultate in sequenza soltanto mentre il dettaglio è aperto.'));
  if(explicit){if(segments.length)check(segments.map((_,i)=>i),false)}
  else{
   setBusy(true);rows[0].replaceChildren(paragraph('Rilevamento automatico delle tratte…'));
   (async()=>{
    try{
     const r=await api(base+'/flight-suggestions',{method:'POST',body:JSON.stringify({revision})});
     if(!alive())return;
     suggestions=Array.isArray(r.segments)?r.segments:[];
     if(r.pdf_skipped)suggestionNotice='Alcuni PDF non erano leggibili o superavano il limite di estrazione.';
     else if(!suggestions.length)suggestionNotice='Nessuna tratta riconosciuta con sufficiente precisione.';
    }catch(e){if(alive())suggestionNotice='Importazione automatica non riuscita. Puoi completare le tratte manualmente.'}
    finally{setBusy(false)}
    if(alive()){rows[0].replaceChildren(paragraph('Conferma le tratte prima di consultare Airportia.'));editSegments()}
   })();
  }
 }
 function bookingEdit(b,index){
  const {box,back}=modal('Prenotazione');back.setAttribute('data-personal-modal','');
  const initial=bookingTemplate(b),choices=templates.map(t=>[t.id,t.label]);
  if(!choices.some(([id])=>id===initial.id))choices.push([initial.id,initial.label+' (modello non presente)']);
  const kind=select('kind',choices,initial.id),existing=index>=0;
  const model=()=>templates.find(t=>t.id===kind.value)||initial;
  const spec=[['type','Categoria originale / personalizzata'],['title','Titolo'],['ref','Riferimento'],['date','Data / periodo'],['status','Stato'],['place','Luogo originale (testo)'],['price','Prezzo'],['map','Link mappa originale HTTPS'],['source','Link fonte HTTPS'],['extraLink','Link aggiuntivo HTTPS'],['extraLabel','Etichetta link']];
  const form=el('form',{class:'formgrid'},[field('Tipologia',kind)]),controls={};
  for(const [k,label] of spec){const c=input(k,'',b[k]||'');controls[k]=c;form.append(field(label,c))}
  const docs=allDocs(trip.manifest);
  controls.doc=select('doc',[['','Nessun PDF'],...[...docs].filter(([name])=>!(b.attachments||[]).some(a=>a.file===name)).map(([name,title])=>[name,title+' · '+name])],b.doc||'');
  form.append(field('PDF già caricato in Documenti',controls.doc));
  const details=el('textarea',{class:'field',rows:'4',value:pairsText(b.lines)});
  const specific=el('div',{class:'full travel-booking-fields'}),rows=el('div',{class:'travel-booking-field-grid'}),entries=[];
  function addRow(label='',value='',suggested=false,original=null){
   const name=input('label','Nome campo',label),val=el('textarea',{class:'field',rows:'1',placeholder:'Valore',value}),item=el('div',{class:'travel-booking-field-row'},[name,val]);
   name.setAttribute('aria-label','Nome campo specifico');val.setAttribute('aria-label','Valore '+(label||'campo specifico'));
   const entry={name,val,item,suggested,original,initialName:name.value,initialValue:val.value};entries.push(entry);
   item.append(btn('×',()=>{nextDoDirtyModals.add(back);entries.splice(entries.indexOf(entry),1);item.remove()},'small'));rows.append(item);
  }
  function insertFields(){const known=new Set(entries.map(x=>x.name.value.trim().toLowerCase()));for(const k of model().fields||[])if(!known.has(k.toLowerCase())){addRow(k,'',true);known.add(k.toLowerCase())}}
  for(const [k,v] of b.fields||[])addRow(k,v,false,[k,v]);
  kind.addEventListener('change',()=>{if(!existing)insertFields()});if(!existing)insertFields();
  specific.append(node('h3','','Campi specifici e personalizzati'),paragraph('Le prenotazioni esistenti mantengono i campi originali. Usa il pulsante per aggiungere i suggerimenti del modello solo quando necessario.'),rows,toolbar(btn('+ Campo libero',()=>{nextDoDirtyModals.add(back);addRow()},'small'),btn('Aggiungi campi del modello',()=>{nextDoDirtyModals.add(back);insertFields()},'small')));
  form.append(field('Dettagli originali (etichetta | valore)',details),specific,el('div',{class:'actions full'},[btn('Annulla',()=>{if(nextDoCanDismissModal(back))back.remove()}),el('button',{type:'submit',class:'btn primary',text:'Salva'})]));
  form.addEventListener('submit',async e=>{e.preventDefault();if(busy||!back.isConnected)return;const restore=freezeTripEditor(form,back);busy=true;try{
   const v=Object.fromEntries(Object.entries(controls).map(([k,c])=>[k,c.value]));if(!v.title.trim())throw Error('Inserire un titolo');
   const fields=entries.filter(x=>x.original||(!x.suggested&&(x.name.value.trim()||x.val.value.trim()))||(x.suggested&&x.val.value.trim())).map(x=>x.original&&x.name.value===x.initialName&&x.val.value===x.initialValue?x.original:[x.name.value.trim(),x.val.value]);
   if(fields.some(([k])=>!k))throw Error('Inserire il nome di tutti i campi');
   const t=model(),changed=kind.value!==initial.id;
   const n={...b,...v,id:b.id||'booking-'+uid(),lines:details.value===pairsText(b.lines)?(b.lines||[]):readPairs(details.value),fields};
   if(!existing||changed){n.kind=kind.value;n.template_label=t.label;n.template_icon=t.icon;if(!v.type)n.type=t.label}
   else if(!Object.prototype.hasOwnProperty.call(b,'type')&&!v.type)delete n.type;
   await save(t=>{if(index<0)t.manifest.bookings.push(n);else t.manifest.bookings[index]=n});back.remove()
  }catch(e){report(e)}finally{busy=false;restore()}});
  box.append(form);
 }
 function guideEdit(g,index){
  editor('Guida pratica',[...fieldlist(g,[['category','Categoria'],['title','Titolo'],['summary','Sintesi','textarea'],['doc','Nome PDF già caricato']]),['items','Indicazioni (etichetta | valore per riga)',pairsText(g.items),'textarea'],['links','Link (etichetta | URL HTTPS)',pairsText((g.links||[]).map(x=>[x.label,x.url])),'textarea']],v=>save(t=>{const n={...g,...v,id:g.id||'guide-'+uid(),severity:g.severity||'info',items:readPairs(v.items),links:readPairs(v.links).map(([label,url])=>({label,url}))};if(index<0)t.manifest.guides.push(n);else t.manifest.guides[index]=n}))
 }
 function dayEdit(d){editor('Giornata',fieldlist(d,[['place','Luogo'],['headline','Titolo'],['description','Descrizione','textarea']]),v=>save(t=>Object.assign(t.manifest.days.find(x=>x.date===d.date),v)))}
 function eventEdit(d,e,index){
  const bookings=[['','Nessuna'],...trip.manifest.bookings.map(b=>[b.id,b.title])],guides=[['','Nessuna'],...trip.manifest.guides.map(g=>[g.id,g.title])];
  editor('Evento',fieldlist(e,[['time','Orario'],['type','Tipo'],['title','Titolo'],['details','Dettagli','textarea'],['bid','Prenotazione collegata',bookings],['gid','Guida collegata',guides]]),v=>save(t=>{const arr=t.manifest.days.find(x=>x.date===d.date).events;const n={...e,...v};if(index<0)arr.push(n);else arr[index]=n}))
 }
 const dayFmt=d=>new Date(d+'T12:00:00').toLocaleDateString('it-IT',{weekday:'short',day:'numeric',month:'short'});
 const mapQuery=p=>located(p)?p.lat+','+p.lon:p?.address||p?.place||'';
 const navLink=b=>{if(!b)return null;const q=mapQuery(b);const links=q?nextDoMapLinks(q):[safeLink(b.map,'Apri in Maps')].filter(Boolean);return links.length?toolbar(...links):null};
 const allDocs=m=>{const docs=new Map();for(const d of m.documents)docs.set(d.file,d.title);for(const g of m.guides)if(g.doc)docs.set(g.doc,g.title);for(const e of m.expenses||[])if(e.doc)docs.set(e.doc,e.title);for(const b of m.bookings)for(const a of bookingDocs(b))docs.set(a.file,b.title+' · '+a.label);return docs};
 const switchTab=k=>{tab=k;render(main)};
 const tripURL=()=>path+'/trips/'+encodeURIComponent(trip.manifest.trip.id);
 async function reloadView(){const token=generation,id=trip.manifest.trip.id;const r=await api(path+'/trips/'+encodeURIComponent(id));if(token!==generation)return;trip=r;render(main)}
 function mobileEditor(){
  const {box,back}=modal('NextDo Viaggi · Android');back.setAttribute('data-personal-modal','');
  const token=generation,list=el('div'),code=el('div');
  const reload=async()=>{try{const ds=await api(path+'/mobile/devices');if(token!==generation||!back.isConnected)return;list.replaceChildren(...ds.map(d=>card(d.label,paragraph(d.revoked?'Revocato':new Date(d.expires*1000)<new Date()?'Scaduto':'Associato fino al '+new Date(d.expires*1000).toLocaleDateString('it-IT')),d.revoked?null:btn('Revoca',async()=>{if(!confirm('Revocare questo dispositivo? I dati offline già scaricati restano sul telefono fino alla cancellazione locale.'))return;try{await api(path+'/mobile/devices/'+encodeURIComponent(d.id)+'/revoke',{method:'POST'});reload()}catch(e){report(e)}},'small'))));if(!ds.length)list.append(paragraph('Nessun dispositivo associato'))}catch(e){report(e)}};
  box.append(paragraph('Usa l’app Android solo con un URL HTTPS diretto e sicuro di NextDo, raggiungibile dal telefono. L’ingress di Home Assistant non è un URL API autonomo. L’app accede soltanto ai tuoi viaggi e può salvare la cronologia importata dopo conferma.'),btn('Genera codice di associazione',async()=>{try{const r=await api(path+'/mobile/pair',{method:'POST'});if(token!==generation||!back.isConnected)return;const value=input('pair','',r.code);value.readOnly=true;code.replaceChildren(paragraph('Codice monouso valido 5 minuti. Non condividerlo.'),value,btn('Copia codice',async()=>{try{await navigator.clipboard.writeText(value.value);msg('Codice copiato')}catch{value.select();msg('Copia manualmente il codice selezionato')}},'small'))}catch(e){report(e)}},'primary'),code,list);reload();
 }
 function servicesEditor(){
  const {box,back}=modal('Servizi Viaggi');back.setAttribute('data-personal-modal','');
  const token=generation;
  box.append(paragraph('GroqCloud rimane dedicato all’analisi delle prenotazioni. Geoapify serve per indirizzi e coordinate. Le immagini si caricano dal dispositivo, senza chiavi API fotografiche.'));
  (async()=>{try{
   const cfg=await api(path+'/services');if(token!==generation||!back.isConnected)return;
   const geo=input('geoapify','Incolla API key Geoapify','','password'),removeG=el('input',{type:'checkbox'});
   box.append(field('Geoapify — '+(cfg.geoapify_configured?'Configurata':'Da configurare'),geo),safeLink('https://myprojects.geoapify.com/','Richiedi chiave Geoapify'),el('label',{},[removeG,' Rimuovi chiave Geoapify']),paragraph('Chiave cifrata sul Raspberry, esclusa dagli ZIP. Lascia vuoto per mantenere la chiave esistente.'),btn('Salva configurazione',async()=>{try{await api(path+'/services',{method:'POST',body:JSON.stringify({geoapify:geo.value,remove:removeG.checked?['geoapify']:[]})});back.remove();msg('Servizi Viaggi aggiornati')}catch(e){report(e)}},'primary'))
  }catch(e){report(e)}})();
 }
 function coverEditor(photoTarget='cover',initialQuery=''){
  if(typeof photoTarget!=='string')photoTarget='cover';
  const {box,back}=modal(photoTarget==='cover'?'Copertina del viaggio':'Immagine della tappa');back.setAttribute('data-personal-modal','');
  const file=el('input',{type:'file',accept:'image/jpeg,image/png,image/webp',class:'field'});
  const preview=el('div',{class:'travel-spot-photo'}),target=tripURL(),token=generation;
  const upload=btn('Salva immagine',async()=>{
   if(!file.files[0]||upload.disabled)return;
   upload.disabled=true;const data=new FormData();data.append('file',file.files[0]);
   try{await api(target+'/photo/upload?target='+encodeURIComponent(photoTarget),{method:'POST',body:data});back.remove();if(token===generation)await reloadView()}catch(e){report(e);upload.disabled=false}
  },'primary');upload.disabled=true;
  file.addEventListener('change',()=>{
   preview.replaceChildren();upload.disabled=true;const selected=file.files[0];
   if(!selected)return;
   if(!['image/jpeg','image/png','image/webp'].includes(selected.type)||selected.size>5*1024*1024){preview.append(paragraph('Seleziona una foto JPEG, PNG o WebP fino a 5 MB.'));return}
   const reader=new FileReader();
   reader.onload=()=>{if(token!==generation||!back.isConnected||file.files[0]!==selected)return;preview.replaceChildren(el('img',{src:reader.result,alt:'Anteprima immagine'}));upload.disabled=false};
   reader.onerror=()=>preview.replaceChildren(paragraph('Impossibile leggere il file.'));
   reader.readAsDataURL(selected);
  });
  box.append(card('Carica dal dispositivo',paragraph('Fotografie personali o immagini create in ChatGPT. Formati JPEG, PNG e WebP, fino a 5 MB. Le immagini sono salvate localmente nel viaggio.'),file,preview,upload));
 }
 function spotPhoto(img){
  return img?el('div',{class:'travel-spot-photo'},[el('img',{src:'data:image/jpeg;base64,'+img.jpeg,alt:'Foto della tappa',loading:'lazy'}),el('div',{class:'travel-spot-credit'},[img.credit||'',img.license?' · '+img.license:'',safeLink(img.source,'Fonte')])]):null;
 }
 let geoKey='';
 const located=p=>typeof p?.lat==='number'&&typeof p?.lon==='number';
 const locationNav=p=>navLink(p);
 function resolveRoadPoint(p){
  if(!p.booking_id&&!p.location_id)return p;
  const b=trip.manifest.bookings.find(x=>x.id===p.booking_id);
  const l=b?.locations?.find(x=>x.id===p.location_id);
  return l?{...l,id:p.id,reached:p.reached}:null;
 }
 function bookingDates(value){
  const text=String(value||'').trim().toLowerCase(),dates=new Set(),months=['gennaio','febbraio','marzo','aprile','maggio','giugno','luglio','agosto','settembre','ottobre','novembre','dicembre'];
  const add=(y,m,d)=>{const iso=String(y).padStart(4,'0')+'-'+String(m).padStart(2,'0')+'-'+String(d).padStart(2,'0');const n=new Date(iso+'T00:00:00Z');if(Number.isFinite(n.getTime())&&n.toISOString().slice(0,10)===iso)dates.add(iso)};
  for(const a of text.matchAll(/\b(\d{4})-(\d{2})-(\d{2})\b/g))add(a[1],a[2],a[3]);
  for(const a of text.matchAll(/\b(\d{1,2})\/(\d{1,2})\/(\d{4})\b/g))add(a[3],a[2],a[1]);
  const month=months.join('|');
  for(const a of text.matchAll(new RegExp('\\b(\\d{1,2})(?:\\s*[-–—]\\s*(\\d{1,2}))?\\s+('+month+')\\s+(\\d{4})\\b','g'))){const m=months.indexOf(a[3])+1;add(a[4],m,a[1]);if(a[2])add(a[4],m,a[2])}
  return [...dates].sort();
 }
 function bookingDayEntries(m,day){
  const out=[];
  for(const b of m.bookings||[]){
   const kind=bookingKind(b);if(['insurance','esim'].includes(kind))continue;
   if(/annullat|cancellat|cancelled/i.test(String(b.status||'')))continue;
   const fields=[...(b.lines||[]),...(b.fields||[])];
   const pairs=kind==='hotel'?[['Check-in',/^check[\s-]*in$/i],['Check-out',/^check[\s-]*out$/i]]:kind==='car'?[['Ritiro',/^ritiro$/i],['Riconsegna',/^riconsegna$/i]]:kind==='parking'?[['Ingresso',/^ingresso$/i],['Uscita',/^uscita$/i]]:[];
   const dates=bookingDates(b.date);
   const actions=[];
   if(kind==='flight'&&(b.flight_segments||[]).length){for(const f of b.flight_segments)if(f.date===day.date)actions.push('Partenza '+f.number+' · '+f.from+' → '+f.to)}
   else if(pairs.length){
    for(const [i,[label,pattern]] of pairs.entries()){
     const sources=fields.filter(([k])=>pattern.test(String(k).trim())).map(([,v])=>v),explicit=[...new Set(sources.flatMap(bookingDates))];
     const date=explicit.length===1?explicit[0]:explicit.length===0&&dates.length===2?dates[i]:null;
     if(date===day.date)actions.push(label);
    }
    if(!actions.length&&dates.length===1&&dates[0]===day.date)actions.push('Prenotazione');
   }else if(dates.length===1&&dates[0]===day.date)actions.push('Prenotazione');
   if(actions.length)out.push({booking:b,actions});
  }
  return out;
 }
 function bookingSchedule(d){
  const entries=bookingDayEntries(trip.manifest,d),linked=new Set((d.events||[]).map(e=>e.bid).filter(Boolean));
  const pending=entries.filter(x=>!linked.has(x.booking.id));
  if(!pending.length)return null;
  const section=card('Prenotazioni della giornata',paragraph('Ricavate automaticamente dalle date delle prenotazioni. Gli eventi già collegati non sono duplicati.'));
  for(const {booking:b,actions} of pending){
   const unlinked=(d.events||[]).map((e,i)=>({e,i})).filter(({e})=>!e.bid);
   const item=card(b.title,paragraph(actions.join(' / ')+' · '+(b.date||'')),...(b.locations||[]).map(locationLine),toolbar(!(b.locations||[]).length?navLink(b):null,btn('Apri prenotazione',()=>{focusBooking=b.id;switchTab('prenotazioni')},'small')),el('details',{class:'roadmap-documents'},[el('summary',{text:'Documenti e dettagli'}),toolbar(...bookingDocs(b).map(a=>doc(a.file,a.label)))]));
   if(unlinked.length){
    const selectEvent=select('event-index',[['','Seleziona un evento esistente'],...unlinked.map(({e,i})=>[String(i),[e.time,e.title].filter(Boolean).join(' · ')])],'');
    item.append(toolbar(selectEvent,btn('Collega evento',async()=>{if(busy||selectEvent.value==='')return;const index=Number(selectEvent.value);if(!confirm('Collegare la prenotazione all’evento selezionato? Il testo originale dell’evento resta conservato.'))return;busy=true;try{await save(t=>{const event=t.manifest.days.find(x=>x.date===d.date).events[index];if(event.bid)throw Error('Evento già collegato');event.bid=b.id})}catch(e){report(e)}finally{busy=false}},'small')));
   }
   section.append(item);
  }
  return section;
 }
 function bookingCostCandidates(m){
  const linked=new Set((m.expenses||[]).map(e=>e.booking_id).filter(Boolean));
  return (m.bookings||[]).filter(b=>b.price&&!linked.has(b.id)&&!/annullat|cancellat|cancelled/i.test(String(b.status||'')));
 }
 function bookingPrice(value){
  const text=String(value||'').trim();
  const match=text.match(/^(?:(US\$|USD|EUR|€|GBP|CHF|CAD|AUD)\s*(\d{1,8}(?:[.,]\d{1,2})?)|(\d{1,8}(?:[.,]\d{1,2})?)\s*(US\$|USD|EUR|€|GBP|CHF|CAD|AUD))(?:\s*(?:[-–·]\s*)?(?:pagat[oaie]|da pagare|da sostenere))?$/i);
  if(!match)return null;
  const raw=(match[1]||match[4]).toUpperCase(),currency=raw==='US
 function roadmapLocations(d){
  const points=d.route_points||[],pending=points.find(p=>!p.reached&&resolveRoadPoint(p));
  const next=pending&&resolveRoadPoint(pending);
  const top=card('Prossima destinazione',next?node('h2','',next.label):paragraph(points.length?'Nessuna tappa disponibile da raggiungere.':'Organizza le tappe della giornata per avere la navigazione pronta.'),next?paragraph(next.address||next.role||''):null,next?paragraph(located(next)?'GPS pronto · '+next.lat+', '+next.lon:'Coordinate da verificare'):null,next?locationNav(next):null,btn('Organizza tappe',()=>routeEditor(d),'small'));
  top.classList.add('roadmap-next');
  const strip=el('div',{class:'roadmap-strip','aria-label':'Sequenza delle tappe'});
  for(const [i,p] of points.entries()){
   const loc=resolveRoadPoint(p);
   const item=btn((i+1)+'. '+(loc?.label||p.label),()=>document.getElementById('roadmap-stop-'+i)?.scrollIntoView({block:'center'}),p===pending?'primary':'small');
   strip.append(item);
  }
  const stops=el('div',{class:'roadmap-stops'});
  for(const [i,p] of points.entries()){
   const loc=resolveRoadPoint(p);
   const row=card((i+1)+'. '+(loc?.label||p.label),paragraph(p.reached?'Raggiunta':p===pending?'Prossima tappa':'Da raggiungere'),loc?locationLine(loc):paragraph('Luogo collegato non disponibile. Organizza il percorso per sostituirlo.'),btn(p.reached?'Segna da raggiungere':'Segna raggiunta',async()=>{if(busy)return;busy=true;try{await save(t=>{const target=t.manifest.days.find(x=>x.date===d.date).route_points.find(x=>x.id===p.id);target.reached=!p.reached})}catch(e){report(e)}finally{busy=false}},'small'));
   row.id='roadmap-stop-'+i;stops.append(row);
  }
  return el('section',{class:'roadmap-plan'},[top,strip,stops]);
 }
 function roadmapMap(d){
  const stops=(d.route_points||[]).map((p,i)=>({p:resolveRoadPoint(p),i})).filter(x=>located(x.p));
  const box=el('details',{class:'card travel-card roadmap-map'});box.append(el('summary',{text:'Mappa della giornata'}));
  if(!stops.length){box.append(paragraph('Aggiungi tappe con coordinate confermate per visualizzare la mappa.'));return box}
  const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg');
  svg.setAttribute('viewBox','0 0 768 768');svg.setAttribute('role','img');svg.setAttribute('aria-label','Posizioni delle tappe della giornata');
  const merc=p=>{const lat=Math.max(-85.05112878,Math.min(85.05112878,p.lat))*Math.PI/180;return [(p.lon+180)/360,(1-Math.asinh(Math.tan(lat))/Math.PI)/2]};
  const anchor=merc(stops[0].p)[0],xy=p=>{const [x,y]=merc(p);return [anchor+((x-anchor+1.5)%1)-.5,y]};
  const xs=stops.map(x=>xy(x.p)[0]),ys=stops.map(x=>xy(x.p)[1]);
  const minX=Math.min(...xs),maxX=Math.max(...xs),minY=Math.min(...ys),maxY=Math.max(...ys);
  const z=Math.max(0,Math.min(18,Math.floor(Math.log2(1/Math.max(1e-9,maxX-minX,maxY-minY))))),n=2**z,cx=Math.floor((minX+maxX)/2*n),cy=Math.max(0,Math.min(n-1,Math.floor((minY+maxY)/2*n)));
  const project=p=>{const [x,y]=xy(p);return [(x*n-cx+1)*256,(y*n-cy+1)*256]};
  const make=(tag,attrs)=>{const a=document.createElementNS(ns,tag);Object.entries(attrs).forEach(([k,v])=>a.setAttribute(k,v));svg.append(a);return a};
  const bg=make('image',{x:0,y:0,width:768,height:768});
  for(const {p,i} of stops){const [x,y]=project(p);make('circle',{cx:x,cy:y,r:12,fill:'#147ab8',stroke:'white','stroke-width':2});const t=make('text',{x,y:y+4,'text-anchor':'middle','font-size':11,fill:'#fff'});t.textContent=String(i+1)}
  let x=0,y=0,w=768,h=768;const draw=()=>svg.setAttribute('viewBox',[x,y,w,h].join(' '));
  const zoom=f=>{if(w*f<40||w*f>2400)return;x+=w*(1-f)/2;y+=h*(1-f)/2;w*=f;h*=f;draw()};
  const status=paragraph('Posizioni salvate; cartografia non caricata.');
  const loadMap=btn('Carica cartografia Geoapify',()=>{if(!confirm('Caricare la mappa dell’area? Geoapify riceverà gli indici delle tessere.'))return;loadMap.disabled=true;bg.addEventListener('load',()=>{status.textContent='Geoapify · © OpenMapTiles · © OpenStreetMap contributors';loadMap.disabled=false},{once:true});bg.addEventListener('error',()=>{status.textContent='Cartografia non disponibile. Verifica la chiave Geoapify.';loadMap.disabled=false},{once:true});bg.setAttribute('href','api/personal/trips/'+encodeURIComponent(trip.manifest.trip.id)+'/timeline/map/'+z+'/'+((cx%n+n)%n)+'/'+cy)},'small');
  box.append(toolbar(loadMap,btn('+ Zoom',()=>zoom(.7),'small'),btn('− Zoom',()=>zoom(1/.7),'small'),btn('Centra',()=>{x=0;y=0;w=768;h=768;draw()},'small')),svg,status,paragraph('Indicatori numerati: posizioni reali salvate, non un tracciato stradale.'),...stops.map(({p,i})=>toolbar(btn((i+1)+'. '+p.label,()=>{const [px,py]=project(p);x=px-150;y=py-150;w=300;h=300;draw()},'small'),locationNav(p))));
  return box;
 }
 function roadmapDirectory(){
  const details=el('details',{class:'card travel-card roadmap-directory'});
  details.append(el('summary',{text:'Tutti i luoghi del viaggio · gestione GPS'}));
  for(const [i,b] of trip.manifest.bookings.entries())details.append(card(b.title,paragraph(b.place||'Luogo originale non definito'),...(b.locations||[]).map(locationLine),toolbar(!(b.locations||[]).length?navLink(b):null,btn('Gestisci luoghi',()=>geoEditor(b,i),'small'))));
  return details;
 }
 const locationLine=p=>el('div',{class:'travel-mini'},[el('div',{},[node('strong','',p.role?p.role+' · '+p.label:p.label),paragraph([p.code,p.address,p.time,located(p)?p.lat+', '+p.lon:'Coordinate da verificare'].filter(Boolean).join(' · '))]),locationNav(p)]);
 function placeEditor(initial,roles,onSave){
  const {box,back}=modal('Luogo e coordinate');back.setAttribute('data-personal-modal','');
  const loc={...initial,id:initial.id||'loc-'+uid()};
  const role=input('role','Es. Partenza, Scalo, Arrivo',loc.role||''),label=input('label','Nome della tappa',loc.label||''),code=input('code','Codice aeroporto/stazione (facoltativo)',loc.code||''),when=input('time','Data / ora (facoltativa)',loc.time||''),query=input('query','Nome, indirizzo, città e paese',loc.address||loc.label||''),notes=el('textarea',{class:'field',rows:'3',value:loc.notes||''});
  const results=el('div'),chosen=el('div');let candidate=located(loc)?{address:loc.address,lat:loc.lat,lon:loc.lon,map:loc.map,source:loc.source}:null;
  const draw=()=>chosen.replaceChildren(paragraph(candidate?'Coordinate selezionate: '+candidate.lat+', '+candidate.lon:'Coordinate non ancora confermate'));
  draw();
  query.addEventListener('input',()=>{candidate=null;draw()});
  const find=btn('Cerca con Geoapify',async()=>{if(find.disabled)return;find.disabled=true;results.replaceChildren(paragraph('Ricerca…'));try{const list=await api(path+'/geocode',{method:'POST',body:JSON.stringify({query:query.value,key:geoKey})});if(!back.isConnected)return;results.replaceChildren();for(const r of list)results.append(card(r.address,paragraph(r.lat+', '+r.lon+' · '+r.source),safeLink(r.map,'Verifica'),btn('Seleziona',()=>{candidate=r;query.value=r.address;if(!label.value.trim())label.value=r.address;draw();results.replaceChildren()},'primary')));if(!list.length)results.append(paragraph('Nessun risultato. Specifica il nome completo, città e paese.'))}catch(e){results.replaceChildren(paragraph(e.message))}finally{find.disabled=false}},'primary');
  const commit=btn('Salva luogo',async()=>{if(commit.disabled)return;if(!label.value.trim())return msg('Inserire il nome del luogo',true);commit.disabled=true;try{const next={id:loc.id,role:role.value,label:label.value.trim(),code:code.value,time:when.value,address:query.value.trim(),notes:notes.value};if(candidate)Object.assign(next,{lat:candidate.lat,lon:candidate.lon,map:candidate.map,source:candidate.source});await onSave(next);back.remove()}catch(e){report(e);commit.disabled=false}},'primary');
  box.append(paragraph('Ruoli suggeriti: '+roles.join(' · ')+'. Ogni luogo ha coordinate indipendenti. Il testo originale della prenotazione non viene modificato.'),field('Ruolo',role),field('Nome',label),field('Codice',code),field('Data / ora',when),field('Indirizzo da cercare',query),toolbar(find,btn('Servizi Viaggi',servicesEditor,'small')),results,chosen,field('Note',notes),toolbar(commit,btn('Annulla',()=>back.remove(),'small')));
 }
 function geoEditor(b,index){
  const {box,back}=modal('Luoghi della prenotazione');back.setAttribute('data-personal-modal','');
  const roles=bookingTemplate(b).roles.length?bookingTemplate(b).roles:['Tappa'],draft=clone(b.locations||[]);
  const list=el('div');const repaint=()=>{list.replaceChildren();for(const [i,p] of draft.entries())list.append(card(p.role+' · '+p.label,locationLine(p),toolbar(btn('Modifica',()=>placeEditor(p,roles,async v=>{draft[i]=v;repaint()}),'small'),btn('↑',()=>{if(i>0){[draft[i-1],draft[i]]=[draft[i],draft[i-1]];repaint()}},'small'),btn('↓',()=>{if(i<draft.length-1){[draft[i+1],draft[i]]=[draft[i],draft[i+1]];repaint()}},'small'),btn('Rimuovi',()=>{draft.splice(i,1);repaint()},'small'))));};
  box.append(paragraph('Dati precedenti conservati: '+(b.place||'nessun luogo originale')),paragraph('Aggiungi partenza, scali, arrivo, ritiro e riconsegna o qualsiasi altro luogo. Salva l’elenco solo dopo averlo controllato.'),list,toolbar(...roles.map(r=>btn('+ '+r,()=>placeEditor({role:r},roles,async v=>{draft.push(v);repaint()}),'small')),btn('+ Luogo libero',()=>placeEditor({},roles,async v=>{draft.push(v);repaint()}),'small')));
  if(b.place&&(!draft.length))box.append(btn('Riprendi luogo originale',()=>placeEditor({role:roles[0],label:b.place,address:b.place,...(typeof b.latitude==='number'&&typeof b.longitude==='number'?{lat:b.latitude,lon:b.longitude,map:b.map,source:b.geo_source}:{})},roles,async v=>{draft.push(v);repaint()}),'small'));
  const commit=btn('Salva tutti i luoghi',async()=>{if(commit.disabled)return;commit.disabled=true;try{await save(t=>{t.manifest.bookings[index].locations=draft});back.remove()}catch(e){report(e);commit.disabled=false}},'primary');box.append(commit);repaint();
 }
 function routeEditor(d){
  const {box,back}=modal('Percorso · '+dayFmt(d.date));back.setAttribute('data-personal-modal','');
  const points=clone(d.route_points||[]),mode=select('mode',[['drive','Auto'],['walk','A piedi'],['bicycle','Bicicletta']],d.route_mode||'drive');
  const results=el('div'),list=el('div');
  const candidates=trip.manifest.bookings.flatMap(b=>(b.locations||[]).map(l=>({b,l})));
  const pick=select('location',[['','Seleziona un luogo già salvato'],...candidates.map(({b,l},i)=>[String(i),b.title+' · '+l.label])],'');
  const refresh=()=>{list.replaceChildren();for(const [i,p] of points.entries())list.append(card((i+1)+'. '+(resolveRoadPoint(p)?.label||p.label),resolveRoadPoint(p)?locationLine(resolveRoadPoint(p)):paragraph('Luogo collegato non disponibile'),toolbar(btn('Modifica',()=>{if(p.booking_id){const index=trip.manifest.bookings.findIndex(b=>b.id===p.booking_id);if(index>=0){msg('Modifica il luogo da Tutti i luoghi del viaggio.');return}}placeEditor(p,['Tappa'],async v=>{points[i]={...v,reached:p.reached||false};nextDoDirtyModals.add(back);refresh()})},'small'),btn('↑',()=>{if(i>0){[points[i-1],points[i]]=[points[i],points[i-1]];nextDoDirtyModals.add(back);refresh()}},'small'),btn('↓',()=>{if(i<points.length-1){[points[i+1],points[i]]=[points[i],points[i+1]];nextDoDirtyModals.add(back);refresh()}},'small'),btn('Rimuovi',()=>{points.splice(i,1);nextDoDirtyModals.add(back);refresh()},'small'))));};
  box.append(paragraph('Organizza le tappe nell’ordine che preferisci. I luoghi collegati seguono gli aggiornamenti della prenotazione; le tappe libere restano indipendenti. Calcola i tempi solo per tragitti terrestri compatibili.'),field('Modalità',mode),list,toolbar(pick,btn('Aggiungi luogo',()=>{if(pick.value==='')return;const {b,l}=candidates[Number(pick.value)];points.push({...clone(l),id:'loc-'+uid(),booking_id:b.id,location_id:l.id});nextDoDirtyModals.add(back);refresh()},'small')),btn('+ Nuova tappa',()=>placeEditor({role:'Tappa'},['Tappa'],async v=>{points.push(v);nextDoDirtyModals.add(back);refresh()}),'small'),btn('Salva percorso',async()=>{if(busy)return;busy=true;const restore=freezeTripEditor(box,back);try{await save(t=>{const day=t.manifest.days.find(x=>x.date===d.date);day.route_points=points;day.route_mode=mode.value});back.remove()}catch(e){report(e)}finally{busy=false;restore()}},'primary'));refresh();
 }
 function routeCard(d){
  const points=(d.route_points||[]).map(resolveRoadPoint),out=el('div'),mode=d.route_mode||'drive',names={drive:'Auto',walk:'A piedi',bicycle:'Bicicletta'};
  const labelTime=s=>Math.round(s/60)+' min',labelDist=m=>(m/1000).toLocaleString('it-IT',{maximumFractionDigits:1})+' km';
  const calculate=btn('Calcola distanza e tempi',async()=>{if(calculate.disabled)return;calculate.disabled=true;out.replaceChildren(paragraph('Calcolo percorso…'));try{const r=await api(tripURL()+'/route',{method:'POST',body:JSON.stringify({date:d.date})});if(!out.isConnected)return;out.replaceChildren(node('h2','',labelDist(r.distance_m)+' · '+labelTime(r.duration_s)),paragraph('Stima '+names[mode]+' · '+r.source+' · non comprende soste o traffico in tempo reale.'),...r.legs.map((l,i)=>paragraph(points[i].label+' → '+points[i+1].label+': '+labelDist(l.distance_m)+' · '+labelTime(l.duration_s))))}catch(e){out.replaceChildren(paragraph(e.message))}finally{calculate.disabled=false}},'primary');
  calculate.disabled=points.length<2||points.length>15||points.some(p=>!located(p));
  return card('Percorso terrestre',paragraph(names[mode]+' · '+points.length+' tappe · Calcolare solo per spostamenti terrestri compatibili.'),toolbar(btn('Organizza percorso',()=>routeEditor(d),'small'),calculate),paragraph(calculate.disabled?'Per il calcolo occorrono da 2 a 15 tappe con coordinate confermate.':''),out);
 }
 function aiEditor(){
  const {box,back}=modal('Acquisisci prenotazione con AI');back.setAttribute('data-personal-modal','');
  const docs=allDocs(trip.manifest),pick=select('doc',[['','Nessun PDF / testo incollato'],...[...docs].map(([name,title])=>[name,title])]);const text=el('textarea',{class:'field',rows:'9',placeholder:'Incolla il testo della conferma o ricevuta…'});const target=tripURL(),token=generation;
  box.append(paragraph('Carica prima un PDF in Documenti oppure incolla una conferma. L’estrazione PDF è locale. Prima dell’invio a GroqCloud elimina dati non necessari, numeri di carte, passaporti e credenziali.'),field('Documento',pick),btn('Estrai testo dal PDF',async()=>{if(!pick.value)return;try{const r=await api(target+'/documents/'+encodeURIComponent(pick.value)+'/text');text.value=r.text}catch(e){report(e)}},'small'),field('Testo da inviare all’AI (modificabile)',text),btn('Analizza con GroqCloud',async()=>{if(!text.value.trim()||!confirm('Inviare a GroqCloud il testo visibile? Nessun dato sarà salvato automaticamente.'))return;try{const source=pick.value;const b=await api(path+'/analyze-booking',{method:'POST',body:JSON.stringify({text:text.value})});if(token!==generation)return;back.remove();bookingEdit({...b,doc:source,status:b.status||'Da verificare'},-1);msg('Controlla e conferma tutti i campi proposti')}catch(e){report(e)}},'primary'));
 }
 function budgetEditor(){
  editor('Budget del viaggio',fieldlist(trip.manifest.budget||{currency:'EUR'},[['amount','Budget complessivo'],['currency','Valuta ISO (EUR, USD…)']]),v=>save(t=>{t.manifest.budget={amount:v.amount.trim().replace(',','.'),currency:v.currency.trim().toUpperCase()}}))
 }
 function expenseEditor(e={},index=-1){
  const m=trip.manifest,docChoices=[['','Nessun PDF'],...[...allDocs(m)].map(([k,v])=>[k,v])],bookingChoices=[['','Nessuna prenotazione'],...m.bookings.map(b=>[b.id,b.title])];
  const initial={currency:m.budget?.currency||'EUR',status:'Da verificare',...e};initial.status=initial.status||'Da verificare';
  editor('Ricevuta / spesa',fieldlist(initial,[['title','Descrizione'],['date','Data','date'],['amount','Importo originale'],['currency','Valuta ISO (EUR, USD…)'],['status','Stato',[['Da verificare','Da verificare'],['Pagata','Pagata'],['Da sostenere','Da sostenere']]],['category','Categoria'],['base_amount','Controvalore manuale (facoltativo)'],['base_currency','Valuta del controvalore (es. EUR)'],['booking_id','Prenotazione',bookingChoices],['doc','Ricevuta in archivio',docChoices],['notes','Note','textarea']]),v=>save(t=>{for(const k of ['currency','base_currency'])v[k]=v[k].trim().toUpperCase();for(const k of ['amount','base_amount'])v[k]=v[k].trim().replace(',','.');const arr=t.manifest.expenses||(t.manifest.expenses=[]);if(index<0)arr.push(v);else {const previous=arr[index];arr[index]={...previous,...v};if(['amount','currency','base_amount','base_currency'].some(k=>String(previous[k]??'')!==String(v[k]??''))){delete arr[index].fx_date;delete arr[index].fx_source}}}))
 }
 async function deleteExpense(index){
  if(!confirm('Eliminare questa spesa? La ricevuta resta nell’archivio documenti.'))return;
  try{await api(tripURL()+'/expenses/delete',{method:'POST',body:JSON.stringify({revision:trip.revision,index})});await reloadView()}catch(e){report(e)}
 }
 async function convertExpenses(){
  const m=trip.manifest,b=m.budget;if(!b)return;
  const token=generation,id=m.trip.id,revision=trip.revision;
  try{
   const quote=await api(path+'/exchange-rates');
   if(token!==generation||trip?.manifest.trip.id!==id||trip.revision!==revision)return;
   const pending=(m.expenses||[]).filter(e=>e.currency!==b.currency&&(e.base_amount===undefined||e.base_amount==='')&&quote.rates[e.currency]&&quote.rates[b.currency]);
   if(!pending.length)return msg('Nessuna spesa convertibile senza controvalore.');
   if(!confirm('Applicare il cambio indicativo BCE del '+dayFmt(quote.date)+' a '+pending.length+' spese senza controvalore? Non include commissioni bancarie.'))return;
   const result=await api(tripURL()+'/expenses/convert',{method:'POST',body:JSON.stringify({revision})});
   if(token===generation&&trip?.manifest.trip.id===id){await reloadView();msg(result.converted+' spese convertite · BCE '+dayFmt(result.date))}
  }catch(e){report(e)}
 }
 function budgetCards(m){
  const expenses=m.expenses||[],b=m.budget,totals=new Map(),paid=new Map(),planned=new Map(),uncertain=new Map();
  const cents=v=>Math.round(Number(v)*100),fmt=(c,v)=>c+' '+(v/100).toFixed(2),add=(map,k,v)=>map.set(k,(map.get(k)||0)+v);
  let committed=0,missing=0;const categories=new Map();
  for(const e of expenses){
   const value=cents(e.amount),status=e.status||'Da verificare';
   add(totals,e.currency,value);add(status==='Pagata'?paid:status==='Da sostenere'?planned:uncertain,e.currency,value);
   if(b){let converted=null;if(e.currency===b.currency)converted=value;else if(e.base_currency===b.currency&&e.base_amount!==undefined&&e.base_amount!=='')converted=cents(e.base_amount);if(converted===null)missing++;else{committed+=converted;add(categories,e.category||'Altro',converted)}}
  }
  const lines=map=>[...map].map(([k,v])=>fmt(k,v)).join(' · ')||'—';
  return [card('Budget complessivo',paragraph(b?fmt(b.currency,cents(b.amount)):'Budget non impostato'),...(b?[paragraph('Spese e impegni conteggiati: '+fmt(b.currency,committed)),paragraph('Residuo'+(missing?' parziale':'')+': '+fmt(b.currency,cents(b.amount)-committed)),...(committed>cents(b.amount)?[paragraph('ATTENZIONE: budget superato')]:[]),...(missing?[paragraph(missing+' spese senza controvalore nella valuta del budget, escluse dal calcolo.')]:[])]:[]),btn('Imposta / modifica budget',budgetEditor,'primary'),...(b?[btn('Completa cambi mancanti (BCE)',convertExpenses,'small')]:[])),card('Spese e impegni per valuta',paragraph('Totale: '+lines(totals)),paragraph('Pagate: '+lines(paid)),paragraph('Da sostenere: '+lines(planned)),paragraph('Da verificare: '+lines(uncertain)),paragraph('Le spese sono registrate una sola volta; i prezzi delle prenotazioni non vengono sommati automaticamente.'),btn('+ Ricevuta / spesa',()=>expenseEditor(),'primary'),btn('Spesa rapida pagata',()=>expenseEditor({status:'Pagata',date:new Date().toLocaleDateString('sv-SE')}),'small')),...(b&&categories.size?[card('Ripartizione per categoria'+(missing?' (parziale)':''),...[...categories].sort((a,b)=>b[1]-a[1]).map(([label,value])=>el('div',{class:'travel-mini'},[paragraph(label+' · '+fmt(b.currency,value)),el('progress',{value:String(value),max:String(Math.max(committed,1)),style:'width:100%'})])) )]:[])];
 }
 function timelineView(root,tr){
  const token=generation,url=path+'/trips/'+encodeURIComponent(tr.id)+'/timeline';
  const host=el('div'),out=el('div'),day=input('timeline-day','','','date');
  let data=null;
  const active=()=>token===generation&&host.isConnected;
  const format=t=>t.slice(0,16).replace('T',' ');
  function draw(){
   out.replaceChildren();if(!data)out.append(paragraph('Nessuna cronologia importata. Sono visibili le tappe previste.'));
   const d=day.value,match=t=>!d||t.slice(0,10)===d;
   const visits=(data?.visits||[]).filter(v=>match(v.startTime)),acts=(data?.activities||[]).filter(a=>match(a.startTime));
   const paths=(data?.paths||[]).flatMap(p=>{const groups=[];let g=[];for(const x of p){if(match(x.time))g.push(x);else if(g.length){groups.push(g);g=[]}}if(g.length)groups.push(g);return groups});
   const plans=trip.manifest.days.filter(v=>!d||v.date===d).map(v=>(v.route_points||[]).map(resolveRoadPoint).filter(located)).filter(p=>p.length);
   const pts=paths.flat().concat(visits.map(v=>v.location),acts.flatMap(a=>[a.first,a.last]),plans.flat());
   const known=acts.filter(a=>a.distanceMeters!=null),minutes=Math.round(acts.reduce((s,a)=>s+Math.max(0,Date.parse(a.endTime)-Date.parse(a.startTime)),0)/60000);
   out.append(card('Riepilogo',paragraph((data?data.from+' — '+data.to+' · ':'')+visits.length+' visite · '+acts.length+' spostamenti · '+plans.flat().length+' tappe geolocalizzate previste'),paragraph((known.length?(known.reduce((s,a)=>s+a.distanceMeters,0)/1000).toLocaleString('it-IT',{maximumFractionDigits:1})+' km registrati':'Distanza non disponibile')+' · '+minutes+' min negli spostamenti registrati. Orari originali locali; gli eventi sono attribuiti alla data di inizio.')));
   if(pts.length){
    const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg');svg.setAttribute('viewBox','0 0 768 768');svg.setAttribute('width','100%');svg.style.background='#162c3f';svg.style.touchAction='none';
    const merc=p=>{const lat=Math.max(-85.05112878,Math.min(85.05112878,p.lat))*Math.PI/180;return [(p.lon+180)/360,(1-Math.asinh(Math.tan(lat))/Math.PI)/2]};
    const anchor=merc(pts[0])[0],xy=p=>{const [x,y]=merc(p);return [anchor+((x-anchor+1.5)%1)-.5,y]};
    let minX=Infinity,maxX=-Infinity,minY=Infinity,maxY=-Infinity;
    for(const p of pts){const [x,y]=xy(p);minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y)}
    const z=Math.max(0,Math.min(18,Math.floor(Math.log2(1/Math.max(1e-9,maxX-minX,maxY-minY))))),n=2**z,cx=Math.floor((minX+maxX)/2*n),cy=Math.max(0,Math.min(n-1,Math.floor((minY+maxY)/2*n)));
    const project=p=>{const [x,y]=xy(p);return [(x*n-cx+1)*256,(y*n-cy+1)*256]};
    const make=(tag,attrs)=>{const n=document.createElementNS(ns,tag);Object.entries(attrs).forEach(([k,v])=>n.setAttribute(k,v));svg.append(n);return n};
    const bg=make('image',{x:0,y:0,width:768,height:768});
    for(const p of plans){const coords=p.map(project);if(coords.length>1)make('polyline',{points:coords.map(a=>a.join(',')).join(' '),fill:'none',stroke:'#008b88','stroke-width':3,'stroke-dasharray':'7 5','vector-effect':'non-scaling-stroke'});for(const [x,y] of coords)make('circle',{cx:x,cy:y,r:5,fill:'#008b88',stroke:'white'})}
    for(const p of paths){const coords=p.map(project);if(coords.length>1)make('polyline',{points:coords.map(a=>a.join(',')).join(' '),fill:'none',stroke:'#e58617','stroke-width':2,'vector-effect':'non-scaling-stroke'});else make('circle',{cx:coords[0][0],cy:coords[0][1],r:3,fill:'#e58617'})}
    for(const v of visits){const [x,y]=project(v.location);make('circle',{cx:x,cy:y,r:5,fill:'#ffd49a'})}
    for(const a of acts){for(const p of [a.first,a.last]){const [x,y]=project(p);make('circle',{cx:x,cy:y,r:3,fill:'#a5b4fc'})}}
    let x=0,y=0,w=768,h=768,drag=null;const refresh=()=>svg.setAttribute('viewBox',[x,y,w,h].join(' '));
    const zoom=f=>{if(w*f<30||w*f>3200)return;x+=w*(1-f)/2;y+=h*(1-f)/2;w*=f;h*=f;refresh()};
    svg.addEventListener('pointerdown',e=>{drag=[e.clientX,e.clientY,x,y];svg.setPointerCapture(e.pointerId)});
    svg.addEventListener('pointermove',e=>{if(!drag)return;const r=svg.getBoundingClientRect();x=drag[2]-(e.clientX-drag[0])*w/r.width;y=drag[3]-(e.clientY-drag[1])*h/r.height;refresh()});
    for(const e of ['pointerup','pointercancel','lostpointercapture'])svg.addEventListener(e,()=>drag=null);
    const status=paragraph('Sfondo non caricato. Nessuna richiesta esterna.');
    const mapBtn=btn('Carica cartografia Geoapify',()=>{
     if(!confirm('Caricare la mappa dell’area? Geoapify riceverà gli indici delle tessere, non le visite o il tracciato.'))return;
     mapBtn.disabled=true;status.textContent='Caricamento cartografia…';
     bg.addEventListener('load',()=>{status.textContent='Geoapify · © OpenMapTiles · © OpenStreetMap contributors';mapBtn.disabled=false},{once:true});
     bg.addEventListener('error',()=>{status.textContent='Cartografia non disponibile. Verifica la chiave Geoapify.';mapBtn.disabled=false},{once:true});
     bg.setAttribute('href','api/personal/trips/'+encodeURIComponent(tr.id)+'/timeline/map/'+z+'/'+((cx%n+n)%n)+'/'+cy);
    },'small');
    out.append(card('Previsto / effettivo',toolbar(btn('+ Zoom',()=>zoom(.7),'small'),btn('− Zoom',()=>zoom(1/.7),'small'),btn('Centra',()=>{x=0;y=0;w=768;h=768;refresh()},'small'),mapBtn),svg,status,paragraph('Verde tratteggiato: collegamento schematico delle tappe previste, non percorso stradale. Arancione: percorso registrato; giallo: visite; lilla: estremi. Nessuna ricostruzione dei tratti mancanti.')));
   }
   const events=[...visits.map(v=>({v,kind:'Visita'})),...acts.map(v=>({v,kind:'Spostamento'}))].sort((a,b)=>Date.parse(a.v.startTime)-Date.parse(b.v.startTime));
   const labels={WALKING:'A piedi',IN_PASSENGER_VEHICLE:'In auto',IN_VEHICLE:'Veicolo',CYCLING:'Bicicletta',FLYING:'Volo',IN_BUS:'Autobus',IN_TRAIN:'Treno'};
   for(const {v,kind} of events.slice(0,500))out.append(card(kind+(v.mode?' · '+(labels[v.mode]||v.mode):''),paragraph(format(v.startTime)+' — '+format(v.endTime)),paragraph(v.location?v.location.lat+', '+v.location.lon:v.distanceMeters!=null?(v.distanceMeters/1000).toFixed(1)+' km':'Distanza non disponibile')));
   if(events.length>500)out.append(paragraph('Mostrati i primi 500 eventi: filtra per giornata.'));
   const planned=trip.manifest.days.find(x=>x.date===d);
   if(planned)out.append(card('Diario della giornata',spotPhoto(trip.manifest.travel_photos?.['day:'+d]),paragraph(trip.state.notes[d]||'Nessuna annotazione'),btn('Apri giornata e modifica note / foto',()=>{selected=d;switchTab('giornata')},'small')));
  }
  const loadDiary=async()=>{try{const r=await api(url);if(active()){data=r.data;draw()}}catch(e){if(active())report(e)}};
  host.append(card('Diario di bordo',paragraph('Solo il periodo confermato. Cartografia esterna facoltativa. Il backup con diario contiene posizioni private.'),field('Giornata (vuoto = tutte)',day),toolbar(btn('Aggiorna',loadDiary,'primary'),btn('Esporta ZIP con diario',()=>{if(confirm('Il file conterrà la cronologia delle posizioni. Conservarlo in modo sicuro. Continuare?')){const a=el('a',{href:'api/personal/trips/'+encodeURIComponent(tr.id)+'/export?include_timeline=true',download:''});host.append(a);a.click();a.remove()}},'small'),btn('Cancella cronologia',async()=>{if(!confirm('Eliminare la cronologia importata di questo viaggio?'))return;try{await api(url+'/clear',{method:'POST'});if(active())loadDiary()}catch(e){report(e)}},'small'))),out);
  day.addEventListener('change',draw);root.append(host);loadDiary();
 }
 function tripCountdown(m){
  const values=(m.bookings||[]).filter(b=>bookingKind(b)==='flight').flatMap(b=>[...(b.lines||[]),...(b.fields||[])].filter(p=>Array.isArray(p)&&/^(data e ora di partenza|data e ora partenza|departure datetime|partenza programmata)$/i.test(String(p[0]).trim())).map(p=>String(p[1]).trim()));
  const timestamps=[...new Set(values.filter(v=>v.slice(0,10)===m.trip.start&&/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:Z|[+-]\d{2}:\d{2})$/.test(v)&&Number.isFinite(Date.parse(v))).map(v=>Date.parse(v)))].sort((a,b)=>a-b);
  const target=timestamps.length===1?timestamps[0]:null;
  const container=el('div',{class:'elegance-extra countdown-strip'});
  function tick(){
   if(!container.isConnected||!unlocked||S.view!=='personal')return;
   const today=localDay(),days=Math.round((Date.parse(m.trip.start+'T12:00:00Z')-Date.parse(today+'T12:00:00Z'))/86400000);
   const minutes=target==null?null:Math.max(0,Math.ceil((target-Date.now())/60000));
   if(target!==null&&minutes>0){container.replaceChildren(...[[Math.floor(minutes/1440),'giorni'],[Math.floor(minutes%1440/60),'ore'],[minutes%60,'min']].map(([n,l])=>el('div',{},[node('strong','',String(n)),node('span','',l)])),node('span','countdown-note','Orario da prenotazione con fuso esplicito'))}
   else if(days>0){container.replaceChildren(el('div',{},[node('strong','',String(days)),node('span','','giorni')]),node('span','countdown-note','Alla data di partenza · orario non verificato'))}
   else container.replaceChildren(node('strong','',today>m.trip.end?'Viaggio concluso':today===m.trip.start?'Giorno della partenza':'In viaggio'));
   if(target!==null&&minutes>0)setTimeout(tick,60000);
  }
  requestAnimationFrame(tick);return container;
 }
 function budgetSummary(m){
  const b=m.budget;
  if(!b||!Number.isFinite(Number(b.amount))||Number(b.amount)<=0)return card('Budget e spese',paragraph('Budget non impostato'),btn('Apri budget',()=>switchTab('spese'),'primary'));
  const limit=Math.round(Number(b.amount)*100);let used=0,missing=0;
  for(const e of m.expenses||[]){
   const v=e.currency===b.currency?e.amount:e.base_currency===b.currency?e.base_amount:null;
   if(v==null||v===''||!Number.isFinite(Number(v)))missing++;else used+=Math.round(Number(v)*100);
  }
  const percent=Math.max(0,Math.round(used/limit*100)),money=v=>b.currency+' '+(v/100).toLocaleString('it-IT',{minimumFractionDigits:2,maximumFractionDigits:2});
  const ring=el('div',{class:'elegance-ring'+(used>limit?' over':'') ,style:'--percent:'+Math.min(100,percent)+'%',role:'img','aria-label':percent+'% del budget impegnato'},[node('strong','',percent+'%')]);
  return card('Budget e spese',el('div',{class:'elegance-budget'},[ring,el('div',{},[paragraph('Budget: '+money(limit)),node('strong','',(missing?'Residuo parziale: ':'Residuo: ')+money(limit-used)),paragraph('Impegni registrati: '+money(used))])]),...(missing?[paragraph(missing+' spese senza cambio: escluse dal calcolo.')]:[]),...(used>limit?[paragraph('Budget superato.')]:[]),btn('Apri budget',()=>switchTab('spese'),'primary'));
 }
 function plannedTimeline(m){
  const today=localDay(),entries=m.days.slice().sort((a,b)=>a.date.localeCompare(b.date));
  const upcoming=entries.filter(d=>d.date>=today),visible=(upcoming.length?upcoming:entries).slice(0,5);
  return card('Timeline del viaggio',...(visible.length?visible.map(d=>el('button',{class:'elegance-timeline-row',type:'button',onclick:()=>{selected=d.date;switchTab('giornata')}},[node('span','timeline-date',dayFmt(d.date)),el('div',{},[node('strong','',[d.place,d.headline].filter(Boolean).join(' · ')||'Programma da definire'),...bookingDayEntries(m,d).map(({booking:b,actions})=>node('p','sub',[actions.join(' / '),b.title].filter(Boolean).join(' · ')))]),ico('chevron')])):[paragraph('Itinerario non ancora definito.')]),btn('Tutte le giornate',()=>switchTab('giornata'),'small'),btn('Tutte le prenotazioni',()=>switchTab('prenotazioni'),'small'));
 }
 function weatherCard(m){
  const token=generation,id=m.trip.id;
  const raw=m.days.find(d=>d.date>=localDay()&&d.place)?.place||m.days.find(d=>d.place)?.place||'';
  const destination=String(raw).split(/\s*(?:→|->|➝|⇒|⟶)\s*/).pop().trim().slice(0,120);
  const preferenceURL=path+'/trips/'+encodeURIComponent(id)+'/weather-preference';
  const query=input('weather-city','Città di destinazione',destination);query.maxLength=120;
  const results=el('div',{class:'weather-results'}),out=el('div',{class:'weather-output'}),saved=el('div',{class:'weather-saved'});
  const searchPanel=el('details',{class:'weather-search-panel'},[node('summary','','Impostazioni meteo'),saved,paragraph('Solo il nome cercato e le coordinate arrotondate vengono inviati a Open-Meteo.'),field('Località',query),btn('Cerca località',find,'small'),results]);
  const active=()=>token===generation&&trip?.manifest.trip.id===id&&host.isConnected;
  let request=0,current=null;
  const value=(n,unit)=>typeof n==='number'&&Number.isFinite(n)?Math.round(n)+unit:'—';
  const icons={sun:'☀️',moon:'🌙','cloud-sun':'⛅','cloud-moon':'☁️',cloud:'☁️',fog:'🌫️',drizzle:'🌦️',rain:'🌧️',snow:'❄️',storm:'⛈️',unknown:'—'};
  function symbol(kind){return el('span',{class:'weather-symbol','aria-hidden':'true',text:icons[kind]||icons.unknown})}
  const refreshButton=el('button',{type:'button',class:'btn weather-icon-button','aria-label':'Aggiorna meteo',title:'Aggiorna meteo',onclick:()=>current&&forecast(current)},[ico('refresh')]);refreshButton.hidden=true;
  const settingsButton=el('button',{type:'button',class:'btn weather-icon-button','aria-label':'Impostazioni meteo',title:'Impostazioni meteo','aria-expanded':'false',onclick:()=>{searchPanel.open=!searchPanel.open}},[ico('settings')]);
  const disableButton=btn('Disattiva meteo',clear,'small');disableButton.hidden=true;
  searchPanel.append(disableButton);
  searchPanel.firstElementChild.hidden=true;
  searchPanel.addEventListener('toggle',()=>settingsButton.setAttribute('aria-expanded',String(searchPanel.open)));
  const detailPanel=el('details',{class:'weather-full'});
  const controls=el('div',{class:'weather-compact-controls'},[detailPanel,refreshButton,settingsButton]);
  const host=card('Meteo a destinazione',out,controls,searchPanel,el('a',{href:'https://open-meteo.com/',target:'_blank',rel:'noopener noreferrer',class:'weather-credit',text:'Open-Meteo · CC BY 4.0'}));
  host.classList.add('weather-widget');
  function setPreferences(p){
   current=p.selected||null;refreshButton.hidden=!current;disableButton.hidden=!current;detailPanel.hidden=true;
   saved.replaceChildren(...(p.places||[]).filter(x=>!current||x.latitude!==current.latitude||x.longitude!==current.longitude).map(x=>btn(x.label.split(',')[0],()=>selectPlace(x),'small')));
   searchPanel.open=!current;
  }
  async function find(){
   detailPanel.hidden=true;
   const serial=++request;results.replaceChildren();out.replaceChildren(paragraph('Ricerca località…'));
   try{
    const r=await api(path+'/weather/search',{method:'POST',body:JSON.stringify({query:query.value.trim()})});
    if(!active()||serial!==request)return;
    const places=r.places||[];
    if(places.length===1){await selectPlace(places[0]);return}
    out.replaceChildren(paragraph(places.length?'Conferma la città corretta una sola volta.':'Nessuna località trovata.'));
    for(const place of places)results.append(btn(place.label,()=>selectPlace(place),'small'));
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Ricerca non disponibile'))}
  }
  async function selectPlace(place){
   const serial=++request;out.replaceChildren(paragraph('Salvataggio località…'));
   try{
    const p=await api(preferenceURL,{method:'POST',body:JSON.stringify(place)});
    if(!active()||serial!==request)return;
    setPreferences(p);results.replaceChildren();await forecast(p.selected);
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Località non salvata'))}
  }
  async function clear(){
   const serial=++request;
   try{
    const p=await api(preferenceURL,{method:'POST',body:JSON.stringify({clear:true})});
    if(!active()||serial!==request)return;
    setPreferences(p);results.replaceChildren();out.replaceChildren(paragraph('Seleziona la destinazione per attivare il meteo.'));
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Impossibile disattivare'))}
  }
  async function forecast(place){
   if(!place)return;
   detailPanel.hidden=true;detailPanel.open=false;
   const serial=++request;out.replaceChildren(paragraph('Aggiornamento previsioni…'));
   try{
    const r=await api(path+'/weather/forecast',{method:'POST',body:JSON.stringify({latitude:place.latitude,longitude:place.longitude})});
    if(!active()||serial!==request)return;
    const days=(r.days||[]).filter(d=>d.date>=m.trip.start&&d.date<=m.trip.end);
    const currentInfo=r.current||{};
    out.replaceChildren(el('div',{class:'weather-current'},[symbol(currentInfo.icon),el('div',{class:'weather-place'},[node('strong','',place.label),node('span','weather-condition',currentInfo.condition||'')]),node('strong','weather-temperature',value(currentInfo.temperature,'°C'))]));
    const allDays=(r.days||[]);
    const shown=days.length?days:allDays;
    if(!days.length)out.append(node('p','weather-notice','Date del viaggio fuori dalla previsione disponibile; prossimi giorni nella località.'));
    if(shown.length)out.append(el('div',{class:'weather-compact-days'},shown.slice(0,5).map(d=>el('div',{class:'weather-compact-day',title:d.condition||'', 'aria-label':dayFmt(d.date)+' · '+d.condition+' · '+value(d.min,'°')+' / '+value(d.max,'°')},[node('span','weather-date',dayFmt(d.date)),symbol(d.icon),node('strong','weather-range',value(d.min,'°')+'/'+value(d.max,'°'))]))));
    detailPanel.replaceChildren(node('summary','','Previsioni complete'),el('div',{class:'weather-full-content'},[paragraph(place.label),paragraph('Condizioni attuali: '+(currentInfo.condition||'')+' · '+(currentInfo.time||'').replace('T',' ')+' (ora locale)'),paragraph('Aggiornato: '+fmt(r.updated_at)),el('div',{class:'weather-days'},shown.map(d=>el('div',{class:'weather-day'},[node('strong','',dayFmt(d.date)),symbol(d.icon),paragraph(d.condition),node('strong','',value(d.min,'°')+' / '+value(d.max,'°')),paragraph('Pioggia: '+value(d.rain,'%'))])))]));
    detailPanel.hidden=false;
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Previsioni non disponibili'),btn('Riprova',()=>forecast(place),'small'))}
  }
  detailPanel.hidden=true;
  out.append(paragraph('Caricamento località…'));
  requestAnimationFrame(async()=>{
   if(!active())return;
   const serial=++request;
   try{
    const p=await api(preferenceURL);
    if(!active()||serial!==request)return;
    setPreferences(p);
    if(current)await forecast(current);
    else out.replaceChildren(paragraph('Conferma la città una sola volta: poi il meteo si aggiornerà all’apertura del viaggio.'));
   }catch(e){if(active()&&serial===request){searchPanel.open=false;out.replaceChildren(paragraph(e.message||'Preferenze meteo non disponibili'))}}
  });
  return host;
 }
 function show(root){
  const m=trip.manifest,tr=m.trip,st=trip.state;
  const now=new Date(),today=now.getFullYear()+'-'+String(now.getMonth()+1).padStart(2,'0')+'-'+String(now.getDate()).padStart(2,'0'),delta=Math.round((new Date(tr.start+'T12:00:00')-new Date(today+'T12:00:00'))/86400000);
  const status=delta>0?delta+' giorni alla partenza':today<=tr.end?'In viaggio':'Viaggio concluso';
  const hero=el('section',{class:'travel-hero'+(m.cover?' has-photo':'')},[...(m.cover?[el('img',{class:'travel-cover',src:'data:image/jpeg;base64,'+m.cover.jpeg,alt:'Copertina del viaggio'})]:[]),el('div',{class:'travel-hero-inner'},[node('div','travel-kicker','IL TUO VIAGGIO'),node('h2','',tr.title),node('p','',tr.subtitle||''),el('div',{class:'travel-hero-meta'},[node('span','travel-status',status),node('span','',dayFmt(tr.start)+' — '+dayFmt(tr.end))]),toolbar(btn('Oggi / prossima giornata',()=>{selected=m.days.find(d=>d.date>=today)?.date||m.days[0]?.date;switchTab('giornata')},'primary'),btn('Cambia copertina',coverEditor,'small'))]),...(m.cover?[el('div',{class:'travel-credit'},[m.cover.credit||'',m.cover.license?' · '+m.cover.license:'',safeLink(m.cover.source,'Fonte')])]:[])]);
  root.append(hero,tripCountdown(m));
  const header=el('nav',{class:'travel-tabs'},[...[['panoramica','Panoramica'],['giornata','Roadmap'],['prenotazioni','Prenotazioni'],['guide','Guide'],['timeline','Diario di bordo'],['spese','Budget'],['documenti','Documenti']].map(([k,l])=>btn(l,()=>switchTab(k),tab===k?'primary':'small')),el('a',{class:'btn small',href:'api/personal/trips/'+encodeURIComponent(tr.id)+'/export',download:'',text:'Esporta ZIP'})]);
  root.append(header);
  if(tab==='panoramica'){
   const next=m.days.find(d=>d.date>=today)||m.days[0];
   const nextCard=()=>{const stop=(next?.route_points||[]).find(p=>!p.reached&&resolveRoadPoint(p));const loc=stop&&resolveRoadPoint(stop);return card('Prossima destinazione',paragraph(next?dayFmt(next.date)+' · '+[next.place,next.headline].filter(Boolean).join(' — '):'Da pianificare'),loc?locationLine(loc):paragraph(next?.description),btn('Apri Roadmap',()=>{selected=next?.date;switchTab('giornata')},'primary'))};
   const classicNext=nextCard();classicNext.classList.add('classic-weather-next');
   const eleganceNext=nextCard();eleganceNext.classList.add('elegance-extra');
   const budget=budgetSummary(m),timeline=plannedTimeline(m);budget.classList.add('elegance-extra');timeline.classList.add('elegance-extra');
   const widgets=el('div',{class:'travel-grid weather-overview-grid'},[el('div',{class:'weather-overview-left'},[budget,weatherCard(m)]),timeline,classicNext]);
   root.append(widgets);
   const policies=m.bookings.filter(b=>bookingKind(b)==='insurance'||((!b.kind||b.kind==='other')&&/assicurazion|polizza|insurance/i.test(String(b.type||''))));
   if(policies.length)root.append(el('section',{class:'travel-insurance-quick'},[el('span',{class:'travel-booking-icon'},[bookingIcon('shield')]),el('div',{class:'travel-template-copy'},[node('strong','','Assicurazione viaggio'),paragraph('Polizze e contatti di assistenza a portata di mano')]),...policies.map(b=>toolbar(...bookingDocs(b).map(a=>doc(a.file,a.label)),btn('Apri '+b.title,()=>{focusBooking=b.id;switchTab('prenotazioni')},'small')))]));
   const all=m.days.flatMap(d=>d.checks),checked=Object.values(st.checks).reduce((a,x)=>a+x.length,0);
   root.append(el('div',{class:'travel-metrics'},[[m.days.length,'Giornate','giornata'],[m.bookings.length,'Prenotazioni','prenotazioni'],[allDocs(m).size,'Documenti','documenti'],[checked+'/'+all.length,'Checklist','giornata']].map(([n,l,k])=>el('button',{class:'travel-metric',onclick:()=>switchTab(k)},[node('strong','',String(n)),node('span','',l)]))));
   root.append(el('div',{class:'travel-grid travel-overview-actions'},[eleganceNext,card('Organizza in pochi passaggi',paragraph('Parti da una conferma di prenotazione, da un PDF o da un testo.'),toolbar(btn('Acquisisci con AI',aiEditor,'primary'),btn('+ Prenotazione',()=>bookingEdit({},-1),'small')),btn('Aggiungi spesa',()=>expenseEditor(),'small')),card('Guide per il viaggio',...m.guides.slice(0,4).map(g=>el('div',{class:'travel-mini'},[node('strong','',g.title),doc(g.doc,'PDF')])),btn('Tutte le guide',()=>switchTab('guide'),'small')),card('Prenotazioni',...m.bookings.slice(0,4).map(b=>el('div',{class:'travel-mini'},[node('strong','',b.title),navLink(b)])),btn('Tutte le prenotazioni',()=>switchTab('prenotazioni'),'small'))]));
  }else if(tab==='timeline'){
   timelineView(root,tr);
  }else if(tab==='spese'){
   root.append(...budgetCards(m));const bookingCosts=bookingCostCard(m);if(bookingCosts)root.append(bookingCosts);
   for(const [i,e] of (m.expenses||[]).entries())root.append(card(e.title,paragraph([e.date?dayFmt(e.date):'',e.category,e.currency+' '+e.amount,e.status||'Da verificare',e.notes].filter(Boolean).join(' · ')),paragraph(m.bookings.find(b=>b.id===e.booking_id)?.title||''),paragraph(e.fx_source?e.fx_source+' · '+e.fx_date:''),toolbar(doc(e.doc),btn('Modifica',()=>expenseEditor(e,i),'small'),btn('Elimina',()=>deleteExpense(i),'small'))));
  }else if(tab==='prenotazioni'){
   root.append(toolbar(btn('+ Prenotazione',()=>bookingEdit({},-1),'primary'),btn('Acquisisci con AI',aiEditor,'primary'),btn('Gestisci tipologie',templateManager,'small')));
   for(const [i,b] of m.bookings.entries()){const item=card(b.title,spotPhoto(m.travel_photos?.['booking:'+b.id]),paragraph([b.type,b.date,b.status,b.ref,b.place,b.price].filter(Boolean).join(' · ')),lines(b.lines),lines(b.template_label?(b.fields||[]).filter(([,v])=>String(v).trim()):b.fields),...(b.locations||[]).map(locationLine),toolbar(...bookingDocs(b).map(a=>doc(a.file,a.label)),btn('Gestisci PDF ('+bookingDocs(b).length+')',()=>manageBookingDocs(b),'small'),navLink(b),safeLink(b.source,'Fonte'),safeLink(b.extraLink,b.extraLabel||'Link'),btn('Gestisci luoghi',()=>geoEditor(b,i),'small'),btn('Foto della tappa',()=>coverEditor('booking:'+b.id,b.place||b.title),'small'),btn('Modifica',()=>bookingEdit(b,i),'small')));if(bookingKind(b)==='flight')item.append(btn('Apri prenotazione · Stato volo',()=>flightDetail(b),'primary'));root.append(item);if(focusBooking===b.id){focusBooking='';requestAnimationFrame(()=>{if(item.isConnected)item.scrollIntoView({block:'start'})})}}
  }else if(tab==='guide'){
   root.append(toolbar(btn('+ Guida',()=>guideEdit({},-1),'primary')));
   for(const [i,g] of m.guides.entries())root.append(card(g.title,paragraph([g.category,g.severity,g.summary].filter(Boolean).join(' · ')),lines(g.items),toolbar(doc(g.doc),...(g.links||[]).map(l=>safeLink(l.url,l.label)),btn('Modifica',()=>guideEdit(g,i),'small'))));
  }else if(tab==='documenti'){
   const file=el('input',{type:'file',accept:'.pdf',class:'field'});
   root.append(card('Aggiungi PDF',toolbar(file,btn('Carica',async()=>{if(!file.files[0])return;const f=new FormData();f.append('file',file.files[0]);try{await api(path+'/trips/'+encodeURIComponent(tr.id)+'/documents',{method:'POST',body:f});await load(tr.id);tab='documenti';render(main)}catch(e){report(e)}},'primary'))));
   const docs=allDocs(m);
   for(const [name,title] of docs)root.append(card(title,paragraph(name),toolbar(doc(name),btn('Sostituisci PDF',()=>replaceDocument(name),'small'))));
  }else{
   const d=m.days.find(x=>x.date===selected)||m.days[0];if(!d)return;
   root.append(el('div',{class:'travel-days'},m.days.map(day=>btn(dayFmt(day.date),()=>{selected=day.date;render(main)},day.date===d.date?'primary':'small'))));
   root.append(card([d.date,d.place,d.headline].filter(Boolean).join(' · '),spotPhoto(m.travel_photos?.['day:'+d.date]),paragraph(d.description),toolbar(btn('Foto della giornata',()=>coverEditor('day:'+d.date,d.place||d.headline),'small'),btn('Modifica giornata',()=>dayEdit(d),'small'),btn('+ Evento',()=>eventEdit(d,{},-1),'primary'))));
   root.append(roadmapLocations(d),roadmapMap(d),routeCard(d),roadmapDirectory());const schedule=bookingSchedule(d);if(schedule)root.append(schedule);
   const timeline=el('div',{class:'travel-timeline'});root.append(timeline);
   for(const [i,e] of d.events.entries()){
    const b=m.bookings.find(x=>x.id===e.bid),g=m.guides.find(x=>x.id===e.gid);
    const docs=toolbar(...(b?bookingDocs(b).map(a=>doc(a.file,a.label)):[]),b&&safeLink(b.source,'Fonte'),b&&safeLink(b.extraLink,b.extraLabel||'Link'),g&&doc(g.doc,'PDF guida'),g&&btn('Guide',()=>{tab='guide';render(main)},'small'));
    const fold=docs.childElementCount?el('details',{class:'roadmap-documents'},[el('summary',{text:'Documenti e guide'}),docs]):null;
    timeline.append(card([e.time,b?.title||e.title].filter(Boolean).join(' · '),b?paragraph('Prenotazione collegata · '+(b.date||'')+' · '+(b.status||'')):null,paragraph([b&&e.title!==b.title?e.title:'',e.type,e.warning?'ATTENZIONE':'',e.details].filter(Boolean).join(' · ')),...(b?.locations||[]).map(locationLine),toolbar(b&&!(b.locations||[]).length?navLink(b):null,btn('Modifica',()=>eventEdit(d,e,i),'small')),fold))
   }
   const checks=card('Checklist');for(const [i,c] of d.checks.entries()){
    const cb=el('input',{type:'checkbox',checked:(st.checks[d.date]||[]).includes(i)});cb.addEventListener('change',()=>save(t=>{const a=new Set(t.state.checks[d.date]||[]);cb.checked?a.add(i):a.delete(i);t.state.checks[d.date]=[...a]}).catch(report));checks.append(el('label',{class:'rowtask'},[cb,c]))
   }
   checks.append(btn('+ Voce',()=>editor('Nuovo promemoria',[['text','Testo','']],v=>save(t=>t.manifest.days.find(x=>x.date===d.date).checks.push(v.text))),'small'));root.append(checks);
   const original=st.notes[d.date]||'',draft=dayNoteDrafts.get(d.date);
   const notes=el('textarea',{class:'field',rows:'5','data-nextdo-day-note':'',value:draft?.text??original});
   const hint=paragraph(draft?'Modifiche non salvate.':'');hint.setAttribute('aria-live','polite');
   notes.addEventListener('input',()=>{
    const base=dayNoteDrafts.get(d.date)?.base??original;
    if(notes.value===original)dayNoteDrafts.delete(d.date);else dayNoteDrafts.set(d.date,{text:notes.value,base});
    hint.textContent=dayNoteDrafts.has(d.date)?'Modifiche non salvate.':'';
   });
   const saveNote=btn('Salva note',async()=>{
    if(busy||!trip)return;
    const pending=dayNoteDrafts.get(d.date),text=notes.value;
    if(pending&&pending.base!==(trip.state.notes[d.date]||'')&&!confirm('La nota salvata è cambiata su un altro dispositivo. Sostituirla con la tua bozza?'))return;
    busy=true;notes.disabled=true;saveNote.disabled=true;
    try{await save(t=>{t.state.notes[d.date]=text},()=>dayNoteDrafts.delete(d.date))}catch(e){report(e)}finally{busy=false;notes.disabled=false;saveNote.disabled=false}
   },'primary');
   root.append(card('Note della giornata',notes,hint,saveNote));
  }
 }
 function goBack(){
  if(busy)return true;
  if(section!=='trips'){if(section!=='home'){section='home';render(main);return true}return false}
  if(trip&&tab!=='panoramica'){
   tab='panoramica';render(main);return true;
  }
  if(trip){if(canLeave()){trip=null;render(main)}return true}
  section='home';render(main);return true;
 }
 function openCreate(kind,day=''){
  if(kind==='note')day='';
  if(busy||S.view!=='personal'||!main?.isConnected)return;
  if(unlocked){editItem(kind,day?{due_at:day}:{},{stay:true});return}
  pendingCreate={kind,day};section='home';trip=null;render(main);
 }
 async function personalResults(query,alerts=false){
  if(busy||S.view!=='personal'||document.querySelector('.modalback'))return;
  if(!unlocked){msg('Sblocca prima l’Area Personale con il PIN.',true);return}
  const token=generation;
  const {box,back}=modal(alerts?'Avvisi · Area Personale':'Ricerca · Area Personale');back.setAttribute('data-personal-modal','');
  const results=el('div',{class:'search-results','aria-live':'polite'},[paragraph('Caricamento…')]);
  box.append(paragraph(alerts?'Impegni urgenti, da verificare o in scadenza nei prossimi 7 giorni. Non è lo storico delle notifiche push.':'Titolo e descrizione, anche degli impegni completati.'),results,btn('Chiudi',()=>back.remove(),'small'));
  try{
   const data=await api(path+'/items');if(token!==generation||!back.isConnected||!unlocked)return;
   const q=normalizedSearch(query);
   const matches=data.items.filter(x=>alerts?x.kind!=='note'&&x.status!=='done'&&(x.status==='review'||x.priority==='urgent'||(x.due_at&&x.due_at.slice(0,10)<=dayOffset(6))):normalizedSearch(x.title+' '+x.description).includes(q));
   results.replaceChildren(paragraph(matches.length+' risultati'));
   for(const x of matches)results.append(el('button',{type:'button',class:'personal-item-row',onclick:()=>{back.remove();editItem(x.kind,x,{stay:true})}},[node('strong','',x.title),node('span','sub',fmt(x.due_at)+' · '+({todo:'Da fare',review:'Da verificare',done:'Completato'}[x.status]||x.status))]));
  }catch(e){if(token===generation&&back.isConnected)results.replaceChildren(paragraph(e.message))}
 }
 return {render,lock,suspend,goBack,canLeave,openCreate,searchItems:q=>personalResults(q),showAlerts:()=>personalResults('',true),creationDay:()=>section==='home'&&unlocked?personalCalendarState?.day||'':'',isBusy:()=>busy};
})();
?'USD':raw==='€'?'EUR':raw;
  const amount=(match[2]||match[3]).replace(',','.');
  if(Number(amount)>10000000)return null;
  return {amount,currency,status:'Da verificare'};
 }
 function bookingCostCard(m){
  const candidates=bookingCostCandidates(m);
  if(!candidates.length)return null;
  return card('Importi delle prenotazioni da riconciliare',paragraph('Importi originali già registrati nella prenotazione; non sommati ai totali finché non collegati a una spesa, per evitare duplicazioni o cambi presunti.'),...candidates.map(b=>{
   const parsed=bookingPrice(b.price),unlinked=(m.expenses||[]).map((e,i)=>({e,i})).filter(({e})=>!e.booking_id);
   const item=card(b.title,paragraph(b.price),toolbar(btn('Apri prenotazione',()=>{focusBooking=b.id;switchTab('prenotazioni')},'small'),btn('Registra importo',()=>expenseEditor({title:b.title,category:b.type||'',booking_id:b.id,doc:b.doc||'',...(parsed||{amount:'',currency:''})}),'small')));
   if(unlinked.length){
    const pick=select('expense-index',[['','Collega una spesa già registrata'],...unlinked.map(({e,i})=>[String(i),[e.title,e.currency,e.amount].join(' · ')])],'');
    item.append(toolbar(pick,btn('Collega spesa',async()=>{if(busy||pick.value==='')return;if(!confirm('Associare la spesa esistente alla prenotazione senza modificare gli importi?'))return;busy=true;try{await save(t=>{const e=t.manifest.expenses[Number(pick.value)];if(e.booking_id)throw Error('Spesa già collegata');e.booking_id=b.id})}catch(e){report(e)}finally{busy=false}},'small')));
   }
   return item;
  }));
 }
 function roadmapLocations(d){
  const points=d.route_points||[],pending=points.find(p=>!p.reached&&resolveRoadPoint(p));
  const next=pending&&resolveRoadPoint(pending);
  const top=card('Prossima destinazione',next?node('h2','',next.label):paragraph(points.length?'Nessuna tappa disponibile da raggiungere.':'Organizza le tappe della giornata per avere la navigazione pronta.'),next?paragraph(next.address||next.role||''):null,next?paragraph(located(next)?'GPS pronto · '+next.lat+', '+next.lon:'Coordinate da verificare'):null,next?locationNav(next):null,btn('Organizza tappe',()=>routeEditor(d),'small'));
  top.classList.add('roadmap-next');
  const strip=el('div',{class:'roadmap-strip','aria-label':'Sequenza delle tappe'});
  for(const [i,p] of points.entries()){
   const loc=resolveRoadPoint(p);
   const item=btn((i+1)+'. '+(loc?.label||p.label),()=>document.getElementById('roadmap-stop-'+i)?.scrollIntoView({block:'center'}),p===pending?'primary':'small');
   strip.append(item);
  }
  const stops=el('div',{class:'roadmap-stops'});
  for(const [i,p] of points.entries()){
   const loc=resolveRoadPoint(p);
   const row=card((i+1)+'. '+(loc?.label||p.label),paragraph(p.reached?'Raggiunta':p===pending?'Prossima tappa':'Da raggiungere'),loc?locationLine(loc):paragraph('Luogo collegato non disponibile. Organizza il percorso per sostituirlo.'),btn(p.reached?'Segna da raggiungere':'Segna raggiunta',async()=>{if(busy)return;busy=true;try{await save(t=>{const target=t.manifest.days.find(x=>x.date===d.date).route_points.find(x=>x.id===p.id);target.reached=!p.reached})}catch(e){report(e)}finally{busy=false}},'small'));
   row.id='roadmap-stop-'+i;stops.append(row);
  }
  return el('section',{class:'roadmap-plan'},[top,strip,stops]);
 }
 function roadmapMap(d){
  const stops=(d.route_points||[]).map((p,i)=>({p:resolveRoadPoint(p),i})).filter(x=>located(x.p));
  const box=el('details',{class:'card travel-card roadmap-map'});box.append(el('summary',{text:'Mappa della giornata'}));
  if(!stops.length){box.append(paragraph('Aggiungi tappe con coordinate confermate per visualizzare la mappa.'));return box}
  const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg');
  svg.setAttribute('viewBox','0 0 768 768');svg.setAttribute('role','img');svg.setAttribute('aria-label','Posizioni delle tappe della giornata');
  const merc=p=>{const lat=Math.max(-85.05112878,Math.min(85.05112878,p.lat))*Math.PI/180;return [(p.lon+180)/360,(1-Math.asinh(Math.tan(lat))/Math.PI)/2]};
  const anchor=merc(stops[0].p)[0],xy=p=>{const [x,y]=merc(p);return [anchor+((x-anchor+1.5)%1)-.5,y]};
  const xs=stops.map(x=>xy(x.p)[0]),ys=stops.map(x=>xy(x.p)[1]);
  const minX=Math.min(...xs),maxX=Math.max(...xs),minY=Math.min(...ys),maxY=Math.max(...ys);
  const z=Math.max(0,Math.min(18,Math.floor(Math.log2(1/Math.max(1e-9,maxX-minX,maxY-minY))))),n=2**z,cx=Math.floor((minX+maxX)/2*n),cy=Math.max(0,Math.min(n-1,Math.floor((minY+maxY)/2*n)));
  const project=p=>{const [x,y]=xy(p);return [(x*n-cx+1)*256,(y*n-cy+1)*256]};
  const make=(tag,attrs)=>{const a=document.createElementNS(ns,tag);Object.entries(attrs).forEach(([k,v])=>a.setAttribute(k,v));svg.append(a);return a};
  const bg=make('image',{x:0,y:0,width:768,height:768});
  for(const {p,i} of stops){const [x,y]=project(p);make('circle',{cx:x,cy:y,r:12,fill:'#147ab8',stroke:'white','stroke-width':2});const t=make('text',{x,y:y+4,'text-anchor':'middle','font-size':11,fill:'#fff'});t.textContent=String(i+1)}
  let x=0,y=0,w=768,h=768;const draw=()=>svg.setAttribute('viewBox',[x,y,w,h].join(' '));
  const zoom=f=>{if(w*f<40||w*f>2400)return;x+=w*(1-f)/2;y+=h*(1-f)/2;w*=f;h*=f;draw()};
  const status=paragraph('Posizioni salvate; cartografia non caricata.');
  const loadMap=btn('Carica cartografia Geoapify',()=>{if(!confirm('Caricare la mappa dell’area? Geoapify riceverà gli indici delle tessere.'))return;loadMap.disabled=true;bg.addEventListener('load',()=>{status.textContent='Geoapify · © OpenMapTiles · © OpenStreetMap contributors';loadMap.disabled=false},{once:true});bg.addEventListener('error',()=>{status.textContent='Cartografia non disponibile. Verifica la chiave Geoapify.';loadMap.disabled=false},{once:true});bg.setAttribute('href','api/personal/trips/'+encodeURIComponent(trip.manifest.trip.id)+'/timeline/map/'+z+'/'+((cx%n+n)%n)+'/'+cy)},'small');
  box.append(toolbar(loadMap,btn('+ Zoom',()=>zoom(.7),'small'),btn('− Zoom',()=>zoom(1/.7),'small'),btn('Centra',()=>{x=0;y=0;w=768;h=768;draw()},'small')),svg,status,paragraph('Indicatori numerati: posizioni reali salvate, non un tracciato stradale.'),...stops.map(({p,i})=>toolbar(btn((i+1)+'. '+p.label,()=>{const [px,py]=project(p);x=px-150;y=py-150;w=300;h=300;draw()},'small'),locationNav(p))));
  return box;
 }
 function roadmapDirectory(){
  const details=el('details',{class:'card travel-card roadmap-directory'});
  details.append(el('summary',{text:'Tutti i luoghi del viaggio · gestione GPS'}));
  for(const [i,b] of trip.manifest.bookings.entries())details.append(card(b.title,paragraph(b.place||'Luogo originale non definito'),...(b.locations||[]).map(locationLine),toolbar(!(b.locations||[]).length?navLink(b):null,btn('Gestisci luoghi',()=>geoEditor(b,i),'small'))));
  return details;
 }
 const locationLine=p=>el('div',{class:'travel-mini'},[el('div',{},[node('strong','',p.role?p.role+' · '+p.label:p.label),paragraph([p.code,p.address,p.time,located(p)?p.lat+', '+p.lon:'Coordinate da verificare'].filter(Boolean).join(' · '))]),locationNav(p)]);
 function placeEditor(initial,roles,onSave){
  const {box,back}=modal('Luogo e coordinate');back.setAttribute('data-personal-modal','');
  const loc={...initial,id:initial.id||'loc-'+uid()};
  const role=input('role','Es. Partenza, Scalo, Arrivo',loc.role||''),label=input('label','Nome della tappa',loc.label||''),code=input('code','Codice aeroporto/stazione (facoltativo)',loc.code||''),when=input('time','Data / ora (facoltativa)',loc.time||''),query=input('query','Nome, indirizzo, città e paese',loc.address||loc.label||''),notes=el('textarea',{class:'field',rows:'3',value:loc.notes||''});
  const results=el('div'),chosen=el('div');let candidate=located(loc)?{address:loc.address,lat:loc.lat,lon:loc.lon,map:loc.map,source:loc.source}:null;
  const draw=()=>chosen.replaceChildren(paragraph(candidate?'Coordinate selezionate: '+candidate.lat+', '+candidate.lon:'Coordinate non ancora confermate'));
  draw();
  query.addEventListener('input',()=>{candidate=null;draw()});
  const find=btn('Cerca con Geoapify',async()=>{if(find.disabled)return;find.disabled=true;results.replaceChildren(paragraph('Ricerca…'));try{const list=await api(path+'/geocode',{method:'POST',body:JSON.stringify({query:query.value,key:geoKey})});if(!back.isConnected)return;results.replaceChildren();for(const r of list)results.append(card(r.address,paragraph(r.lat+', '+r.lon+' · '+r.source),safeLink(r.map,'Verifica'),btn('Seleziona',()=>{candidate=r;query.value=r.address;if(!label.value.trim())label.value=r.address;draw();results.replaceChildren()},'primary')));if(!list.length)results.append(paragraph('Nessun risultato. Specifica il nome completo, città e paese.'))}catch(e){results.replaceChildren(paragraph(e.message))}finally{find.disabled=false}},'primary');
  const commit=btn('Salva luogo',async()=>{if(commit.disabled)return;if(!label.value.trim())return msg('Inserire il nome del luogo',true);commit.disabled=true;try{const next={id:loc.id,role:role.value,label:label.value.trim(),code:code.value,time:when.value,address:query.value.trim(),notes:notes.value};if(candidate)Object.assign(next,{lat:candidate.lat,lon:candidate.lon,map:candidate.map,source:candidate.source});await onSave(next);back.remove()}catch(e){report(e);commit.disabled=false}},'primary');
  box.append(paragraph('Ruoli suggeriti: '+roles.join(' · ')+'. Ogni luogo ha coordinate indipendenti. Il testo originale della prenotazione non viene modificato.'),field('Ruolo',role),field('Nome',label),field('Codice',code),field('Data / ora',when),field('Indirizzo da cercare',query),toolbar(find,btn('Servizi Viaggi',servicesEditor,'small')),results,chosen,field('Note',notes),toolbar(commit,btn('Annulla',()=>back.remove(),'small')));
 }
 function geoEditor(b,index){
  const {box,back}=modal('Luoghi della prenotazione');back.setAttribute('data-personal-modal','');
  const roles=bookingTemplate(b).roles.length?bookingTemplate(b).roles:['Tappa'],draft=clone(b.locations||[]);
  const list=el('div');const repaint=()=>{list.replaceChildren();for(const [i,p] of draft.entries())list.append(card(p.role+' · '+p.label,locationLine(p),toolbar(btn('Modifica',()=>placeEditor(p,roles,async v=>{draft[i]=v;repaint()}),'small'),btn('↑',()=>{if(i>0){[draft[i-1],draft[i]]=[draft[i],draft[i-1]];repaint()}},'small'),btn('↓',()=>{if(i<draft.length-1){[draft[i+1],draft[i]]=[draft[i],draft[i+1]];repaint()}},'small'),btn('Rimuovi',()=>{draft.splice(i,1);repaint()},'small'))));};
  box.append(paragraph('Dati precedenti conservati: '+(b.place||'nessun luogo originale')),paragraph('Aggiungi partenza, scali, arrivo, ritiro e riconsegna o qualsiasi altro luogo. Salva l’elenco solo dopo averlo controllato.'),list,toolbar(...roles.map(r=>btn('+ '+r,()=>placeEditor({role:r},roles,async v=>{draft.push(v);repaint()}),'small')),btn('+ Luogo libero',()=>placeEditor({},roles,async v=>{draft.push(v);repaint()}),'small')));
  if(b.place&&(!draft.length))box.append(btn('Riprendi luogo originale',()=>placeEditor({role:roles[0],label:b.place,address:b.place,...(typeof b.latitude==='number'&&typeof b.longitude==='number'?{lat:b.latitude,lon:b.longitude,map:b.map,source:b.geo_source}:{})},roles,async v=>{draft.push(v);repaint()}),'small'));
  const commit=btn('Salva tutti i luoghi',async()=>{if(commit.disabled)return;commit.disabled=true;try{await save(t=>{t.manifest.bookings[index].locations=draft});back.remove()}catch(e){report(e);commit.disabled=false}},'primary');box.append(commit);repaint();
 }
 function routeEditor(d){
  const {box,back}=modal('Percorso · '+dayFmt(d.date));back.setAttribute('data-personal-modal','');
  const points=clone(d.route_points||[]),mode=select('mode',[['drive','Auto'],['walk','A piedi'],['bicycle','Bicicletta']],d.route_mode||'drive');
  const results=el('div'),list=el('div');
  const candidates=trip.manifest.bookings.flatMap(b=>(b.locations||[]).map(l=>({b,l})));
  const pick=select('location',[['','Seleziona un luogo già salvato'],...candidates.map(({b,l},i)=>[String(i),b.title+' · '+l.label])],'');
  const refresh=()=>{list.replaceChildren();for(const [i,p] of points.entries())list.append(card((i+1)+'. '+(resolveRoadPoint(p)?.label||p.label),resolveRoadPoint(p)?locationLine(resolveRoadPoint(p)):paragraph('Luogo collegato non disponibile'),toolbar(btn('Modifica',()=>{if(p.booking_id){const index=trip.manifest.bookings.findIndex(b=>b.id===p.booking_id);if(index>=0){msg('Modifica il luogo da Tutti i luoghi del viaggio.');return}}placeEditor(p,['Tappa'],async v=>{points[i]={...v,reached:p.reached||false};nextDoDirtyModals.add(back);refresh()})},'small'),btn('↑',()=>{if(i>0){[points[i-1],points[i]]=[points[i],points[i-1]];nextDoDirtyModals.add(back);refresh()}},'small'),btn('↓',()=>{if(i<points.length-1){[points[i+1],points[i]]=[points[i],points[i+1]];nextDoDirtyModals.add(back);refresh()}},'small'),btn('Rimuovi',()=>{points.splice(i,1);nextDoDirtyModals.add(back);refresh()},'small'))));};
  box.append(paragraph('Organizza le tappe nell’ordine che preferisci. I luoghi collegati seguono gli aggiornamenti della prenotazione; le tappe libere restano indipendenti. Calcola i tempi solo per tragitti terrestri compatibili.'),field('Modalità',mode),list,toolbar(pick,btn('Aggiungi luogo',()=>{if(pick.value==='')return;const {b,l}=candidates[Number(pick.value)];points.push({...clone(l),id:'loc-'+uid(),booking_id:b.id,location_id:l.id});nextDoDirtyModals.add(back);refresh()},'small')),btn('+ Nuova tappa',()=>placeEditor({role:'Tappa'},['Tappa'],async v=>{points.push(v);nextDoDirtyModals.add(back);refresh()}),'small'),btn('Salva percorso',async()=>{if(busy)return;busy=true;const restore=freezeTripEditor(box,back);try{await save(t=>{const day=t.manifest.days.find(x=>x.date===d.date);day.route_points=points;day.route_mode=mode.value});back.remove()}catch(e){report(e)}finally{busy=false;restore()}},'primary'));refresh();
 }
 function routeCard(d){
  const points=(d.route_points||[]).map(resolveRoadPoint),out=el('div'),mode=d.route_mode||'drive',names={drive:'Auto',walk:'A piedi',bicycle:'Bicicletta'};
  const labelTime=s=>Math.round(s/60)+' min',labelDist=m=>(m/1000).toLocaleString('it-IT',{maximumFractionDigits:1})+' km';
  const calculate=btn('Calcola distanza e tempi',async()=>{if(calculate.disabled)return;calculate.disabled=true;out.replaceChildren(paragraph('Calcolo percorso…'));try{const r=await api(tripURL()+'/route',{method:'POST',body:JSON.stringify({date:d.date})});if(!out.isConnected)return;out.replaceChildren(node('h2','',labelDist(r.distance_m)+' · '+labelTime(r.duration_s)),paragraph('Stima '+names[mode]+' · '+r.source+' · non comprende soste o traffico in tempo reale.'),...r.legs.map((l,i)=>paragraph(points[i].label+' → '+points[i+1].label+': '+labelDist(l.distance_m)+' · '+labelTime(l.duration_s))))}catch(e){out.replaceChildren(paragraph(e.message))}finally{calculate.disabled=false}},'primary');
  calculate.disabled=points.length<2||points.length>15||points.some(p=>!located(p));
  return card('Percorso terrestre',paragraph(names[mode]+' · '+points.length+' tappe · Calcolare solo per spostamenti terrestri compatibili.'),toolbar(btn('Organizza percorso',()=>routeEditor(d),'small'),calculate),paragraph(calculate.disabled?'Per il calcolo occorrono da 2 a 15 tappe con coordinate confermate.':''),out);
 }
 function aiEditor(){
  const {box,back}=modal('Acquisisci prenotazione con AI');back.setAttribute('data-personal-modal','');
  const docs=allDocs(trip.manifest),pick=select('doc',[['','Nessun PDF / testo incollato'],...[...docs].map(([name,title])=>[name,title])]);const text=el('textarea',{class:'field',rows:'9',placeholder:'Incolla il testo della conferma o ricevuta…'});const target=tripURL(),token=generation;
  box.append(paragraph('Carica prima un PDF in Documenti oppure incolla una conferma. L’estrazione PDF è locale. Prima dell’invio a GroqCloud elimina dati non necessari, numeri di carte, passaporti e credenziali.'),field('Documento',pick),btn('Estrai testo dal PDF',async()=>{if(!pick.value)return;try{const r=await api(target+'/documents/'+encodeURIComponent(pick.value)+'/text');text.value=r.text}catch(e){report(e)}},'small'),field('Testo da inviare all’AI (modificabile)',text),btn('Analizza con GroqCloud',async()=>{if(!text.value.trim()||!confirm('Inviare a GroqCloud il testo visibile? Nessun dato sarà salvato automaticamente.'))return;try{const source=pick.value;const b=await api(path+'/analyze-booking',{method:'POST',body:JSON.stringify({text:text.value})});if(token!==generation)return;back.remove();bookingEdit({...b,doc:source,status:b.status||'Da verificare'},-1);msg('Controlla e conferma tutti i campi proposti')}catch(e){report(e)}},'primary'));
 }
 function budgetEditor(){
  editor('Budget del viaggio',fieldlist(trip.manifest.budget||{currency:'EUR'},[['amount','Budget complessivo'],['currency','Valuta ISO (EUR, USD…)']]),v=>save(t=>{t.manifest.budget={amount:v.amount.trim().replace(',','.'),currency:v.currency.trim().toUpperCase()}}))
 }
 function expenseEditor(e={},index=-1){
  const m=trip.manifest,docChoices=[['','Nessun PDF'],...[...allDocs(m)].map(([k,v])=>[k,v])],bookingChoices=[['','Nessuna prenotazione'],...m.bookings.map(b=>[b.id,b.title])];
  const initial={currency:m.budget?.currency||'EUR',status:'Da verificare',...e};initial.status=initial.status||'Da verificare';
  editor('Ricevuta / spesa',fieldlist(initial,[['title','Descrizione'],['date','Data','date'],['amount','Importo originale'],['currency','Valuta ISO (EUR, USD…)'],['status','Stato',[['Da verificare','Da verificare'],['Pagata','Pagata'],['Da sostenere','Da sostenere']]],['category','Categoria'],['base_amount','Controvalore manuale (facoltativo)'],['base_currency','Valuta del controvalore (es. EUR)'],['booking_id','Prenotazione',bookingChoices],['doc','Ricevuta in archivio',docChoices],['notes','Note','textarea']]),v=>save(t=>{for(const k of ['currency','base_currency'])v[k]=v[k].trim().toUpperCase();for(const k of ['amount','base_amount'])v[k]=v[k].trim().replace(',','.');const arr=t.manifest.expenses||(t.manifest.expenses=[]);if(index<0)arr.push(v);else {const previous=arr[index];arr[index]={...previous,...v};if(['amount','currency','base_amount','base_currency'].some(k=>String(previous[k]??'')!==String(v[k]??''))){delete arr[index].fx_date;delete arr[index].fx_source}}}))
 }
 async function deleteExpense(index){
  if(!confirm('Eliminare questa spesa? La ricevuta resta nell’archivio documenti.'))return;
  try{await api(tripURL()+'/expenses/delete',{method:'POST',body:JSON.stringify({revision:trip.revision,index})});await reloadView()}catch(e){report(e)}
 }
 async function convertExpenses(){
  const m=trip.manifest,b=m.budget;if(!b)return;
  const token=generation,id=m.trip.id,revision=trip.revision;
  try{
   const quote=await api(path+'/exchange-rates');
   if(token!==generation||trip?.manifest.trip.id!==id||trip.revision!==revision)return;
   const pending=(m.expenses||[]).filter(e=>e.currency!==b.currency&&(e.base_amount===undefined||e.base_amount==='')&&quote.rates[e.currency]&&quote.rates[b.currency]);
   if(!pending.length)return msg('Nessuna spesa convertibile senza controvalore.');
   if(!confirm('Applicare il cambio indicativo BCE del '+dayFmt(quote.date)+' a '+pending.length+' spese senza controvalore? Non include commissioni bancarie.'))return;
   const result=await api(tripURL()+'/expenses/convert',{method:'POST',body:JSON.stringify({revision})});
   if(token===generation&&trip?.manifest.trip.id===id){await reloadView();msg(result.converted+' spese convertite · BCE '+dayFmt(result.date))}
  }catch(e){report(e)}
 }
 function budgetCards(m){
  const expenses=m.expenses||[],b=m.budget,totals=new Map(),paid=new Map(),planned=new Map(),uncertain=new Map();
  const cents=v=>Math.round(Number(v)*100),fmt=(c,v)=>c+' '+(v/100).toFixed(2),add=(map,k,v)=>map.set(k,(map.get(k)||0)+v);
  let committed=0,missing=0;const categories=new Map();
  for(const e of expenses){
   const value=cents(e.amount),status=e.status||'Da verificare';
   add(totals,e.currency,value);add(status==='Pagata'?paid:status==='Da sostenere'?planned:uncertain,e.currency,value);
   if(b){let converted=null;if(e.currency===b.currency)converted=value;else if(e.base_currency===b.currency&&e.base_amount!==undefined&&e.base_amount!=='')converted=cents(e.base_amount);if(converted===null)missing++;else{committed+=converted;add(categories,e.category||'Altro',converted)}}
  }
  const lines=map=>[...map].map(([k,v])=>fmt(k,v)).join(' · ')||'—';
  return [card('Budget complessivo',paragraph(b?fmt(b.currency,cents(b.amount)):'Budget non impostato'),...(b?[paragraph('Spese e impegni conteggiati: '+fmt(b.currency,committed)),paragraph('Residuo'+(missing?' parziale':'')+': '+fmt(b.currency,cents(b.amount)-committed)),...(committed>cents(b.amount)?[paragraph('ATTENZIONE: budget superato')]:[]),...(missing?[paragraph(missing+' spese senza controvalore nella valuta del budget, escluse dal calcolo.')]:[])]:[]),btn('Imposta / modifica budget',budgetEditor,'primary'),...(b?[btn('Completa cambi mancanti (BCE)',convertExpenses,'small')]:[])),card('Spese e impegni per valuta',paragraph('Totale: '+lines(totals)),paragraph('Pagate: '+lines(paid)),paragraph('Da sostenere: '+lines(planned)),paragraph('Da verificare: '+lines(uncertain)),paragraph('Le spese sono registrate una sola volta; i prezzi delle prenotazioni non vengono sommati automaticamente.'),btn('+ Ricevuta / spesa',()=>expenseEditor(),'primary'),btn('Spesa rapida pagata',()=>expenseEditor({status:'Pagata',date:new Date().toLocaleDateString('sv-SE')}),'small')),...(b&&categories.size?[card('Ripartizione per categoria'+(missing?' (parziale)':''),...[...categories].sort((a,b)=>b[1]-a[1]).map(([label,value])=>el('div',{class:'travel-mini'},[paragraph(label+' · '+fmt(b.currency,value)),el('progress',{value:String(value),max:String(Math.max(committed,1)),style:'width:100%'})])) )]:[])];
 }
 function timelineView(root,tr){
  const token=generation,url=path+'/trips/'+encodeURIComponent(tr.id)+'/timeline';
  const host=el('div'),out=el('div'),day=input('timeline-day','','','date');
  let data=null;
  const active=()=>token===generation&&host.isConnected;
  const format=t=>t.slice(0,16).replace('T',' ');
  function draw(){
   out.replaceChildren();if(!data)out.append(paragraph('Nessuna cronologia importata. Sono visibili le tappe previste.'));
   const d=day.value,match=t=>!d||t.slice(0,10)===d;
   const visits=(data?.visits||[]).filter(v=>match(v.startTime)),acts=(data?.activities||[]).filter(a=>match(a.startTime));
   const paths=(data?.paths||[]).flatMap(p=>{const groups=[];let g=[];for(const x of p){if(match(x.time))g.push(x);else if(g.length){groups.push(g);g=[]}}if(g.length)groups.push(g);return groups});
   const plans=trip.manifest.days.filter(v=>!d||v.date===d).map(v=>(v.route_points||[]).map(resolveRoadPoint).filter(located)).filter(p=>p.length);
   const pts=paths.flat().concat(visits.map(v=>v.location),acts.flatMap(a=>[a.first,a.last]),plans.flat());
   const known=acts.filter(a=>a.distanceMeters!=null),minutes=Math.round(acts.reduce((s,a)=>s+Math.max(0,Date.parse(a.endTime)-Date.parse(a.startTime)),0)/60000);
   out.append(card('Riepilogo',paragraph((data?data.from+' — '+data.to+' · ':'')+visits.length+' visite · '+acts.length+' spostamenti · '+plans.flat().length+' tappe geolocalizzate previste'),paragraph((known.length?(known.reduce((s,a)=>s+a.distanceMeters,0)/1000).toLocaleString('it-IT',{maximumFractionDigits:1})+' km registrati':'Distanza non disponibile')+' · '+minutes+' min negli spostamenti registrati. Orari originali locali; gli eventi sono attribuiti alla data di inizio.')));
   if(pts.length){
    const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg');svg.setAttribute('viewBox','0 0 768 768');svg.setAttribute('width','100%');svg.style.background='#162c3f';svg.style.touchAction='none';
    const merc=p=>{const lat=Math.max(-85.05112878,Math.min(85.05112878,p.lat))*Math.PI/180;return [(p.lon+180)/360,(1-Math.asinh(Math.tan(lat))/Math.PI)/2]};
    const anchor=merc(pts[0])[0],xy=p=>{const [x,y]=merc(p);return [anchor+((x-anchor+1.5)%1)-.5,y]};
    let minX=Infinity,maxX=-Infinity,minY=Infinity,maxY=-Infinity;
    for(const p of pts){const [x,y]=xy(p);minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y)}
    const z=Math.max(0,Math.min(18,Math.floor(Math.log2(1/Math.max(1e-9,maxX-minX,maxY-minY))))),n=2**z,cx=Math.floor((minX+maxX)/2*n),cy=Math.max(0,Math.min(n-1,Math.floor((minY+maxY)/2*n)));
    const project=p=>{const [x,y]=xy(p);return [(x*n-cx+1)*256,(y*n-cy+1)*256]};
    const make=(tag,attrs)=>{const n=document.createElementNS(ns,tag);Object.entries(attrs).forEach(([k,v])=>n.setAttribute(k,v));svg.append(n);return n};
    const bg=make('image',{x:0,y:0,width:768,height:768});
    for(const p of plans){const coords=p.map(project);if(coords.length>1)make('polyline',{points:coords.map(a=>a.join(',')).join(' '),fill:'none',stroke:'#008b88','stroke-width':3,'stroke-dasharray':'7 5','vector-effect':'non-scaling-stroke'});for(const [x,y] of coords)make('circle',{cx:x,cy:y,r:5,fill:'#008b88',stroke:'white'})}
    for(const p of paths){const coords=p.map(project);if(coords.length>1)make('polyline',{points:coords.map(a=>a.join(',')).join(' '),fill:'none',stroke:'#e58617','stroke-width':2,'vector-effect':'non-scaling-stroke'});else make('circle',{cx:coords[0][0],cy:coords[0][1],r:3,fill:'#e58617'})}
    for(const v of visits){const [x,y]=project(v.location);make('circle',{cx:x,cy:y,r:5,fill:'#ffd49a'})}
    for(const a of acts){for(const p of [a.first,a.last]){const [x,y]=project(p);make('circle',{cx:x,cy:y,r:3,fill:'#a5b4fc'})}}
    let x=0,y=0,w=768,h=768,drag=null;const refresh=()=>svg.setAttribute('viewBox',[x,y,w,h].join(' '));
    const zoom=f=>{if(w*f<30||w*f>3200)return;x+=w*(1-f)/2;y+=h*(1-f)/2;w*=f;h*=f;refresh()};
    svg.addEventListener('pointerdown',e=>{drag=[e.clientX,e.clientY,x,y];svg.setPointerCapture(e.pointerId)});
    svg.addEventListener('pointermove',e=>{if(!drag)return;const r=svg.getBoundingClientRect();x=drag[2]-(e.clientX-drag[0])*w/r.width;y=drag[3]-(e.clientY-drag[1])*h/r.height;refresh()});
    for(const e of ['pointerup','pointercancel','lostpointercapture'])svg.addEventListener(e,()=>drag=null);
    const status=paragraph('Sfondo non caricato. Nessuna richiesta esterna.');
    const mapBtn=btn('Carica cartografia Geoapify',()=>{
     if(!confirm('Caricare la mappa dell’area? Geoapify riceverà gli indici delle tessere, non le visite o il tracciato.'))return;
     mapBtn.disabled=true;status.textContent='Caricamento cartografia…';
     bg.addEventListener('load',()=>{status.textContent='Geoapify · © OpenMapTiles · © OpenStreetMap contributors';mapBtn.disabled=false},{once:true});
     bg.addEventListener('error',()=>{status.textContent='Cartografia non disponibile. Verifica la chiave Geoapify.';mapBtn.disabled=false},{once:true});
     bg.setAttribute('href','api/personal/trips/'+encodeURIComponent(tr.id)+'/timeline/map/'+z+'/'+((cx%n+n)%n)+'/'+cy);
    },'small');
    out.append(card('Previsto / effettivo',toolbar(btn('+ Zoom',()=>zoom(.7),'small'),btn('− Zoom',()=>zoom(1/.7),'small'),btn('Centra',()=>{x=0;y=0;w=768;h=768;refresh()},'small'),mapBtn),svg,status,paragraph('Verde tratteggiato: collegamento schematico delle tappe previste, non percorso stradale. Arancione: percorso registrato; giallo: visite; lilla: estremi. Nessuna ricostruzione dei tratti mancanti.')));
   }
   const events=[...visits.map(v=>({v,kind:'Visita'})),...acts.map(v=>({v,kind:'Spostamento'}))].sort((a,b)=>Date.parse(a.v.startTime)-Date.parse(b.v.startTime));
   const labels={WALKING:'A piedi',IN_PASSENGER_VEHICLE:'In auto',IN_VEHICLE:'Veicolo',CYCLING:'Bicicletta',FLYING:'Volo',IN_BUS:'Autobus',IN_TRAIN:'Treno'};
   for(const {v,kind} of events.slice(0,500))out.append(card(kind+(v.mode?' · '+(labels[v.mode]||v.mode):''),paragraph(format(v.startTime)+' — '+format(v.endTime)),paragraph(v.location?v.location.lat+', '+v.location.lon:v.distanceMeters!=null?(v.distanceMeters/1000).toFixed(1)+' km':'Distanza non disponibile')));
   if(events.length>500)out.append(paragraph('Mostrati i primi 500 eventi: filtra per giornata.'));
   const planned=trip.manifest.days.find(x=>x.date===d);
   if(planned)out.append(card('Diario della giornata',spotPhoto(trip.manifest.travel_photos?.['day:'+d]),paragraph(trip.state.notes[d]||'Nessuna annotazione'),btn('Apri giornata e modifica note / foto',()=>{selected=d;switchTab('giornata')},'small')));
  }
  const loadDiary=async()=>{try{const r=await api(url);if(active()){data=r.data;draw()}}catch(e){if(active())report(e)}};
  host.append(card('Diario di bordo',paragraph('Solo il periodo confermato. Cartografia esterna facoltativa. Il backup con diario contiene posizioni private.'),field('Giornata (vuoto = tutte)',day),toolbar(btn('Aggiorna',loadDiary,'primary'),btn('Esporta ZIP con diario',()=>{if(confirm('Il file conterrà la cronologia delle posizioni. Conservarlo in modo sicuro. Continuare?')){const a=el('a',{href:'api/personal/trips/'+encodeURIComponent(tr.id)+'/export?include_timeline=true',download:''});host.append(a);a.click();a.remove()}},'small'),btn('Cancella cronologia',async()=>{if(!confirm('Eliminare la cronologia importata di questo viaggio?'))return;try{await api(url+'/clear',{method:'POST'});if(active())loadDiary()}catch(e){report(e)}},'small'))),out);
  day.addEventListener('change',draw);root.append(host);loadDiary();
 }
 function tripCountdown(m){
  const values=(m.bookings||[]).filter(b=>bookingKind(b)==='flight').flatMap(b=>[...(b.lines||[]),...(b.fields||[])].filter(p=>Array.isArray(p)&&/^(data e ora di partenza|data e ora partenza|departure datetime|partenza programmata)$/i.test(String(p[0]).trim())).map(p=>String(p[1]).trim()));
  const timestamps=[...new Set(values.filter(v=>v.slice(0,10)===m.trip.start&&/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:Z|[+-]\d{2}:\d{2})$/.test(v)&&Number.isFinite(Date.parse(v))).map(v=>Date.parse(v)))].sort((a,b)=>a-b);
  const target=timestamps.length===1?timestamps[0]:null;
  const container=el('div',{class:'elegance-extra countdown-strip'});
  function tick(){
   if(!container.isConnected||!unlocked||S.view!=='personal')return;
   const today=localDay(),days=Math.round((Date.parse(m.trip.start+'T12:00:00Z')-Date.parse(today+'T12:00:00Z'))/86400000);
   const minutes=target==null?null:Math.max(0,Math.ceil((target-Date.now())/60000));
   if(target!==null&&minutes>0){container.replaceChildren(...[[Math.floor(minutes/1440),'giorni'],[Math.floor(minutes%1440/60),'ore'],[minutes%60,'min']].map(([n,l])=>el('div',{},[node('strong','',String(n)),node('span','',l)])),node('span','countdown-note','Orario da prenotazione con fuso esplicito'))}
   else if(days>0){container.replaceChildren(el('div',{},[node('strong','',String(days)),node('span','','giorni')]),node('span','countdown-note','Alla data di partenza · orario non verificato'))}
   else container.replaceChildren(node('strong','',today>m.trip.end?'Viaggio concluso':today===m.trip.start?'Giorno della partenza':'In viaggio'));
   if(target!==null&&minutes>0)setTimeout(tick,60000);
  }
  requestAnimationFrame(tick);return container;
 }
 function budgetSummary(m){
  const b=m.budget;
  if(!b||!Number.isFinite(Number(b.amount))||Number(b.amount)<=0)return card('Budget e spese',paragraph('Budget non impostato'),btn('Apri budget',()=>switchTab('spese'),'primary'));
  const limit=Math.round(Number(b.amount)*100);let used=0,missing=0;
  for(const e of m.expenses||[]){
   const v=e.currency===b.currency?e.amount:e.base_currency===b.currency?e.base_amount:null;
   if(v==null||v===''||!Number.isFinite(Number(v)))missing++;else used+=Math.round(Number(v)*100);
  }
  const percent=Math.max(0,Math.round(used/limit*100)),money=v=>b.currency+' '+(v/100).toLocaleString('it-IT',{minimumFractionDigits:2,maximumFractionDigits:2});
  const ring=el('div',{class:'elegance-ring'+(used>limit?' over':'') ,style:'--percent:'+Math.min(100,percent)+'%',role:'img','aria-label':percent+'% del budget impegnato'},[node('strong','',percent+'%')]);
  return card('Budget e spese',el('div',{class:'elegance-budget'},[ring,el('div',{},[paragraph('Budget: '+money(limit)),node('strong','',(missing?'Residuo parziale: ':'Residuo: ')+money(limit-used)),paragraph('Impegni registrati: '+money(used))])]),...(missing?[paragraph(missing+' spese senza cambio: escluse dal calcolo.')]:[]),...(used>limit?[paragraph('Budget superato.')]:[]),btn('Apri budget',()=>switchTab('spese'),'primary'));
 }
 function plannedTimeline(m){
  const today=localDay(),entries=m.days.slice().sort((a,b)=>a.date.localeCompare(b.date));
  const upcoming=entries.filter(d=>d.date>=today),visible=(upcoming.length?upcoming:entries).slice(0,5);
  return card('Timeline del viaggio',...(visible.length?visible.map(d=>el('button',{class:'elegance-timeline-row',type:'button',onclick:()=>{selected=d.date;switchTab('giornata')}},[node('span','timeline-date',dayFmt(d.date)),el('div',{},[node('strong','',[d.place,d.headline].filter(Boolean).join(' · ')||'Programma da definire'),...bookingDayEntries(m,d).map(({booking:b,actions})=>node('p','sub',[actions.join(' / '),b.title].filter(Boolean).join(' · ')))]),ico('chevron')])):[paragraph('Itinerario non ancora definito.')]),btn('Tutte le giornate',()=>switchTab('giornata'),'small'),btn('Tutte le prenotazioni',()=>switchTab('prenotazioni'),'small'));
 }
 function weatherCard(m){
  const token=generation,id=m.trip.id;
  const raw=m.days.find(d=>d.date>=localDay()&&d.place)?.place||m.days.find(d=>d.place)?.place||'';
  const destination=String(raw).split(/\s*(?:→|->|➝|⇒|⟶)\s*/).pop().trim().slice(0,120);
  const preferenceURL=path+'/trips/'+encodeURIComponent(id)+'/weather-preference';
  const query=input('weather-city','Città di destinazione',destination);query.maxLength=120;
  const results=el('div',{class:'weather-results'}),out=el('div',{class:'weather-output'}),saved=el('div',{class:'weather-saved'});
  const searchPanel=el('details',{class:'weather-search-panel'},[node('summary','','Impostazioni meteo'),saved,paragraph('Solo il nome cercato e le coordinate arrotondate vengono inviati a Open-Meteo.'),field('Località',query),btn('Cerca località',find,'small'),results]);
  const active=()=>token===generation&&trip?.manifest.trip.id===id&&host.isConnected;
  let request=0,current=null;
  const value=(n,unit)=>typeof n==='number'&&Number.isFinite(n)?Math.round(n)+unit:'—';
  const icons={sun:'☀️',moon:'🌙','cloud-sun':'⛅','cloud-moon':'☁️',cloud:'☁️',fog:'🌫️',drizzle:'🌦️',rain:'🌧️',snow:'❄️',storm:'⛈️',unknown:'—'};
  function symbol(kind){return el('span',{class:'weather-symbol','aria-hidden':'true',text:icons[kind]||icons.unknown})}
  const refreshButton=el('button',{type:'button',class:'btn weather-icon-button','aria-label':'Aggiorna meteo',title:'Aggiorna meteo',onclick:()=>current&&forecast(current)},[ico('refresh')]);refreshButton.hidden=true;
  const settingsButton=el('button',{type:'button',class:'btn weather-icon-button','aria-label':'Impostazioni meteo',title:'Impostazioni meteo','aria-expanded':'false',onclick:()=>{searchPanel.open=!searchPanel.open}},[ico('settings')]);
  const disableButton=btn('Disattiva meteo',clear,'small');disableButton.hidden=true;
  searchPanel.append(disableButton);
  searchPanel.firstElementChild.hidden=true;
  searchPanel.addEventListener('toggle',()=>settingsButton.setAttribute('aria-expanded',String(searchPanel.open)));
  const detailPanel=el('details',{class:'weather-full'});
  const controls=el('div',{class:'weather-compact-controls'},[detailPanel,refreshButton,settingsButton]);
  const host=card('Meteo a destinazione',out,controls,searchPanel,el('a',{href:'https://open-meteo.com/',target:'_blank',rel:'noopener noreferrer',class:'weather-credit',text:'Open-Meteo · CC BY 4.0'}));
  host.classList.add('weather-widget');
  function setPreferences(p){
   current=p.selected||null;refreshButton.hidden=!current;disableButton.hidden=!current;detailPanel.hidden=true;
   saved.replaceChildren(...(p.places||[]).filter(x=>!current||x.latitude!==current.latitude||x.longitude!==current.longitude).map(x=>btn(x.label.split(',')[0],()=>selectPlace(x),'small')));
   searchPanel.open=!current;
  }
  async function find(){
   detailPanel.hidden=true;
   const serial=++request;results.replaceChildren();out.replaceChildren(paragraph('Ricerca località…'));
   try{
    const r=await api(path+'/weather/search',{method:'POST',body:JSON.stringify({query:query.value.trim()})});
    if(!active()||serial!==request)return;
    const places=r.places||[];
    if(places.length===1){await selectPlace(places[0]);return}
    out.replaceChildren(paragraph(places.length?'Conferma la città corretta una sola volta.':'Nessuna località trovata.'));
    for(const place of places)results.append(btn(place.label,()=>selectPlace(place),'small'));
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Ricerca non disponibile'))}
  }
  async function selectPlace(place){
   const serial=++request;out.replaceChildren(paragraph('Salvataggio località…'));
   try{
    const p=await api(preferenceURL,{method:'POST',body:JSON.stringify(place)});
    if(!active()||serial!==request)return;
    setPreferences(p);results.replaceChildren();await forecast(p.selected);
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Località non salvata'))}
  }
  async function clear(){
   const serial=++request;
   try{
    const p=await api(preferenceURL,{method:'POST',body:JSON.stringify({clear:true})});
    if(!active()||serial!==request)return;
    setPreferences(p);results.replaceChildren();out.replaceChildren(paragraph('Seleziona la destinazione per attivare il meteo.'));
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Impossibile disattivare'))}
  }
  async function forecast(place){
   if(!place)return;
   detailPanel.hidden=true;detailPanel.open=false;
   const serial=++request;out.replaceChildren(paragraph('Aggiornamento previsioni…'));
   try{
    const r=await api(path+'/weather/forecast',{method:'POST',body:JSON.stringify({latitude:place.latitude,longitude:place.longitude})});
    if(!active()||serial!==request)return;
    const days=(r.days||[]).filter(d=>d.date>=m.trip.start&&d.date<=m.trip.end);
    const currentInfo=r.current||{};
    out.replaceChildren(el('div',{class:'weather-current'},[symbol(currentInfo.icon),el('div',{class:'weather-place'},[node('strong','',place.label),node('span','weather-condition',currentInfo.condition||'')]),node('strong','weather-temperature',value(currentInfo.temperature,'°C'))]));
    const allDays=(r.days||[]);
    const shown=days.length?days:allDays;
    if(!days.length)out.append(node('p','weather-notice','Date del viaggio fuori dalla previsione disponibile; prossimi giorni nella località.'));
    if(shown.length)out.append(el('div',{class:'weather-compact-days'},shown.slice(0,5).map(d=>el('div',{class:'weather-compact-day',title:d.condition||'', 'aria-label':dayFmt(d.date)+' · '+d.condition+' · '+value(d.min,'°')+' / '+value(d.max,'°')},[node('span','weather-date',dayFmt(d.date)),symbol(d.icon),node('strong','weather-range',value(d.min,'°')+'/'+value(d.max,'°'))]))));
    detailPanel.replaceChildren(node('summary','','Previsioni complete'),el('div',{class:'weather-full-content'},[paragraph(place.label),paragraph('Condizioni attuali: '+(currentInfo.condition||'')+' · '+(currentInfo.time||'').replace('T',' ')+' (ora locale)'),paragraph('Aggiornato: '+fmt(r.updated_at)),el('div',{class:'weather-days'},shown.map(d=>el('div',{class:'weather-day'},[node('strong','',dayFmt(d.date)),symbol(d.icon),paragraph(d.condition),node('strong','',value(d.min,'°')+' / '+value(d.max,'°')),paragraph('Pioggia: '+value(d.rain,'%'))])))]));
    detailPanel.hidden=false;
   }catch(e){if(active()&&serial===request)out.replaceChildren(paragraph(e.message||'Previsioni non disponibili'),btn('Riprova',()=>forecast(place),'small'))}
  }
  detailPanel.hidden=true;
  out.append(paragraph('Caricamento località…'));
  requestAnimationFrame(async()=>{
   if(!active())return;
   const serial=++request;
   try{
    const p=await api(preferenceURL);
    if(!active()||serial!==request)return;
    setPreferences(p);
    if(current)await forecast(current);
    else out.replaceChildren(paragraph('Conferma la città una sola volta: poi il meteo si aggiornerà all’apertura del viaggio.'));
   }catch(e){if(active()&&serial===request){searchPanel.open=false;out.replaceChildren(paragraph(e.message||'Preferenze meteo non disponibili'))}}
  });
  return host;
 }
 function show(root){
  const m=trip.manifest,tr=m.trip,st=trip.state;
  const now=new Date(),today=now.getFullYear()+'-'+String(now.getMonth()+1).padStart(2,'0')+'-'+String(now.getDate()).padStart(2,'0'),delta=Math.round((new Date(tr.start+'T12:00:00')-new Date(today+'T12:00:00'))/86400000);
  const status=delta>0?delta+' giorni alla partenza':today<=tr.end?'In viaggio':'Viaggio concluso';
  const hero=el('section',{class:'travel-hero'+(m.cover?' has-photo':'')},[...(m.cover?[el('img',{class:'travel-cover',src:'data:image/jpeg;base64,'+m.cover.jpeg,alt:'Copertina del viaggio'})]:[]),el('div',{class:'travel-hero-inner'},[node('div','travel-kicker','IL TUO VIAGGIO'),node('h2','',tr.title),node('p','',tr.subtitle||''),el('div',{class:'travel-hero-meta'},[node('span','travel-status',status),node('span','',dayFmt(tr.start)+' — '+dayFmt(tr.end))]),toolbar(btn('Oggi / prossima giornata',()=>{selected=m.days.find(d=>d.date>=today)?.date||m.days[0]?.date;switchTab('giornata')},'primary'),btn('Cambia copertina',coverEditor,'small'))]),...(m.cover?[el('div',{class:'travel-credit'},[m.cover.credit||'',m.cover.license?' · '+m.cover.license:'',safeLink(m.cover.source,'Fonte')])]:[])]);
  root.append(hero,tripCountdown(m));
  const header=el('nav',{class:'travel-tabs'},[...[['panoramica','Panoramica'],['giornata','Roadmap'],['prenotazioni','Prenotazioni'],['guide','Guide'],['timeline','Diario di bordo'],['spese','Budget'],['documenti','Documenti']].map(([k,l])=>btn(l,()=>switchTab(k),tab===k?'primary':'small')),el('a',{class:'btn small',href:'api/personal/trips/'+encodeURIComponent(tr.id)+'/export',download:'',text:'Esporta ZIP'})]);
  root.append(header);
  if(tab==='panoramica'){
   const next=m.days.find(d=>d.date>=today)||m.days[0];
   const nextCard=()=>{const stop=(next?.route_points||[]).find(p=>!p.reached&&resolveRoadPoint(p));const loc=stop&&resolveRoadPoint(stop);return card('Prossima destinazione',paragraph(next?dayFmt(next.date)+' · '+[next.place,next.headline].filter(Boolean).join(' — '):'Da pianificare'),loc?locationLine(loc):paragraph(next?.description),btn('Apri Roadmap',()=>{selected=next?.date;switchTab('giornata')},'primary'))};
   const classicNext=nextCard();classicNext.classList.add('classic-weather-next');
   const eleganceNext=nextCard();eleganceNext.classList.add('elegance-extra');
   const budget=budgetSummary(m),timeline=plannedTimeline(m);budget.classList.add('elegance-extra');timeline.classList.add('elegance-extra');
   const widgets=el('div',{class:'travel-grid weather-overview-grid'},[el('div',{class:'weather-overview-left'},[budget,weatherCard(m)]),timeline,classicNext]);
   root.append(widgets);
   const policies=m.bookings.filter(b=>bookingKind(b)==='insurance'||((!b.kind||b.kind==='other')&&/assicurazion|polizza|insurance/i.test(String(b.type||''))));
   if(policies.length)root.append(el('section',{class:'travel-insurance-quick'},[el('span',{class:'travel-booking-icon'},[bookingIcon('shield')]),el('div',{class:'travel-template-copy'},[node('strong','','Assicurazione viaggio'),paragraph('Polizze e contatti di assistenza a portata di mano')]),...policies.map(b=>toolbar(...bookingDocs(b).map(a=>doc(a.file,a.label)),btn('Apri '+b.title,()=>{focusBooking=b.id;switchTab('prenotazioni')},'small')))]));
   const all=m.days.flatMap(d=>d.checks),checked=Object.values(st.checks).reduce((a,x)=>a+x.length,0);
   root.append(el('div',{class:'travel-metrics'},[[m.days.length,'Giornate','giornata'],[m.bookings.length,'Prenotazioni','prenotazioni'],[allDocs(m).size,'Documenti','documenti'],[checked+'/'+all.length,'Checklist','giornata']].map(([n,l,k])=>el('button',{class:'travel-metric',onclick:()=>switchTab(k)},[node('strong','',String(n)),node('span','',l)]))));
   root.append(el('div',{class:'travel-grid travel-overview-actions'},[eleganceNext,card('Organizza in pochi passaggi',paragraph('Parti da una conferma di prenotazione, da un PDF o da un testo.'),toolbar(btn('Acquisisci con AI',aiEditor,'primary'),btn('+ Prenotazione',()=>bookingEdit({},-1),'small')),btn('Aggiungi spesa',()=>expenseEditor(),'small')),card('Guide per il viaggio',...m.guides.slice(0,4).map(g=>el('div',{class:'travel-mini'},[node('strong','',g.title),doc(g.doc,'PDF')])),btn('Tutte le guide',()=>switchTab('guide'),'small')),card('Prenotazioni',...m.bookings.slice(0,4).map(b=>el('div',{class:'travel-mini'},[node('strong','',b.title),navLink(b)])),btn('Tutte le prenotazioni',()=>switchTab('prenotazioni'),'small'))]));
  }else if(tab==='timeline'){
   timelineView(root,tr);
  }else if(tab==='spese'){
   root.append(...budgetCards(m));const bookingCosts=bookingCostCard(m);if(bookingCosts)root.append(bookingCosts);
   for(const [i,e] of (m.expenses||[]).entries())root.append(card(e.title,paragraph([e.date?dayFmt(e.date):'',e.category,e.currency+' '+e.amount,e.status||'Da verificare',e.notes].filter(Boolean).join(' · ')),paragraph(m.bookings.find(b=>b.id===e.booking_id)?.title||''),paragraph(e.fx_source?e.fx_source+' · '+e.fx_date:''),toolbar(doc(e.doc),btn('Modifica',()=>expenseEditor(e,i),'small'),btn('Elimina',()=>deleteExpense(i),'small'))));
  }else if(tab==='prenotazioni'){
   root.append(toolbar(btn('+ Prenotazione',()=>bookingEdit({},-1),'primary'),btn('Acquisisci con AI',aiEditor,'primary'),btn('Gestisci tipologie',templateManager,'small')));
   for(const [i,b] of m.bookings.entries()){const item=card(b.title,spotPhoto(m.travel_photos?.['booking:'+b.id]),paragraph([b.type,b.date,b.status,b.ref,b.place,b.price].filter(Boolean).join(' · ')),lines(b.lines),lines(b.template_label?(b.fields||[]).filter(([,v])=>String(v).trim()):b.fields),...(b.locations||[]).map(locationLine),toolbar(...bookingDocs(b).map(a=>doc(a.file,a.label)),btn('Gestisci PDF ('+bookingDocs(b).length+')',()=>manageBookingDocs(b),'small'),navLink(b),safeLink(b.source,'Fonte'),safeLink(b.extraLink,b.extraLabel||'Link'),btn('Gestisci luoghi',()=>geoEditor(b,i),'small'),btn('Foto della tappa',()=>coverEditor('booking:'+b.id,b.place||b.title),'small'),btn('Modifica',()=>bookingEdit(b,i),'small')));if(bookingKind(b)==='flight')item.append(btn('Apri prenotazione · Stato volo',()=>flightDetail(b),'primary'));root.append(item);if(focusBooking===b.id){focusBooking='';requestAnimationFrame(()=>{if(item.isConnected)item.scrollIntoView({block:'start'})})}}
  }else if(tab==='guide'){
   root.append(toolbar(btn('+ Guida',()=>guideEdit({},-1),'primary')));
   for(const [i,g] of m.guides.entries())root.append(card(g.title,paragraph([g.category,g.severity,g.summary].filter(Boolean).join(' · ')),lines(g.items),toolbar(doc(g.doc),...(g.links||[]).map(l=>safeLink(l.url,l.label)),btn('Modifica',()=>guideEdit(g,i),'small'))));
  }else if(tab==='documenti'){
   const file=el('input',{type:'file',accept:'.pdf',class:'field'});
   root.append(card('Aggiungi PDF',toolbar(file,btn('Carica',async()=>{if(!file.files[0])return;const f=new FormData();f.append('file',file.files[0]);try{await api(path+'/trips/'+encodeURIComponent(tr.id)+'/documents',{method:'POST',body:f});await load(tr.id);tab='documenti';render(main)}catch(e){report(e)}},'primary'))));
   const docs=allDocs(m);
   for(const [name,title] of docs)root.append(card(title,paragraph(name),toolbar(doc(name),btn('Sostituisci PDF',()=>replaceDocument(name),'small'))));
  }else{
   const d=m.days.find(x=>x.date===selected)||m.days[0];if(!d)return;
   root.append(el('div',{class:'travel-days'},m.days.map(day=>btn(dayFmt(day.date),()=>{selected=day.date;render(main)},day.date===d.date?'primary':'small'))));
   root.append(card([d.date,d.place,d.headline].filter(Boolean).join(' · '),spotPhoto(m.travel_photos?.['day:'+d.date]),paragraph(d.description),toolbar(btn('Foto della giornata',()=>coverEditor('day:'+d.date,d.place||d.headline),'small'),btn('Modifica giornata',()=>dayEdit(d),'small'),btn('+ Evento',()=>eventEdit(d,{},-1),'primary'))));
   root.append(roadmapLocations(d),roadmapMap(d),routeCard(d),roadmapDirectory());const schedule=bookingSchedule(d);if(schedule)root.append(schedule);
   const timeline=el('div',{class:'travel-timeline'});root.append(timeline);
   for(const [i,e] of d.events.entries()){
    const b=m.bookings.find(x=>x.id===e.bid),g=m.guides.find(x=>x.id===e.gid);
    const docs=toolbar(...(b?bookingDocs(b).map(a=>doc(a.file,a.label)):[]),b&&safeLink(b.source,'Fonte'),b&&safeLink(b.extraLink,b.extraLabel||'Link'),g&&doc(g.doc,'PDF guida'),g&&btn('Guide',()=>{tab='guide';render(main)},'small'));
    const fold=docs.childElementCount?el('details',{class:'roadmap-documents'},[el('summary',{text:'Documenti e guide'}),docs]):null;
    timeline.append(card([e.time,b?.title||e.title].filter(Boolean).join(' · '),b?paragraph('Prenotazione collegata · '+(b.date||'')+' · '+(b.status||'')):null,paragraph([b&&e.title!==b.title?e.title:'',e.type,e.warning?'ATTENZIONE':'',e.details].filter(Boolean).join(' · ')),...(b?.locations||[]).map(locationLine),toolbar(b&&!(b.locations||[]).length?navLink(b):null,btn('Modifica',()=>eventEdit(d,e,i),'small')),fold))
   }
   const checks=card('Checklist');for(const [i,c] of d.checks.entries()){
    const cb=el('input',{type:'checkbox',checked:(st.checks[d.date]||[]).includes(i)});cb.addEventListener('change',()=>save(t=>{const a=new Set(t.state.checks[d.date]||[]);cb.checked?a.add(i):a.delete(i);t.state.checks[d.date]=[...a]}).catch(report));checks.append(el('label',{class:'rowtask'},[cb,c]))
   }
   checks.append(btn('+ Voce',()=>editor('Nuovo promemoria',[['text','Testo','']],v=>save(t=>t.manifest.days.find(x=>x.date===d.date).checks.push(v.text))),'small'));root.append(checks);
   const original=st.notes[d.date]||'',draft=dayNoteDrafts.get(d.date);
   const notes=el('textarea',{class:'field',rows:'5','data-nextdo-day-note':'',value:draft?.text??original});
   const hint=paragraph(draft?'Modifiche non salvate.':'');hint.setAttribute('aria-live','polite');
   notes.addEventListener('input',()=>{
    const base=dayNoteDrafts.get(d.date)?.base??original;
    if(notes.value===original)dayNoteDrafts.delete(d.date);else dayNoteDrafts.set(d.date,{text:notes.value,base});
    hint.textContent=dayNoteDrafts.has(d.date)?'Modifiche non salvate.':'';
   });
   const saveNote=btn('Salva note',async()=>{
    if(busy||!trip)return;
    const pending=dayNoteDrafts.get(d.date),text=notes.value;
    if(pending&&pending.base!==(trip.state.notes[d.date]||'')&&!confirm('La nota salvata è cambiata su un altro dispositivo. Sostituirla con la tua bozza?'))return;
    busy=true;notes.disabled=true;saveNote.disabled=true;
    try{await save(t=>{t.state.notes[d.date]=text},()=>dayNoteDrafts.delete(d.date))}catch(e){report(e)}finally{busy=false;notes.disabled=false;saveNote.disabled=false}
   },'primary');
   root.append(card('Note della giornata',notes,hint,saveNote));
  }
 }
 function goBack(){
  if(busy)return true;
  if(section!=='trips'){if(section!=='home'){section='home';render(main);return true}return false}
  if(trip&&tab!=='panoramica'){
   tab='panoramica';render(main);return true;
  }
  if(trip){if(canLeave()){trip=null;render(main)}return true}
  section='home';render(main);return true;
 }
 function openCreate(kind,day=''){
  if(kind==='note')day='';
  if(busy||S.view!=='personal'||!main?.isConnected)return;
  if(unlocked){editItem(kind,day?{due_at:day}:{},{stay:true});return}
  pendingCreate={kind,day};section='home';trip=null;render(main);
 }
 async function personalResults(query,alerts=false){
  if(busy||S.view!=='personal'||document.querySelector('.modalback'))return;
  if(!unlocked){msg('Sblocca prima l’Area Personale con il PIN.',true);return}
  const token=generation;
  const {box,back}=modal(alerts?'Avvisi · Area Personale':'Ricerca · Area Personale');back.setAttribute('data-personal-modal','');
  const results=el('div',{class:'search-results','aria-live':'polite'},[paragraph('Caricamento…')]);
  box.append(paragraph(alerts?'Impegni urgenti, da verificare o in scadenza nei prossimi 7 giorni. Non è lo storico delle notifiche push.':'Titolo e descrizione, anche degli impegni completati.'),results,btn('Chiudi',()=>back.remove(),'small'));
  try{
   const data=await api(path+'/items');if(token!==generation||!back.isConnected||!unlocked)return;
   const q=normalizedSearch(query);
   const matches=data.items.filter(x=>alerts?x.kind!=='note'&&x.status!=='done'&&(x.status==='review'||x.priority==='urgent'||(x.due_at&&x.due_at.slice(0,10)<=dayOffset(6))):normalizedSearch(x.title+' '+x.description).includes(q));
   results.replaceChildren(paragraph(matches.length+' risultati'));
   for(const x of matches)results.append(el('button',{type:'button',class:'personal-item-row',onclick:()=>{back.remove();editItem(x.kind,x,{stay:true})}},[node('strong','',x.title),node('span','sub',fmt(x.due_at)+' · '+({todo:'Da fare',review:'Da verificare',done:'Completato'}[x.status]||x.status))]));
  }catch(e){if(token===generation&&back.isConnected)results.replaceChildren(paragraph(e.message))}
 }
 return {render,lock,suspend,goBack,canLeave,openCreate,searchItems:q=>personalResults(q),showAlerts:()=>personalResults('',true),creationDay:()=>section==='home'&&unlocked?personalCalendarState?.day||'':'',isBusy:()=>busy};
})();
