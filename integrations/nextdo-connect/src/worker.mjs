const text = (value) => [{type: 'text', text: JSON.stringify(value)}];
const tripId = {type: 'string', minLength: 1, maxLength: 60};
const query = {type: 'string', minLength: 1, maxLength: 120};
const date = {type: 'string', format: 'date', pattern: '^\\d{4}-\\d{2}-\\d{2}$'};
const status = {type: 'string', enum: ['todo', 'review', 'doing', 'waiting', 'done']};
const area = {type: 'string', enum: ['personal', 'professional']};

// Synthetic records exercise the tools before connecting an authorized NextDo account.
const agenda = [
  {id: 1, kind: 'deadline', title: 'Rinnovare la tessera della biblioteca', due_at: '2030-05-03', status: 'todo'},
  {id: 2, kind: 'appointment', title: 'Visita al museo', due_at: '2030-05-04T15:00:00', status: 'todo'},
  {id: 3, kind: 'task', title: 'Preparare lo zaino', due_at: null, status: 'done'},
];
const trips = [{id: 'demo-torino', title: 'Fine settimana a Torino', start: '2030-05-04', end: '2030-05-05'}];
const bookings = [{id: 'demo-museo', trip_id: 'demo-torino', title: 'Ingresso al museo', date: '2030-05-04', type: 'biglietto'}];
const documents = [{id: 'demo-itinerario', trip_id: 'demo-torino', title: 'Itinerario di esempio', media_type: 'application/pdf'}];
const expenses = [{id: 'demo-spesa', trip_id: 'demo-torino', title: 'Biglietto museo', amount: 12, currency: 'EUR'}];

function define(name, description, properties, run, required = []) {
  return {definition: {name, description, inputSchema: {type: 'object', properties, required, additionalProperties: false},
    annotations: {readOnlyHint: true, destructiveHint: false, idempotentHint: true, openWorldHint: false}}, run};
}
function personalAgenda(kind) {
  return (args) => agenda.filter((item) => {
    const day = item.due_at?.slice(0, 10);
    return item.kind === kind && (!args.status || item.status === args.status) &&
      (!args.from || (day && day >= args.from)) && (!args.to || (day && day <= args.to));
  });
}
const byTrip = (records) => ({trip_id: id}) => {
  if (!trips.some((trip) => trip.id === id)) throw new Error('Viaggio di prova non trovato.');
  return records.filter((record) => record.trip_id === id);
};
const filters = {from: date, to: date, status, area};
const tools = [
  define('elenca_scadenze', 'Elenca le scadenze.', filters, personalAgenda('deadline')),
  define('elenca_appuntamenti', 'Elenca gli appuntamenti.', filters, personalAgenda('appointment')),
  define('elenca_attivita', 'Elenca le attività e il loro stato.', filters, personalAgenda('task')),
  define('cerca', 'Cerca nel titolo degli impegni e dei viaggi.', {query, area}, ({query: term}) => {
    return [...agenda, ...trips, ...bookings].filter(({title}) => title.toLocaleLowerCase('it').includes(term.trim().toLocaleLowerCase('it')));
  }, ['query']),
  define('elenca_viaggi', 'Elenca i viaggi personali.', {}, () => trips),
  define('elenca_prenotazioni', 'Elenca le prenotazioni del viaggio.', {trip_id: tripId}, byTrip(bookings), ['trip_id']),
  define('consulta_budget', 'Mostra budget e spese del viaggio.', {trip_id: tripId}, (args) => {
    const items = byTrip(expenses)(args);
    return {budget: 90, total: items.reduce((sum, item) => sum + item.amount, 0), currency: 'EUR', expenses: items};
  }, ['trip_id']),
  define('elenca_documenti', 'Elenca i metadati dei documenti del viaggio.', {trip_id: tripId}, byTrip(documents), ['trip_id']),
];

function validate(args, schema) {
  if (!args || typeof args !== 'object' || Array.isArray(args)) throw new Error('Parametri non validi.');
  for (const name of schema.required) {
    if (!Object.hasOwn(args, name)) throw new Error(`Parametro richiesto: ${name}.`);
  }
  for (const [name, value] of Object.entries(args)) {
    const rule = Object.hasOwn(schema.properties, name) ? schema.properties[name] : null;
    if (!rule || typeof value !== 'string' || value.length > (rule.maxLength ?? 120) || !value.trim() ||
      (rule.enum && !rule.enum.includes(value)) || (rule.pattern && !new RegExp(rule.pattern).test(value))) {
      throw new Error(`Parametro non valido: ${name}.`);
    }
    if (rule.format === 'date') {
      const parsed = new Date(value + 'T00:00:00Z');
      if (!Number.isFinite(parsed.getTime()) || parsed.toISOString().slice(0, 10) !== value) throw new Error('Data non valida.');
    }
  }
  if (args.from && args.to && args.from > args.to) throw new Error('Intervallo di date non valido.');
}

