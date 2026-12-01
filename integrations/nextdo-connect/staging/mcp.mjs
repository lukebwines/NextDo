import assert from 'node:assert/strict';
import {createInterface} from 'node:readline';
import worker from '../src/worker.mjs';

const origin = 'https://nextdo.staging.invalid';
const lines = createInterface({input: process.stdin, crlfDelay: Infinity});
const input = lines[Symbol.asyncIterator]();
const config = JSON.parse((await input.next()).value);

async function local(method, url, fields = {}) {
  process.stdout.write(JSON.stringify({method, url, ...fields}) + '\n');
  const message = await input.next();
  if (message.done) throw new Error('Canale ASGI chiuso');
  return JSON.parse(message.value);
}

globalThis.fetch = async (url, options) => {
  const result = await local(options.method ?? 'GET', String(url), {headers: options.headers});
  return Response.json(result.body, {status: result.status});
};

const env = {CONNECT_UPSTREAM_ORIGIN: origin, CONNECT_OWNER_ID: 'collaudatore',
  CONNECT_PERSONAL_READ: config.tokens.personal, CONNECT_PROFESSIONAL_READ: config.tokens.professional};
const writeActions = new Set(['create_deadline', 'edit_appointment', 'complete_task']);

async function stagingMcp(request) {
  const rpc = await request.clone().json();
  const action = rpc.params?.name;
  if (rpc.method !== 'tools/call' || !writeActions.has(action)) return worker.fetch(request, env);
  if (request.headers.get('oai-authenticated-user-id') !== env.CONNECT_OWNER_ID) {
    return Response.json({jsonrpc:'2.0', id:rpc.id, result:{isError:true}});
  }
  const result = await local('POST', origin + '/api/connect/v1/staging/proposals', {
    headers:{Authorization: 'Bearer ' + config.write_token},
    body:{...rpc.params.arguments, action},
  });
  return Response.json({jsonrpc:'2.0', id:rpc.id, result:{
    isError: result.status !== 201,
    content:[{type:'text', text:JSON.stringify(result.body)}],
  }});
}

async function call(name, args = {}, owner = 'collaudatore') {
  const response = await stagingMcp(new Request(origin + '/mcp', {
    method:'POST', headers:{'oai-authenticated-user-id':owner},
    body:JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/call',params:{name,arguments:args}}),
  }));
  return (await response.json()).result;
}

async function read(name, args) {
  const result = await call(name, args);
  assert.notEqual(result.isError, true);
  const payload = JSON.parse(result.content[0].text);
  assert.equal(payload.source, 'NextDo');
  return payload.data;
}

async function proposal(action, args) {
  const result = await call(action, args);
  assert.equal(result.isError, false);
  const data = JSON.parse(result.content[0].text);
  assert.equal(data.state, 'pending_confirmation');
  return origin + '/api/personal/connect/staging/proposals/' + data.proposal_id + '/confirm';
}

try {
  assert.equal((await call('elenca_attivita', {}, 'estraneo')).isError, true);
  for (const [name,args] of [
    ['elenca_scadenze', {}], ['elenca_appuntamenti', {}], ['elenca_attivita', {}],
    ['cerca', {query:'sintetic'}], ['elenca_viaggi', {}], ['elenca_prenotazioni', {trip_id:config.trip}],
    ['consulta_budget', {trip_id:config.trip}], ['elenca_documenti', {trip_id:config.trip}],
  ]) await read(name, args);
  assert.equal((await read('elenca_attivita', {area:'professional'})).items[0].title, 'Impegno di lavoro sintetico');

  const denied = await local('POST', origin + '/api/connect/v1/staging/proposals', {
    headers:{Authorization:'Bearer ' + config.tokens.personal}, body:{action:'create_deadline'},
  });
  assert.equal(denied.status, 401);
  assert.equal((await call('create_deadline', {}, 'estraneo')).isError, true);

  const deadline = await proposal('create_deadline', {title:'Scadenza di collaudo', due_at:'2031-02-03'});
  assert.equal((await local('CONFIRM', deadline)).status, 403);
  assert.deepEqual((await read('elenca_scadenze')).items, []);
  assert.equal((await local('CONFIRM', deadline, {approve:true})).body.state, 'applied');
  assert.equal((await local('CONFIRM', deadline, {approve:true})).status, 404);
  assert.equal((await read('elenca_scadenze')).items[0].title, 'Scadenza di collaudo');

  const appointment = await proposal('edit_appointment', {
    item_id:config.appointment, title:'Appuntamento riprogrammato', due_at:'2031-02-04T11:30',
  });
  assert.equal((await read('elenca_appuntamenti')).items[0].due_at, '2031-02-02T10:00');
  assert.equal((await local('CONFIRM', appointment, {approve:true})).body.state, 'applied');
  assert.equal((await read('elenca_appuntamenti')).items[0].due_at, '2031-02-04T11:30');

  const task = await proposal('complete_task', {item_id:config.task});
  assert.equal((await read('elenca_attivita')).items[0].status, 'todo');
  assert.equal((await local('CONFIRM', task, {approve:true})).body.state, 'applied');
  assert.equal((await read('elenca_attivita', {status:'done'})).items[0].id, config.task);
  process.stdout.write(JSON.stringify({done:'PASS · 8 letture MCP, 3 scritture di collaudo con conferma, separazione credenziali e protezione dal riuso.'}) + '\n');
} finally {
  lines.close();
  process.stdin.pause();
}
