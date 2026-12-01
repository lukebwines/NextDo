"""NextDo Connect proposals and browser-confirmed agenda mutations."""

import json
import re
import secrets
import time
from datetime import date, datetime
from pathlib import Path
from typing import Annotated, Literal

from fastapi import HTTPException, Request
from fastapi.responses import FileResponse
from pydantic import BaseModel, ConfigDict, Field

from . import private_items, work_mobile, workspace
from .connect_read import Area, digest, private_response

TOKEN = r'[A-Za-z0-9_-]{43}'
TTL = 600


class Proposal(BaseModel):
    model_config = ConfigDict(extra='forbid')

    area: Area
    action: Literal['create_deadline', 'reschedule_appointment', 'complete_task']
    title: str | None = Field(default=None, max_length=250)
    due_at: str | None = Field(default=None, max_length=25)
    item_id: Annotated[int, Field(strict=True, gt=0, le=9007199254740991)] | None = None

    def change(self):
        if self.action == 'complete_task':
            if self.item_id and self.title is None and self.due_at is None:
                return {'status': 'done'}
        elif self.due_at:
            due = self.due_at
            try:
                if self.action == 'create_deadline' and not self.item_id and self.title and self.title.strip():
                    if re.fullmatch(r'\d{4}-\d{2}-\d{2}', due):
                        date.fromisoformat(due)
                        return {'title': self.title.strip(), 'due_at': due}
                if self.action == 'reschedule_appointment' and self.item_id and self.title is None:
                    if re.fullmatch(r'\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?', due):
                        datetime.fromisoformat(due)
                        return {'due_at': due}
            except ValueError:
                raise HTTPException(422, 'Data o ora non valida') from None
        raise HTTPException(422, 'Parametri non validi per questa operazione')


class Decision(BaseModel):
    model_config = ConfigDict(extra='forbid')
    token: str = Field(pattern=r'^' + TOKEN + '$')


def account_with_grant(c, token_hash, area):
    account = c.execute('''SELECT u.*, p.owner, g.password_fingerprint FROM connect_writes g
        JOIN personal_identities p ON p.user_id=g.user_id JOIN users u ON u.id=g.user_id
        WHERE g.token_hash=? AND g.area=? AND g.expires>? AND u.active=1''',
                        (token_hash, area, time.time())).fetchone()
    if not account or not secrets.compare_digest(account['password_fingerprint'], digest(account['password'])):
        raise HTTPException(401, 'Credenziale di scrittura revocata, scaduta o non autorizzata')
    return account


def current_item(c, account, proposal, tz):
    if proposal.action == 'create_deadline':
        return None
    kind = 'appointment' if proposal.action == 'reschedule_appointment' else 'task'
    if proposal.area == 'personal':
        item = c.execute('SELECT * FROM private_items WHERE id=? AND owner_id=? AND kind=?',
                         (proposal.item_id, account['id'], kind)).fetchone()
    else:
        item = c.execute('SELECT * FROM tasks WHERE id=? AND kind=?', (proposal.item_id, kind)).fetchone()
        if item and not workspace.can_read(c, account, item):
            item = None
    if item is None:
        raise HTTPException(404, 'Impegno non disponibile')
    if proposal.action == 'complete_task':
        if proposal.area == 'professional':
            if not workspace.can_finish(c, account, item):
                raise HTTPException(403, 'Completamento non autorizzato')
            if item['completion_mode'] == 'per_course' and c.execute(
                'SELECT 1 FROM task_courses WHERE task_id=?', (item['id'],)
            ).fetchone():
                raise HTTPException(409, 'Completare separatamente i CdS nel Web NextDo')
        if item['status'] in ('review', 'done') or (proposal.area == 'personal' and item['recurrence'] != 'none'):
            raise HTTPException(409, 'Usare il Web NextDo per questa attività')
    elif item['status'] == 'done':
        raise HTTPException(409, 'Riaprire l’appuntamento prima di riprogrammarlo')
    elif proposal.area == 'professional':
        if not workspace.can_write(c, account, item):
            raise HTTPException(403, 'Modifica non autorizzata')
        work_mobile.validate_reschedule(item, proposal.due_at, tz)
    return dict(item)


def summary(proposal, item, expires):
    return {'state': 'pending_confirmation', 'area': proposal.area, 'action': proposal.action,
            'current': {key: item[key] for key in ('id', 'title', 'due_at', 'status')} if item else None,
            'changes': proposal.change(), 'expires': expires}


def fingerprint(item):
    return digest(json.dumps(item, sort_keys=True))


