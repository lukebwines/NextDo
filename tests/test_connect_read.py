from test_personal_trips import sample
from test_workspace import create_user, init, sign_in


def test_connect_scopes_and_revocation(tmp_path):
    client, csrf = init(tmp_path)
    create_user(client, csrf, 'colleague')
    personal = '/api/personal'
    access = personal + '/connect/access/'
    connect = '/api/connect/v1/'

    def unlock():
        reply = client.post(personal + '/unlock', headers=csrf, json={'pin': '123456', 'confirm': '123456'})
        assert reply.status_code == 200

    def grant(area):
        result = client.post(access + area, params={'action': 'grant'}, headers=csrf)
        assert result.status_code == 200, result.text
        return {'Authorization': 'Bearer ' + result.json()['token']}

    assert client.post(access+'personal', params={'action': 'grant'}, headers=csrf).status_code == 423
    unlock()
    assert client.post(access+'personal', params={'action': 'grant'}).status_code == 403
    account_token = grant('personal')
    assert 'token' not in client.get(access+'personal').json()
    assert client.post(personal+'/items', headers=csrf, json={'kind': 'deadline', 'title': 'Scadenza personale sintetica',
                       'due_at': '2030-05-04', 'description': 'Descrizione esclusa'}).status_code == 200
    raw, manifest = sample()
    assert client.post(personal+'/trips/import', headers=csrf, files={'file': ('test.zip',raw,'application/zip')}).status_code == 200
    trip_id = manifest['trip']['id']
    hidden = client.post('/api/tasks', headers=csrf, json={'title': 'Impegno riservato amministratore'}).json()['id']
    shared = client.post('/api/tasks', headers=csrf, json={'title': 'Impegno comune sintetico', 'scope': 'common'}).json()['id']
    sign_in(client, csrf, 'colleague')
    unlock()
    colleague_personal = grant('personal')
    colleague_professional = grant('professional')

    assert client.get(connect+'elenca_viaggi').status_code == 401
    assert client.get(connect+'elenca_viaggi', headers=colleague_personal).json()['items'] == []
    assert client.get(connect+'elenca_documenti', headers=colleague_personal, params={'trip_id': trip_id}).status_code == 404
    reply = client.get(connect+'elenca_scadenze', headers=account_token, params={'from_date': '2030-05-04'})
    assert reply.status_code == 200 and 'no-store' in reply.headers['cache-control']
    assert [row['title'] for row in reply.json()['items']] == ['Scadenza personale sintetica']
    assert 'Descrizione esclusa' not in reply.text
    for tool in ('elenca_prenotazioni', 'elenca_documenti', 'consulta_budget'):
        reply = client.get(connect+tool, headers=account_token, params={'trip_id': trip_id})
        assert reply.status_code == 200, reply.text
        assert '%PDF' not in reply.text
    params = {'area': 'professional'}
    assert client.get(connect+'elenca_attivita', headers=account_token, params=params).status_code == 401
    reply = client.get(connect+'elenca_attivita', headers=colleague_professional, params=params)
    assert {row['id'] for row in reply.json()['items']} == {shared}
    assert hidden not in {row['id'] for row in reply.json()['items']}
    assert client.get(connect+'elenca_viaggi', headers=colleague_professional, params=params).status_code == 403
    assert client.post(connect+'elenca_attivita', headers=colleague_professional).status_code == 405
    assert client.post(access+'professional', headers=csrf, params={'action': 'revoke'}).json() == {'enabled': False}
    assert client.get(connect+'elenca_attivita', headers=colleague_professional, params=params).status_code == 401
    assert client.get(connect+'elenca_attivita', headers=colleague_personal).status_code == 200
    client.close()
