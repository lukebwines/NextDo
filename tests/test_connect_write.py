from concurrent.futures import ThreadPoolExecutor
import sys
import time

from test_workspace import create_user, init, sign_in


def test_proposals_require_explicit_confirmation_and_remain_scoped(tmp_path, monkeypatch):
    monkeypatch.setenv('NEXTDO_CONNECT_WRITES', '1')
    client, csrf = init(tmp_path)
    main = sys.modules['app.main']
    propose = '/api/connect/v1/proposals'
    review = '/api/personal/connect/proposals/'
    area = '/api/personal/connect/write/'

    def unlock():
        assert client.post('/api/personal/unlock', headers=csrf, json={
            'pin':'7114', 'confirm':'7114',
        }).status_code == 200

    def grant(url):
        response = client.post(url + '?action=grant', headers=csrf)
        assert response.status_code == 200, response.text
        return {'Authorization': 'Bearer ' + response.json()['token']}

    def proposal(authentication, payload):
        response = client.post(propose, headers=authentication, json=payload)
        assert response.status_code == 200, response.text
        return response.json()

    def decide(operation, pending, headers=csrf):
        return client.post(review + operation, headers=headers, json={'token':pending['confirmation_token']})

    with client:
        create_user(client, csrf, 'colleague')
        shared = client.post('/api/tasks', headers=csrf, json={
            'title':'Appuntamento comune', 'scope':'common', 'kind':'appointment', 'due_at':'2031-02-02T09:00',
        }).json()['id']
        unlock()
        personal, professional = grant(area+'personal'), grant(area+'professional')
        reader = grant('/api/personal/connect/access/personal')

        payload = {'area':'personal', 'action':'create_deadline', 'title':'Scadenza sintetica', 'due_at':'2031-02-15'}
        assert client.post(propose, headers=reader, json=payload).status_code == 401
        assert client.post(propose, headers=personal, json={**payload, 'area':'professional'}).status_code == 401
        assert client.post(propose, headers=personal, json={**payload, 'due_at':'2031-02-31'}).status_code == 422
        pending = proposal(personal, payload)
        page = client.get('/connect/confirm')
        assert page.status_code == 200 and "frame-ancestors 'none'" in page.headers['Content-Security-Policy']
        assert decide('preview',pending).json()['changes'] == {'title':payload['title'],'due_at':payload['due_at']}
        assert decide('confirm',pending,{}).status_code == 403
        assert client.post(review+'confirm',headers=csrf,json={
            'token':pending['confirmation_token'],'title':'Sostituzione',
        }).status_code == 422
        assert client.get('/api/personal/items').json()['items'] == []

        with ThreadPoolExecutor(max_workers=2) as pool:
            outcomes = list(pool.map(lambda _: decide('confirm',pending).status_code, range(2)))
        assert sorted(outcomes) == [200,404]
        assert [x['title'] for x in client.get('/api/personal/items').json()['items']] == [payload['title']]

        pending = proposal(personal, payload)
        with main.conn() as c:
            c.execute('UPDATE connect_proposals SET expires=?', (time.time()-1,))
        assert decide('confirm',pending).status_code == 404

        pending = proposal(personal, payload)
        assert client.post(area+'personal?action=revoke', headers=csrf).json()['enabled'] is False
        assert decide('confirm',pending).status_code == 404
        assert client.post(propose, headers=personal, json=payload).status_code == 401

        edit = {'area':'professional', 'action':'reschedule_appointment', 'item_id':shared,
                'due_at':'2031-02-02T11:00'}
        pending = proposal(professional, edit)
        with main.conn() as c:
            c.execute('UPDATE tasks SET due_at=? WHERE id=?', ('2031-02-02T10:00', shared))
        assert decide('confirm',pending).status_code == 409
        pending = proposal(professional, edit)
        sign_in(client, csrf, 'colleague')
        unlock()
        colleague = grant(area+'professional')
        assert decide('confirm',pending).status_code == 404
        assert client.post(propose, headers=colleague, json=edit).status_code == 403


def test_writes_are_disabled_by_default(tmp_path, monkeypatch):
    monkeypatch.delenv('NEXTDO_CONNECT_WRITES', raising=False)
    client, _ = init(tmp_path)
    assert client.post('/api/connect/v1/proposals').status_code == 405
    assert client.get('/connect/confirm').status_code == 404
    client.close()
