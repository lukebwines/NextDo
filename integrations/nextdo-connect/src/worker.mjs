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

const itemId = {type:'integer', minimum:1, maximum:Number.MAX_SAFE_INTEGER};
const writeTools = [
  ['proponi_scadenza', 'create_deadline', 'Prepara una scadenza.',
    {area, title:{type:'string', maxLength:250}, due_at:date}],
  ['proponi_riprogrammazione', 'reschedule_appointment', 'Prepara una nuova data e ora per un appuntamento.',
    {area, item_id:itemId, due_at:{type:'string', maxLength:25, description:'Data e ora locali in formato AAAA-MM-GGTHH:MM'}}],
  ['proponi_completamento', 'complete_task', 'Prepara il completamento di un’attività.',
    {area, item_id:itemId}],
].map(([name,action,description,properties])=>({
  action, definition:{name, description:description+' Mostra la proposta e il link di conferma all’utente. L’applicazione richiede la sua conferma nel Web NextDo.',
    inputSchema:{type:'object', properties, required:Object.keys(properties), additionalProperties:false},
    annotations:{readOnlyHint:false, destructiveHint:false, idempotentHint:false, openWorldHint:false}},
}));

function validate(args, schema) {
  if (!args || typeof args !== 'object' || Array.isArray(args)) throw new Error('Parametri non validi.');
  for (const name of schema.required) {
    if (!Object.hasOwn(args, name)) throw new Error(`Parametro richiesto: ${name}.`);
  }
  for (const [name, value] of Object.entries(args)) {
    const rule = Object.hasOwn(schema.properties, name) ? schema.properties[name] : null;
    if (rule?.type === 'integer' && Number.isSafeInteger(value) && value >= rule.minimum && value <= rule.maximum) continue;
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
  return Boolean(env.CONNECT_UPSTREAM_ORIGIN || env.CONNECT_OWNER_ID || env.CONNECT_PERSONAL_READ || env.CONNECT_PROFESSIONAL_READ || env.CONNECT_PERSONAL_WRITE || env.CONNECT_PROFESSIONAL_WRITE);
}

async function callUpstream(name, args, request, env, action) {
  if (!env.CONNECT_OWNER_ID || request.headers.get('oai-authenticated-user-id') !== env.CONNECT_OWNER_ID) {
    throw new Error('Accesso al Site privato richiesto.');
  }
  const selectedArea = args.area || 'personal';
  const credentials = action
    ? {personal:env.CONNECT_PERSONAL_WRITE, professional:env.CONNECT_PROFESSIONAL_WRITE}
    : {personal:env.CONNECT_PERSONAL_READ, professional:env.CONNECT_PROFESSIONAL_READ};
  const token = credentials[selectedArea];
  if (!token || !env.CONNECT_UPSTREAM_ORIGIN) throw new Error('Area NextDo non collegata.');
  let origin;
  try { origin = new URL(env.CONNECT_UPSTREAM_ORIGIN); } catch { throw new Error('Server NextDo non configurato.'); }
  if (origin.protocol !== 'https:' || origin.username || origin.password || origin.search || origin.hash || origin.pathname !== '/') {
    throw new Error('Server NextDo non configurato.');
  }
  const url = new URL(`/api/connect/v1/${action ? "proposals" : name}`, origin);
  if (!action) for (const [key, value] of Object.entries(args)) {
    url.searchParams.set(key === 'from' || key === 'to' ? key + '_date' : key, value);
  }
  let response;
  try {
    response = await fetch(url, {
      ...(action ? {method:'POST', body:JSON.stringify({...args,action})} : {}),
      headers: {Authorization: `Bearer ${token}`, Accept: 'application/json', ...(action ? {'Content-Type':'application/json'} : {})},
      redirect: 'error', signal: AbortSignal.timeout(10000)});
  } catch { throw new Error('Server NextDo non raggiungibile.'); }
  if (response.status === 401 || response.status === 403) throw new Error('Credenziale revocata, scaduta o priva di autorizzazione.');
  if (response.status === 404) throw new Error('Risorsa NextDo non disponibile.');
  if (response.status === 409) throw new Error('Operazione incompatibile con lo stato dell’impegno.');
  if (response.status === 422) throw new Error('Parametri non validi per questa operazione.');
  if (!response.ok) throw new Error(action ? 'Impossibile preparare la proposta.' : 'Impossibile leggere i dati da NextDo.');
  let data;
  try { data = await response.json(); } catch { throw new Error('Risposta NextDo non valida.'); }
  if (!action) return data;
  const {confirmation_token:proof,...proposal} = data;
  if (!/^[A-Za-z0-9_-]{43}$/.test(proof ?? '') || proposal.state !== 'pending_confirmation') throw new Error('Proposta NextDo non valida.');
  const link = new URL('/connect/confirm', origin);
  link.hash = proof;
  return {...proposal, confirmation_url:link.href};
}

const reply = (id, result) => Response.json({jsonrpc: '2.0', id, result});
const rpcError = (id, code, message) => Response.json({jsonrpc: '2.0', id, error: {code, message}});

export default {
  async fetch(request, env = {}) {
    if (new URL(request.url).pathname !== '/mcp') return new Response('NextDo Connect · Consultazione e proposte');
    if (request.method !== 'POST') return new Response(null, {status: 405, headers: {Allow: 'POST'}});
    let body;
    try { body = await request.json(); } catch { return rpcError(null, -32700, 'JSON non valido.'); }
    if (body?.jsonrpc !== '2.0' || typeof body.method !== 'string' || !Object.hasOwn(body, 'id')) {
      return rpcError(null, -32600, 'Richiesta non valida.');
    }
    const {id, method, params} = body;
    if (method === 'server/discover') return reply(id, {supportedVersions: ['2026-07-28'], capabilities: {tools: {}}});
    const enabledTools = env.CONNECT_UPSTREAM_ORIGIN && env.CONNECT_OWNER_ID &&
      (env.CONNECT_PERSONAL_WRITE || env.CONNECT_PROFESSIONAL_WRITE) ? [...tools, ...writeTools] : tools;
    if (method === 'tools/list') return reply(id, {tools: enabledTools.map(({definition}) => definition)});
    if (method !== 'tools/call') return rpcError(id, -32601, 'Metodo non disponibile.');
    const tool = enabledTools.find(({definition}) => definition.name === params?.name);
    if (!tool) return rpcError(id, -32602, 'Strumento non disponibile.');
    try {
      const args = params.arguments === undefined ? {} : params.arguments;
      validate(args, tool.definition.inputSchema);
      if (liveConfigured(env)) {
        const data = await callUpstream(tool.definition.name, args, request, env, tool.action);
        return reply(id, {content: text({source: 'NextDo', data})});
      }
      if (env.CONNECT_DEMO_MODE !== '1') throw new Error('Server NextDo non collegato.');
      if (args.area === 'professional') throw new Error('Area Professionale da collegare.');
      return reply(id, {content: text({source: 'Dati sintetici', data: tool.run(args)})});
    } catch (error) {
      return reply(id, {isError: true, content: [{type: 'text', text: error.message}]});
    }
  },
};
