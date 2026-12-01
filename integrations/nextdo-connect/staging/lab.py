"""Disposable lab. No production imports happen before the isolation checks."""

from contextlib import closing, redirect_stdout
import hmac
import io
import json
import os
import re
import secrets
import subprocess
import sys
import tempfile
from pathlib import Path
from urllib.parse import urlsplit

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]


def verify_isolation():
    parent = os.environ.pop('NEXTDO_PARENT_NET', '')
    if not parent or os.readlink('/proc/self/ns/net') == parent:
        raise SystemExit('Avviare il collaudo con staging/run.sh, che isola la rete.')
    interfaces = {line.split(':', 1)[0].strip()
                  for line in Path('/proc/net/dev').read_text().splitlines()[2:]}
    if interfaces != {'lo'} or len(Path('/proc/net/route').read_text().splitlines()) > 1:
        raise SystemExit('Rete non isolata: collaudo interrotto.')


def require_ok(response):
    if not response.is_success:
        raise RuntimeError(f'Risposta imprevista dal server locale: HTTP {response.status_code}')
    return response.json()


def mount_test_writes(app, conn, authorize, owner, write_token):
    from fastapi import HTTPException, Request
    from pydantic import BaseModel, ConfigDict, Field
    from typing import Literal
    from app import private_items

    proposals = {}

    class Proposal(BaseModel):
        model_config = ConfigDict(extra='forbid')
        action: Literal['create_deadline', 'edit_appointment', 'complete_task']
        title: str | None = Field(default=None, min_length=1, max_length=250)
        due_at: str | None = Field(default=None, max_length=25)
        item_id: int | None = Field(default=None, gt=0)

    @app.post('/api/connect/v1/staging/proposals', status_code=201)
    def propose(body: Proposal, request: Request):
        value = request.headers.get('authorization', '')
        if not hmac.compare_digest(value.encode(), ('Bearer ' + write_token).encode()):
            raise HTTPException(401, 'Credenziale di scrittura richiesta')
        proposal_id = secrets.token_hex(16)
        proposals[proposal_id] = body
        return {'proposal_id': proposal_id, 'state': 'pending_confirmation'}

    @app.post('/api/personal/connect/staging/proposals/{proposal_id}/confirm')
    def confirm(proposal_id: str, request: Request):
        identity = authorize(request, True)
        if identity != owner:
            raise HTTPException(404, 'Proposta non disponibile')
        with conn() as c:
            body = proposals.pop(proposal_id, None)
            if body is None:
                raise HTTPException(404, 'Proposta non disponibile')
            user_id = private_items.owner_id(c, identity)
            if body.action == 'create_deadline':
                if body.item_id is not None:
                    raise HTTPException(400, 'Identificativo inatteso')
                item_id = private_items.create(c, user_id, {
                    'kind': 'deadline', 'title': body.title, 'due_at': body.due_at,
                })
            else:
                item = c.execute(
                    'SELECT * FROM private_items WHERE id=? AND owner_id=?',
                    (body.item_id, user_id),
                ).fetchone()
                expected = 'appointment' if body.action == 'edit_appointment' else 'task'
                if item is None or item['kind'] != expected:
                    raise HTTPException(404, 'Voce di collaudo non disponibile')
                item_id = item['id']
                if body.action == 'edit_appointment':
                    changes = {'title': body.title, 'due_at': body.due_at}
                else:
                    changes = {'status': 'done', 'expected_due': item['due_at']}
                private_items.update(c, user_id, item_id, changes)
        return {'item_id': item_id, 'state': 'applied'}


def run(data):
    os.environ['NEXTDO_DATA'] = str(data)
    sys.path.insert(0, str(ROOT / 'nextdo'))
    sys.path.insert(0, str(ROOT / 'tests'))
    from test_workspace import init
    from test_personal_trips import sample

    with redirect_stdout(io.StringIO()):
        client, csrf = init(data)
    main = sys.modules['app.main']
    try:
        api = '/api/personal'
        require_ok(client.post(api + '/unlock', headers=csrf, json={'pin': '9071', 'confirm': '9071'}))
        tokens = {area: require_ok(client.post(f'{api}/connect/access/{area}?action=grant',
                                              headers=csrf))['token']
                  for area in ('personal', 'professional')}
        write_token = secrets.token_urlsafe(32)
        with main.conn() as c:
            owner = c.execute('SELECT owner FROM personal_identities').fetchone()['owner']
        mount_test_writes(main.app, main.conn, main.app.state.personal_backup_authorize, owner, write_token)
        appointment = require_ok(client.post(api + '/items', headers=csrf, json={
            'kind': 'appointment', 'title': 'Appuntamento sintetico', 'due_at': '2031-02-02T10:00',
        }))['id']
        task = require_ok(client.post(api + '/items', headers=csrf, json={
            'kind': 'task', 'title': 'Attività sintetica',
        }))['id']
        require_ok(client.post('/api/tasks', headers=csrf, json={'title': 'Impegno di lavoro sintetico'}))
        raw, manifest = sample()
        require_ok(client.post(api + '/trips/import', headers=csrf, files={'file': ('test.zip', raw, 'application/zip')}))
        config = {'tokens': tokens, 'write_token': write_token, 'appointment': appointment,
                  'task': task, 'trip': manifest['trip']['id']}
        bridge(client, csrf, config)
    finally:
        client.close()


def bridge(client, csrf, config):
    """Send only declared requests to ASGI, without a network socket."""
    from fastapi.testclient import TestClient

    anonymous = TestClient(client.app)
    with closing(anonymous), subprocess.Popen(['node', str(HERE / 'mcp.mjs')], stdin=subprocess.PIPE,
                          stdout=subprocess.PIPE, text=True) as node:
        node.stdin.write(json.dumps(config) + '\n')
        node.stdin.flush()
        for line in node.stdout:
            request = json.loads(line)
            if 'done' in request:
                print(request['done'])
                continue
            url = urlsplit(request['url'])
            method = request['method']
            # No cookie carries over to the MCP side of the bridge.
            if url.scheme != 'https' or url.netloc != 'nextdo.staging.invalid' or url.fragment:
                raise RuntimeError('Origine non ammessa nel collaudo')
            if method == 'GET' and re.fullmatch(r'/api/connect/v1/[a-z_]+', url.path):
                response = anonymous.get(url.path + ('?' + url.query if url.query else ''),
                                             headers=request.get('headers', {}))
            elif method == 'POST' and url.path == '/api/connect/v1/staging/proposals':
                response = anonymous.post(url.path, headers=request.get('headers', {}),
                                              json=request['body'])
            elif method == 'CONFIRM' and re.fullmatch(
                r'/api/personal/connect/staging/proposals/[a-f0-9]{32}/confirm', url.path
            ):
                response = client.post(url.path, headers=csrf if request.get('approve') else {})
            else:
                raise RuntimeError('Richiesta non ammessa nel collaudo')
            node.stdin.write(json.dumps({'status': response.status_code, 'body': response.json()}) + '\n')
            node.stdin.flush()
        if node.wait() != 0:
            raise SystemExit('Collaudo NextDo Connect non superato.')


if __name__ == '__main__':
    verify_isolation()
    with tempfile.TemporaryDirectory(prefix='nextdo-connect-staging-') as folder:
        run(Path(folder))
