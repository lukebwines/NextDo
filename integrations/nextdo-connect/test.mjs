import assert from 'node:assert/strict';
import worker from './src/worker.mjs';

async function rpc(method, params, env = {CONNECT_DEMO_MODE:'1'}) {
  const request = new Request('https://nextdo-connect.example/mcp', {
    method: 'POST', headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({jsonrpc:'2.0', id: 1, method, params}),
  });
  return (await worker.fetch(request, env)).json();
}
const discover = (await rpc('server/discover')).result;
assert.deepEqual(discover.supportedVersions, ['2026-07-28']);
const listed = (await rpc('tools/list')).result.tools;
assert.equal(listed.length, 8);
const tripTools = ['elenca_prenotazioni', 'consulta_budget', 'elenca_documenti'];
for (const tool of listed) {
  assert.equal(tool.annotations.readOnlyHint, true);
  const args = tripTools.includes(tool.name) ? {trip_id: 'demo-torino'} : tool.name === 'cerca' ? {query: 'museo'} : {};
  const {result} = await rpc('tools/call', {name: tool.name, arguments: args});
  assert.equal(JSON.parse(result.content[0].text).source, 'Dati sintetici');
  assert.equal(result.isError, undefined);
}
const invalid = await rpc('tools/call', {name: 'elenca_scadenze', arguments: {from: '2030-02-31'}});
assert.equal(invalid.result.isError, true);
const professionale = await rpc('tools/call', {name: 'elenca_scadenze', arguments: {area: 'professionale'}});
assert.equal(professionale.result.isError, true);
const disconnected = await rpc('tools/call', {name:'elenca_scadenze',arguments:{}}, {});
assert.equal(disconnected.result.isError, true);
const write = await rpc('tools/call', {name: 'crea_scadenza', arguments: {}});
assert.equal(write.error.code, -32602);
console.log('NextDo Connect: 8 strumenti sintetici, errori di validazione e sola lettura verificati.');

const env = {
  CONNECT_UPSTREAM_ORIGIN: 'https://nextdo.example', CONNECT_OWNER_ID: 'synthetic-owner',
  CONNECT_PERSONAL_READ: 'synthetic-personal', CONNECT_PROFESSIONAL_READ: 'synthetic-work',
};
const originalFetch = globalThis.fetch;
const calls = [];
globalThis.fetch = async (target, options) => {
  calls.push({target, options});
  return Response.json({items: [{title: 'Scadenza sintetica da NextDo'}]});
};
async function liveCall(owner, args, current = env) {
  const request = new Request('https://connect.example/mcp', {method:'POST',
    headers: owner ? {'oai-authenticated-user-id': owner} : {},
    body: JSON.stringify({jsonrpc:'2.0', id: 2, method:'tools/call', params:{name:'elenca_scadenze', arguments:args}}),
  });
  return (await (await worker.fetch(request, current)).json()).result;
}
try {
  assert.equal((await liveCall(null, {})).isError, true);
  assert.equal((await liveCall('different-owner', {})).isError, true);
  assert.equal(calls.length, 0);
  const result = await liveCall('synthetic-owner', {area: 'professional', from: '2030-05-01'});
  assert.equal(JSON.parse(result.content[0].text).source, 'NextDo');
  assert.equal(calls[0].target.href, 'https://nextdo.example/api/connect/v1/elenca_scadenze?area=professional&from_date=2030-05-01');
  assert.equal(calls[0].options.headers.Authorization, 'Bearer synthetic-work');
  assert.equal(calls[0].options.redirect, 'error');
  assert.equal((await liveCall('synthetic-owner', {}, {...env, CONNECT_PERSONAL_READ: ''})).isError, true);
  assert.equal((await liveCall('synthetic-owner', {}, {...env, CONNECT_UPSTREAM_ORIGIN: 'http://nextdo.example'})).isError, true);
  assert.equal(calls.length, 1);
  globalThis.fetch = async () => new Response(null, {status: 401});
  assert.match((await liveCall('synthetic-owner', {})).content[0].text, /revocata/);
} finally { globalThis.fetch = originalFetch; }
console.log('NextDo Connect: inoltro HTTPS, identità del Site e credenziali per area verificati.');