def register(app, *, conn, allowed, record, tz, create_task, toggle_task, iso, static):
    with conn() as c:
        c.executescript('''CREATE TABLE IF NOT EXISTS connect_writes (
            user_id INTEGER NOT NULL REFERENCES personal_identities(user_id) ON DELETE CASCADE,
            area TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE,
            password_fingerprint TEXT NOT NULL, expires REAL NOT NULL, PRIMARY KEY(user_id,area));
            CREATE TABLE IF NOT EXISTS connect_proposals (
            token_hash TEXT PRIMARY KEY, grant_hash TEXT NOT NULL, area TEXT NOT NULL,
            user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            payload TEXT NOT NULL, item_fingerprint TEXT NOT NULL, expires REAL NOT NULL);''')

    @app.get('/connect/confirm', include_in_schema=False)
    def confirmation_page():
        return FileResponse(Path(static) / 'connect-confirm.html', headers={
            'Cache-Control': 'no-store', 'Referrer-Policy': 'no-referrer',
            'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'",
        })

    @app.get('/api/personal/connect/write/available')
    def available(req: Request):
        allowed(req)
        return private_response({'enabled': True})

    def owner_account(c, owner):
        result = c.execute('''SELECT u.* FROM users u JOIN personal_identities p ON p.user_id=u.id
            WHERE p.owner=? AND u.active=1''', (owner,)).fetchone()
        if result is None:
            raise HTTPException(401, 'Account non disponibile')
        return result

    @app.get('/api/personal/connect/write/{area}')
    def access(area: Area, req: Request):
        owner = allowed(req)
        with conn() as c:
            user = owner_account(c, owner)
            grant = c.execute('SELECT * FROM connect_writes WHERE user_id=? AND area=?',
                              (user['id'], area)).fetchone()
            enabled = bool(grant and grant['expires'] > time.time() and
                           secrets.compare_digest(grant['password_fingerprint'], digest(user['password'])))
        return private_response({'enabled': enabled, 'expires': grant['expires'] if enabled else None})

    @app.post('/api/personal/connect/write/{area}')
    def configure(area: Area, req: Request, action: Literal['grant','revoke']):
        owner = allowed(req, True)
        with conn() as c:
            c.execute('BEGIN IMMEDIATE')
            user = owner_account(c, owner)
            uid = user['id']
            c.execute('DELETE FROM connect_proposals WHERE user_id=? AND area=?', (uid, area))
            c.execute('DELETE FROM connect_writes WHERE user_id=? AND area=?', (uid, area))
            record(c, uid, action + '_write_' + area, 'connect', None)
            if action == 'revoke':
                return private_response({'enabled': False})
            raw = secrets.token_urlsafe(32)
            expires = time.time() + 30 * 86400
            c.execute('INSERT INTO connect_writes VALUES (?,?,?,?,?)',
                      (uid, area, digest(raw), digest(user['password']), expires))
        return private_response({'enabled': True, 'token': raw, 'expires': expires})

    @app.post('/api/connect/v1/proposals')
    def propose(b: Proposal, req: Request):
        auth = req.headers.get('authorization', '')
        if not re.fullmatch('Bearer ' + TOKEN, auth):
            raise HTTPException(401, 'Credenziale di scrittura richiesta')
        b.change()
        grant_hash = digest(auth[7:])
        with conn() as c:
            c.execute('BEGIN IMMEDIATE')
            account = account_with_grant(c, grant_hash, b.area)
            item = current_item(c, account, b, tz)
            now = time.time()
            c.execute('DELETE FROM connect_proposals WHERE expires<=?', (now,))
            if c.execute('SELECT COUNT(*) FROM connect_proposals WHERE user_id=?',
                         (account['id'],)).fetchone()[0] >= 20:
                raise HTTPException(429, 'Troppe proposte in attesa')
            raw = secrets.token_urlsafe(32)
            expires = now + TTL
            c.execute('INSERT INTO connect_proposals VALUES (?,?,?,?,?,?,?)',
                      (digest(raw), grant_hash, b.area, account['id'], b.model_dump_json(), fingerprint(item), expires))
            record(c, account['id'], 'propose_' + b.action, 'connect', b.item_id)
        return private_response({**summary(b, item, expires), 'confirmation_token': raw})

    @app.post('/api/personal/connect/proposals/{operation}')
    def decide(operation: Literal['preview', 'confirm'], b: Decision, req: Request):
        owner = allowed(req, True)
        token_hash = digest(b.token)
        with conn() as c:
            c.execute('BEGIN IMMEDIATE')
            row = c.execute('''SELECT q.* FROM connect_proposals q JOIN personal_identities p ON p.user_id=q.user_id
                WHERE q.token_hash=? AND p.owner=? AND q.expires>?''', (token_hash, owner, time.time())).fetchone()
            if not row:
                raise HTTPException(404, 'Proposta scaduta, già utilizzata o non disponibile')
            account = account_with_grant(c, row['grant_hash'], row['area'])
            if account['id'] != row['user_id']:
                raise HTTPException(403, 'Proposta non autorizzata')
            proposal = Proposal.model_validate_json(row['payload'])
            item = current_item(c, account, proposal, tz)
            if fingerprint(item) != row['item_fingerprint']:
                raise HTTPException(409, 'L’impegno è cambiato. Preparare una nuova proposta.')
            if operation == 'preview':
                return private_response(summary(proposal, item, row['expires']))
            changes = proposal.change()
            uid, item_id = account['id'], proposal.item_id
            if proposal.action == 'create_deadline':
                if proposal.area == 'personal':
                    item_id = private_items.create(c, uid, {**changes, 'kind': 'deadline'})
                else:
                    item_id = create_task(c, account, {**changes, 'kind': 'task'})['id']
            elif proposal.area == 'personal':
                private_items.update(c, uid, item_id, changes)
            elif proposal.action == 'complete_task':
                toggle_task(c, account, item_id)
            else:
                if item['due_at'] != changes['due_at']:
                    c.execute('UPDATE tasks SET due_at=?,updated_at=? WHERE id=?',
                              (changes['due_at'], iso(), item_id))
                    c.execute('UPDATE reminders SET notified_at=NULL WHERE task_id=?', (item_id,))
            c.execute('DELETE FROM connect_proposals WHERE token_hash=?', (token_hash,))
            record(c, uid, 'confirm_' + proposal.action, 'connect', item_id)
        return private_response({'state': 'applied', 'item_id': item_id, 'area': proposal.area})
