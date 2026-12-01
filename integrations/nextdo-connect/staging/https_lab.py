"""Real TLS transport check, using only a disposable synthetic NextDo instance."""
import json
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import threading
import time
from urllib.parse import urlsplit

from lab import HERE, run


def transport(client, csrf, config):
    import httpx
    import uvicorn

    with tempfile.TemporaryDirectory(prefix='nextdo-tls-') as tmp:
        folder = Path(tmp)
        cert, key = folder / 'cert.pem', folder / 'key.pem'
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048',
                        '-nodes', '-days', '1', '-subj', '/CN=NextDo local test',
                        '-addext', 'subjectAltName=IP:127.0.0.1',
                        '-keyout', str(key), '-out', str(cert)],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        key.chmod(0o600)
        # Bind exactly one loopback socket; never expose a public listener.
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as listener:
            listener.bind(('127.0.0.1', 0))
            port = listener.getsockname()[1]
            origin = f'https://127.0.0.1:{port}'
            server = uvicorn.Server(uvicorn.Config(client.app, host='127.0.0.1',
                                    port=port, ssl_certfile=str(cert), ssl_keyfile=str(key),
                                    access_log=False, log_level='warning', lifespan='off'))
            thread = threading.Thread(target=server.run, kwargs={'sockets': [listener]}, daemon=True)
            thread.start()
            try:
                for _ in range(100):
                    if server.started:
                        break
                    if not thread.is_alive():
                        raise RuntimeError('Local TLS server failed to start')
                    time.sleep(.05)
                else:
                    raise RuntimeError('Local TLS startup timed out')
                # A trusted certificate is mandatory in both clients. No verify=False.
                env = {'PATH': os.environ['PATH'], 'LANG': 'C.UTF-8',
                       'NODE_EXTRA_CA_CERTS': str(cert)}
                import ssl
                context = ssl.create_default_context(cafile=str(cert))
                with httpx.Client(base_url=origin, verify=context, trust_env=False,
                                  cookies=dict(client.cookies), timeout=10) as browser:
                    assert browser.get('/connect/confirm').status_code == 200
                    cfg = {**config, 'origin': origin, 'transport': 'https'}
                    with subprocess.Popen(['node', str(HERE / 'mcp.mjs')], env=env,
                                          stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                          text=True) as node:
                        try:
                            node.stdin.write(json.dumps(cfg) + '\n')
                            node.stdin.flush()
                            for line in node.stdout:
                                message = json.loads(line)
                                if 'done' in message:
                                    print(message['done'])
                                    continue
                                url = urlsplit(message['url'])
                                if (message['method'] != 'CONFIRM' or
                                    f'{url.scheme}://{url.netloc}' != origin or url.fragment or url.query or
                                    url.path not in ('/api/personal/connect/proposals/confirm',
                                                     '/api/personal/connect/proposals/preview')):
                                    raise RuntimeError('Unexpected local confirmation request')
                                response = browser.post(url.path, json=message['body'],
                                                        headers=csrf if message.get('approve') else {})
                                node.stdin.write(json.dumps({'status': response.status_code,
                                                            'body': response.json()}) + '\n')
                                node.stdin.flush()
                            if node.wait(timeout=10) != 0:
                                raise RuntimeError('HTTPS MCP test failed')
                        finally:
                            if node.poll() is None:
                                node.terminate()
                                node.wait(timeout=10)
            finally:
                server.should_exit = True
                thread.join(timeout=10)
                if thread.is_alive():
                    raise RuntimeError('Local TLS server did not stop')


if __name__ == '__main__':
    # Eliminate configuration inherited from the shell before importing NextDo.
    for name in list(os.environ):
        if name.startswith('NEXTDO_'):
            del os.environ[name]
    with tempfile.TemporaryDirectory(prefix='nextdo-connect-data-') as tmp:
        run(Path(tmp), transport=transport)