function liveConfigured(env) {
  return Boolean(env.CONNECT_UPSTREAM_ORIGIN || env.CONNECT_OWNER_ID || env.CONNECT_PERSONAL_READ || env.CONNECT_PROFESSIONAL_READ);
}

async function callUpstream(name, args, request, env) {
  if (!env.CONNECT_OWNER_ID || request.headers.get('oai-authenticated-user-id') !== env.CONNECT_OWNER_ID) {
    throw new Error('Accesso al Site privato richiesto.');
  }
  const selectedArea = args.area || 'personal';
  const token = selectedArea === 'professional' ? env.CONNECT_PROFESSIONAL_READ : env.CONNECT_PERSONAL_READ;
  if (!token || !env.CONNECT_UPSTREAM_ORIGIN) throw new Error('Area NextDo non collegata.');
  let origin;
  try { origin = new URL(env.CONNECT_UPSTREAM_ORIGIN); } catch { throw new Error('Server NextDo non configurato.'); }
  if (origin.protocol !== 'https:' || origin.username || origin.password || origin.search || origin.hash || origin.pathname !== '/') {
    throw new Error('Server NextDo non configurato.');
  }
  const url = new URL(`/api/connect/v1/${name}`, origin);
  for (const [key, value] of Object.entries(args)) {
    url.searchParams.set(key === 'from' || key === 'to' ? key + '_date' : key, value);
  }
  let response;
  try {
    response = await fetch(url, {headers: {Authorization: `Bearer ${token}`, Accept: 'application/json'},
      redirect: 'error', signal: AbortSignal.timeout(10000)});
  } catch { throw new Error('Server NextDo non raggiungibile.'); }
  if (response.status === 401 || response.status === 403) throw new Error('Credenziale revocata, scaduta o priva di autorizzazione.');
  if (response.status === 404) throw new Error('Risorsa NextDo non disponibile.');
  if (!response.ok) throw new Error('Impossibile leggere i dati da NextDo.');
  try { return await response.json(); } catch { throw new Error('Risposta NextDo non valida.'); }
}

const reply = (id, result) => Response.json({jsonrpc: '2.0', id, result});
const rpcError = (id, code, message) => Response.json({jsonrpc: '2.0', id, error: {code, message}});

export default {
  async fetch(request, env = {}) {
    if (new URL(request.url).pathname !== '/mcp') return new Response('NextDo Connect · Ambiente di prova in sola lettura');
    if (request.method !== 'POST') return new Response(null, {status: 405, headers: {Allow: 'POST'}});
    let body;
    try { body = await request.json(); } catch { return rpcError(null, -32700, 'JSON non valido.'); }
    if (body?.jsonrpc !== '2.0' || typeof body.method !== 'string' || !Object.hasOwn(body, 'id')) {
      return rpcError(null, -32600, 'Richiesta non valida.');
    }
    const {id, method, params} = body;
    if (method === 'server/discover') return reply(id, {supportedVersions: ['2026-07-28'], capabilities: {tools: {}}});
    if (method === 'tools/list') return reply(id, {tools: tools.map(({definition}) => definition)});
    if (method !== 'tools/call') return rpcError(id, -32601, 'Metodo non disponibile.');
    const tool = tools.find(({definition}) => definition.name === params?.name);
    if (!tool) return rpcError(id, -32602, 'Strumento non disponibile.');
    try {
      const args = params.arguments === undefined ? {} : params.arguments;
      validate(args, tool.definition.inputSchema);
      if (liveConfigured(env)) {
        const data = await callUpstream(tool.definition.name, args, request, env);
        return reply(id, {content: text({source: 'NextDo', data})});
      }
      if (args.area === 'professional') throw new Error('Area Professionale da collegare.');
      return reply(id, {content: text({source: 'Dati sintetici', data: tool.run(args)})});
    } catch (error) {
      return reply(id, {isError: true, content: [{type: 'text', text: error.message}]});
    }
  },
};
