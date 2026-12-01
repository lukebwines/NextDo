import assert from 'node:assert/strict';
import {createInterface} from 'node:readline';
import worker from '../src/worker.mjs';

const lines = createInterface({input: process.stdin, crlfDelay: Infinity});
const input = lines[Symbol.asyncIterator]();
const config = JSON.parse((await input.next()).value);
const origin = config.origin || 'https://nextdo.staging.invalid';

async function local(method, url, fields = {}) {
  process.stdout.write(JSON.stringify({method, url, ...fields}) + '\n');
  const message = await input.next();
  if (message.done) throw new Error('Canale ASGI chiuso');
  return JSON.parse(message.value);
}

if (config.transport !== 'https') globalThis.fetch = async (url, options) => {
  const result = await local(options.method ?? 'GET', String(url), {
    headers: options.headers, body: options.body ? JSON.parse(options.body) : undefined,
  });
  return Response.json(result.body, {status: result.status});
};

const env = {CONNECT_UPSTREAM_ORIGIN: origin, CONNECT_OWNER_ID: 'collaudatore',
  CONNECT_PERSONAL_READ: config.tokens.personal, CONNECT_PROFESSIONAL_READ: config.tokens.professional,
  CONNECT_PERSONAL_WRITE: config.writes.personal, CONNECT_PROFESSIONAL_WRITE: config.writes.professional};

async function rpc(method, params, owner = 'collaudatore', configuration = env) {
  const response = await worker.fetch(new Request(origin + '/mcp', {
    method:'POST', headers:{'oai-authenticated-user-id':owner},
    body:JSON.stringify({jsonrpc:'2.0',id:1,method,params}),
  }), configuration);
  return (await response.json()).result;
}
const call = (name, args, owner, configuration) => rpc('tools/call', {name,arguments:args}, owner, configuration);

async function data(name, args) {
  const result = await call(name, args);
  assert.notEqual(result.isError, true, result.content?.[0]?.text);
  const payload = JSON.parse(result.content[0].text);
  assert.equal(payload.source, 'NextDo');
  return payload.data;
}

async function propose(name, args) {
  const proposal = await data(name, args);
  assert.equal(proposal.state, 'pending_confirmation');
  assert.equal(proposal.area, args.area);
  assert.ok(!Object.hasOwn(proposal,'confirmation_token'));
  const link = new URL(proposal.confirmation_url);
  assert.equal(link.origin, origin);
  assert.equal(link.pathname, '/connect/confirm');
  assert.equal(link.search, '');
  return {proposal,token:link.hash.slice(1)};
}

const decision = (operation, token, approve = true) => local(
  'CONFIRM', origin + '/api/personal/connect/proposals/' + operation, {body:{token},approve},
);

try {
  assert.equal((await rpc('server/discover')).supportedVersions.length, 1);
  assert.equal((await rpc('tools/list')).tools.length, 11);
  assert.equal((await call('elenca_attivita', {}, 'estraneo')).isError, true);
  assert.equal((await call('elenca_attivita', {}, undefined, {...env,CONNECT_PERSONAL_READ:'invalid-synthetic-token'})).isError,true);
  assert.equal((await call('elenca_attivita', {}, undefined, {...env,CONNECT_UPSTREAM_ORIGIN:origin.replace('https:','http:')})).isError,true);
  for (const [name,args] of [
    ['elenca_scadenze', {from:'2031-02-01',to:'2031-02-07'}],
    ['elenca_appuntamenti', {from:'2031-02-01',to:'2031-02-07'}],
    ['elenca_attivita', {}], ['cerca', {query:'sintetic'}],
    ['elenca_viaggi', {}], ['elenca_prenotazioni', {trip_id:config.trip}],
    ['consulta_budget', {trip_id:config.trip}], ['elenca_documenti', {trip_id:config.trip}],
  ]) await data(name, args);
  assert.equal((await data('elenca_attivita', {area:'professional',status:'todo'})).items[0].title, 'Impegno di lavoro sintetico');
  assert.equal((await call('proponi_completamento', {area:'personal',item_id:config.task}, 'estraneo')).isError, true);
  assert.equal((await call('proponi_completamento', {area:'personal',item_id:config.task}, undefined,
    {...env,CONNECT_PERSONAL_WRITE:config.tokens.personal})).isError, true);
  assert.equal((await call('proponi_completamento', {area:'professional',item_id:config.work_task}, undefined,
    {...env,CONNECT_PROFESSIONAL_WRITE:config.writes.personal})).isError, true);

  for (const area of ['personal','professional']) {
    const title = 'Scadenza di collaudo ' + area;
    const find = rows => rows.items.find(item => item.title === title);
    const deadline = await propose('proponi_scadenza', {area,title,due_at:'2031-02-15'});
    assert.equal(deadline.proposal.changes.title,title);
    assert.equal((await decision('preview',deadline.token)).body.changes.title,title);
    assert.equal((await decision('confirm',deadline.token,false)).status,403);
    assert.equal(find(await data('elenca_scadenze',{area})), undefined);
    assert.equal((await decision('confirm',deadline.token)).body.state,'applied');
    assert.equal((await decision('confirm',deadline.token)).status,404);
    assert.ok(find(await data('elenca_scadenze',{area})));

    const itemId = area === 'personal' ? config.appointment : config.work_appointment;
    const old = (await data('elenca_appuntamenti',{area})).items.find(item => item.id === itemId);
    const appointment = await propose('proponi_riprogrammazione',{area,item_id:itemId,due_at:'2031-02-02T11:00'});
    assert.equal(appointment.proposal.current.due_at,old.due_at);
    assert.equal((await data('elenca_appuntamenti',{area})).items.find(item => item.id === itemId).due_at,old.due_at);
    assert.equal((await decision('confirm',appointment.token)).body.state,'applied');
    assert.equal((await data('elenca_appuntamenti',{area})).items.find(item => item.id === itemId).due_at,'2031-02-02T11:00');

    const taskId = area === 'personal' ? config.task : config.work_task;
    const task = await propose('proponi_completamento',{area,item_id:taskId});
    assert.equal(task.proposal.current.status,'todo');
    assert.ok((await data('elenca_attivita',{area,status:'todo'})).items.some(item => item.id === taskId));
    assert.equal((await decision('confirm',task.token)).body.state,'applied');
    assert.ok((await data('elenca_attivita',{area,status:'done'})).items.some(item => item.id === taskId));
  }
  process.stdout.write(JSON.stringify({done:'PASS · 8 letture e 3 operazioni su entrambe le aree con il Worker distribuibile e le API NextDo · '+(config.transport==='https'?'HTTPS locale reale':'ASGI isolato')}) + '\n');
} finally {
  lines.close();
  process.stdin.pause();
}
