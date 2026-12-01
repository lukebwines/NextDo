"""Revocable read-only access for a single NextDo account and area."""

import hashlib
import re
import secrets
import time
from datetime import date
from decimal import Decimal
from typing import Literal

from fastapi import HTTPException, Request
from fastapi.responses import JSONResponse

from . import work_mobile, workspace

Area = Literal['personal', 'professional']
Tool = Literal['elenca_scadenze', 'elenca_appuntamenti', 'elenca_attivita', 'cerca',
               'elenca_viaggi', 'elenca_prenotazioni', 'consulta_budget', 'elenca_documenti']
AGENDA_KINDS = {'elenca_scadenze': 'deadline', 'elenca_appuntamenti': 'appointment', 'elenca_attivita': 'task'}
MAX_ROWS = 200


def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


def private_response(value):
    return JSONResponse(value, headers={'Cache-Control': 'no-store'})


def bounded(rows):
    return {'items': rows[:MAX_ROWS], 'truncated': len(rows) > MAX_ROWS}


def trip_view(manifest, operation):
    if operation == 'elenca_prenotazioni':
        keys = ('id', 'title', 'type', 'date', 'place', 'status')
        return bounded([{key: row.get(key) for key in keys} for row in manifest.get('bookings', [])])
    if operation == 'elenca_documenti':
        return bounded([{'id': row['file'], 'title': row.get('title'), 'media_type': 'application/pdf'}
                        for row in manifest.get('documents', [])])
    keys = ('title', 'date', 'amount', 'currency', 'status', 'category', 'base_amount', 'base_currency')
    expenses = [{key: row.get(key) for key in keys} for row in manifest.get('expenses', [])]
    totals = {}
    for row in expenses:
        bucket = (row['currency'], row['status'] or '')
        totals[bucket] = totals.get(bucket, Decimal(0)) + Decimal(str(row['amount']))
    breakdown = [{'currency': currency, 'status': status or None, 'amount': format(amount, '.2f')}
                 for (currency, status), amount in sorted(totals.items())]
    return {'budget': manifest.get('budget'), 'expenses': expenses, 'totals_by_currency_and_status': breakdown}


