'use strict';

const proposalToken = location.hash.slice(1);
history.replaceState(null, '', location.pathname);
const notice = document.getElementById('status');
const details = document.getElementById('details');
const confirmButton = document.getElementById('confirm');
const reloadButton = document.getElementById('reload');
const labels = {
  create_deadline: 'Crea una scadenza',
  reschedule_appointment: 'Riprogramma un appuntamento',
  complete_task: 'Completa un’attività',
};
let busy = false;

function detail(label, value) {
  const name = document.createElement('dt');
  const content = document.createElement('dd');
  name.textContent = label;
  content.textContent = value ?? '—';
  details.append(name, content);
}

async function request(action) {
  if (busy) return;
  busy = true;
  confirmButton.disabled = true;
  reloadButton.disabled = true;
  try {
    if (!/^[A-Za-z0-9_-]{43}$/.test(proposalToken)) throw Error('Link della proposta mancante o non valido');
    const csrf = await fetch('/api/csrf', {cache:'no-store'});
    if (!csrf.ok) throw Error('Sessione non disponibile');
    const response = await fetch('/api/personal/connect/proposals/' + action, {
      method:'POST', cache:'no-store', headers:{
        'Content-Type':'application/json', 'X-NextDo-CSRF':(await csrf.json()).csrf,
      }, body:JSON.stringify({token:proposalToken}),
    });
    const data = await response.json();
    if (!response.ok) throw Error(typeof data.detail === 'string' ? data.detail : 'Proposta non disponibile');
    details.replaceChildren();
    details.hidden = true;
    if (action === 'confirm') {
      notice.textContent = 'Operazione applicata. Identificativo impegno ' + data.item_id + '.';
      return;
    }
    notice.textContent = 'Controlla i dati prima di confermare.';
    detail('Operazione', labels[data.action]);
    detail('Area', data.area === 'professional' ? 'Professionale' : 'Personale');
    if (data.current) {
      detail('Impegno', data.current.title);
      detail('Data e ora attuali', data.current.due_at);
      detail('Stato attuale', data.current.status);
    }
    if (data.changes.title) detail('Titolo proposto', data.changes.title);
    if (data.changes.due_at) detail('Nuova data e ora', data.changes.due_at);
    if (data.changes.status) detail('Nuovo stato', 'Completata');
    detail('Proposta valida fino alle', new Date(data.expires * 1000).toLocaleTimeString('it-IT'));
    details.hidden = false;
    confirmButton.disabled = false;
  } catch (error) {
    details.hidden = true;
    notice.textContent = error.message;
  } finally {
    busy = false;
    reloadButton.disabled = false;
  }
}
reloadButton.addEventListener('click', () => request('preview'));
confirmButton.addEventListener('click', () => request('confirm'));
request('preview');
