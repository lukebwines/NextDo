import assert from 'node:assert/strict';
import worker from './src/worker.mjs';

async function rpc(method, params) {
  const request = new Request('https://nextdo-connect.example/mcp', {
    method: 'POST', headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({jsonrpc:'2.0', id: 1, method, params}),
  });
  return (await worker.fetch(request)).json();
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
const write = await rpc('tools/call', {name: 'crea_scadenza', arguments: {}});
assert.equal(write.error.code, -32602);
console.log('NextDo Connect: 8 strumenti sintetici, errori di validazione e sola lettura verificati.');