def register(app, *, conn, db, allowed, load, read_archive, record, tz):
    with conn() as c:
        c.execute('''CREATE TABLE IF NOT EXISTS connect_reads (
            user_id INTEGER NOT NULL REFERENCES personal_identities(user_id) ON DELETE CASCADE,
            area TEXT NOT NULL CHECK(area IN ('personal','professional')),
            token_hash TEXT NOT NULL UNIQUE,
            password_fingerprint TEXT NOT NULL,
            expires REAL NOT NULL,
            PRIMARY KEY(user_id,area))''')

    @app.get('/api/personal/connect/access/{area}')
    def access(area: Area, req: Request):
        owner = allowed(req)
        with conn() as c:
            row = c.execute('''SELECT r.expires,r.password_fingerprint,u.password FROM connect_reads r
                JOIN personal_identities p ON r.user_id=p.user_id JOIN users u ON u.id=p.user_id
                WHERE p.owner=? AND r.area=? AND u.active=1''', (owner, area)).fetchone()
        enabled = bool(row and row['expires'] > time.time() and
                       secrets.compare_digest(row['password_fingerprint'], digest(row['password'])))
        return private_response({'enabled': enabled, 'expires': row['expires'] if enabled else None})

    @app.post('/api/personal/connect/access/{area}')
    def configure(area: Area, req: Request, action: Literal['grant', 'revoke']):
        owner = allowed(req, True)
        with conn() as c:
            account = c.execute('SELECT u.id,u.password FROM personal_identities p JOIN users u ON u.id=p.user_id WHERE p.owner=?', (owner,)).fetchone()
            uid = account['id']
            if action == 'revoke':
                c.execute('DELETE FROM connect_reads WHERE user_id=? AND area=?', (uid, area))
                record(c, uid, 'revoke_read', 'connect', None)
                return private_response({'enabled': False})
            raw = secrets.token_urlsafe(32)
            expires = time.time() + 30 * 86400
            c.execute('''INSERT INTO connect_reads(user_id,area,token_hash,password_fingerprint,expires) VALUES (?,?,?,?,?)
                ON CONFLICT(user_id,area) DO UPDATE SET token_hash=excluded.token_hash, password_fingerprint=excluded.password_fingerprint, expires=excluded.expires''',
                      (uid, area, digest(raw), digest(account['password']), expires))
            record(c, uid, 'grant_read', 'connect', None)
        return private_response({'enabled': True, 'token': raw, 'expires': expires})

    @app.get('/api/connect/v1/{operation}')
    def read(operation: Tool, req: Request, area: Area = 'personal', trip_id: str | None = None,
             query: str | None = None, status: Literal['todo','review','doing','waiting','done'] | None = None,
             from_date: date | None = None, to_date: date | None = None):
        auth = req.headers.get('authorization', '')
        if not re.fullmatch(r'Bearer [A-Za-z0-9_-]{43}', auth):
            raise HTTPException(401, 'Accesso NextDo Connect richiesto')
        if from_date and to_date and from_date > to_date:
            raise HTTPException(400, 'Intervallo di date non valido')
        if operation == 'cerca' and (not query or not query.strip() or len(query) > 120):
            raise HTTPException(400, 'Specificare cosa cercare')
        with conn() as c:
            user = c.execute('''SELECT u.id,u.role,u.password,p.owner,r.password_fingerprint FROM connect_reads r
                JOIN personal_identities p ON r.user_id=p.user_id JOIN users u ON u.id=p.user_id
                WHERE r.token_hash=? AND r.area=? AND r.expires>? AND u.active=1''',
                             (digest(auth[7:]), area, time.time())).fetchone()
            if not user or not secrets.compare_digest(user['password_fingerprint'], digest(user['password'])):
                raise HTTPException(401, 'Accesso NextDo Connect scaduto, revocato o privo di autorizzazione per questa area')
            if area == 'professional' and operation not in AGENDA_KINDS and operation != 'cerca':
                raise HTTPException(403, 'Lo strumento richiede accesso all’Area Personale')
            record(c, user['id'], 'read_'+operation, 'connect', None)
            rows = []
            if operation in AGENDA_KINDS or operation == 'cerca':
                kind = AGENDA_KINDS.get(operation)
                if area == 'personal':
                    data = c.execute('''SELECT id,title,kind,status,priority,due_at FROM private_items
                        WHERE owner_id=? ORDER BY due_at IS NULL,due_at,id''', (user['id'],))
                else:
                    data = (row for row in c.execute('''SELECT * FROM tasks WHERE kind IN ('task','appointment')
                        ORDER BY due_at IS NULL,due_at,id''') if workspace.can_read(c, user, row))
                stored_kind = 'task' if area == 'professional' and kind == 'deadline' else kind
                for item in data:
                    if stored_kind and item['kind'] != stored_kind or status and item['status'] != status:
                        continue
                    if query and query.strip().casefold() not in item['title'].casefold():
                        continue
                    raw_day = work_mobile.day_info(item['due_at'], tz)[0]
                    if from_date and (not raw_day or raw_day < from_date.isoformat()) or to_date and (not raw_day or raw_day > to_date.isoformat()):
                        continue
                    rows.append({key: item[key] for key in ('id', 'title', 'kind', 'status', 'priority', 'due_at')})
                    if len(rows) > MAX_ROWS:
                        break
                if operation != 'cerca' or area == 'professional' or len(rows) > MAX_ROWS:
                    return private_response(bounded(rows))
        if operation in ('elenca_viaggi', 'cerca'):
            with db() as c:
                for row in c.execute('SELECT id,title,start,end FROM trips WHERE owner=? ORDER BY start DESC,id', (user['owner'],)):
                    if not query or query.strip().casefold() in row['title'].casefold():
                        rows.append({'kind': 'trip', **dict(row)})
                    if len(rows) > MAX_ROWS:
                        break
            return private_response(bounded(rows))
        if not trip_id or not re.fullmatch(r'[A-Za-z0-9_-]{1,60}', trip_id):
            raise HTTPException(400, 'Specificare il viaggio')
        with db() as c:
            trip = load(c, user['owner'], trip_id)
            manifest, _, _ = read_archive(trip['archive'])
        return private_response(trip_view(manifest, operation))
