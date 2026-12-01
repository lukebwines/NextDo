"""Disposable lab. No production imports happen before the isolation checks."""

from contextlib import closing, redirect_stdout
import io
import json
import os
import re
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


def run(data, transport=None):
    os.environ['NEXTDO_DATA'] = str(data)
    os.environ['NEXTDO_CONNECT_WRITES'] = '1'
    sys.path.insert(0, str(ROOT / 'nextdo'))
    sys.path.insert(0, str(ROOT / 'tests'))
    from test_workspace import init
    from test_personal_trips import sample

    with redirect_stdout(io.StringIO()):
        client, csrf = init(data)
    try:
        api = '/api/personal'
        require_ok(client.post(api + '/unlock', headers=csrf, json={'pin': '9071', 'confirm': '9071'}))
        tokens = {area: require_ok(client.post(f'{api}/connect/access/{area}?action=grant',
                                              headers=csrf))['token']
                  for area in ('personal', 'professional')}
        writes = {area: require_ok(client.post(f'{api}/connect/write/{area}?action=grant',
                                               headers=csrf))['token']
                  for area in ('personal', 'professional')}
        appointment = require_ok(client.post(api + '/items', headers=csrf, json={
            'kind': 'appointment', 'title': 'Appuntamento sintetico', 'due_at': '2031-02-02T10:00',
        }))['id']
        task = require_ok(client.post(api + '/items', headers=csrf, json={
            'kind': 'task', 'title': 'Attività sintetica',
        }))['id']
        work_task = require_ok(client.post('/api/tasks', headers=csrf, json={
            'title': 'Impegno di lavoro sintetico',
        }))['id']
        work_appointment = require_ok(client.post('/api/tasks', headers=csrf, json={
            'kind': 'appointment', 'title': 'Appuntamento professionale sintetico', 'due_at': '2031-02-02T09:00',
        }))['id']
        raw, manifest = sample()
        require_ok(client.post(api + '/trips/import', headers=csrf, files={'file': ('test.zip', raw, 'application/zip')}))
        config = {'tokens': tokens, 'writes': writes, 'appointment': appointment,
                  'task': task, 'work_task': work_task, 'work_appointment': work_appointment, 'trip': manifest['trip']['id']}
        (transport or bridge)(client, csrf, config)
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
            elif method == 'POST' and url.path == '/api/connect/v1/proposals':
                response = anonymous.post(url.path, headers=request.get('headers', {}),
                                              json=request['body'])
            elif method == 'CONFIRM' and url.path in ('/api/personal/connect/proposals/confirm', '/api/personal/connect/proposals/preview'):
                response = client.post(url.path, headers=csrf if request.get('approve') else {}, json=request['body'])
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
