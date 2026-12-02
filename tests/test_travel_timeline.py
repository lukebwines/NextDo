import copy
from test_workspace import init,create_user,sign_in
from test_personal_trips import sample

def test_timeline_import(tmp_path):
    c,h=init(tmp_path);p="/api/personal";m="/api/mobile/v1"
    assert c.post(p+"/unlock",headers=h,json={"pin":"123456","confirm":"123456"}).status_code==200
    raw,manifest=sample()
    assert c.post(p+"/trips/import",headers=h,files={"file":("test.zip",raw,"application/zip")}).status_code==200
    tid=manifest["trip"]["id"];web=p+"/trips/"+tid+"/timeline";mobile=m+"/trips/"+tid+"/timeline"
    code=c.post(p+"/mobile/pair",headers=h).json()["code"]
    d=c.post(m+"/pair",json={"code":code}).json()
    s=c.post(m+"/unlock",headers={"Authorization":"Bearer "+d["device_token"]},json={"pin":"123456"}).json()
    session={"Authorization":"Bearer "+s["session_token"]}
    v={"startTime":"2027-01-01T08:00:00-08:00","endTime":"2027-01-01T08:30:00-08:00","location":{"lat":0.1,"lon":0.2}}
    b={"from":"2027-01-01","to":"2027-01-02","visits":[v,v],"activities":[],"paths":[[{"time":"2027-01-01T09:00:00-08:00","lat":0.2,"lon":0.3}]]}
    assert c.post(mobile,json=b).status_code==401
    assert c.get(web).json()["data"] is None
    for _ in range(2):
        r=c.post(mobile,headers=session,json=b);assert r.status_code==200,r.text
    assert len(c.get(web).json()["data"]["visits"])==1
    bad=copy.deepcopy(b);bad["paths"][0][0]["time"]="2026-12-31T09:00:00-08:00"
    assert c.post(mobile,headers=session,json=bad).status_code==400
    bad=copy.deepcopy(b);bad["rawSignals"]=[]
    assert c.post(mobile,headers=session,json=bad).status_code==400
    assert c.post(m+"/trips/not-owned/timeline",headers=session,json=b).status_code==404
    assert c.post(p+"/mobile/devices/"+d["device_id"]+"/revoke",headers=h).status_code==200
    assert c.post(mobile,headers=session,json=b).status_code==401
    assert c.get(web).json()["data"]["paths"]==b["paths"]
    assert c.post(web+"/clear",headers=h).status_code==200
    assert c.get(web).json()["data"] is None
    c.close()


def test_timeline_archive_and_mobile_read(tmp_path):
    import io,json,zipfile
    c,h=init(tmp_path);p="/api/personal";m="/api/mobile/v1"
    assert c.post(p+"/unlock",headers=h,json={"pin":"123456","confirm":"123456"}).status_code==200
    raw,manifest=sample()
    tid=manifest["trip"]["id"];web=p+"/trips/"+tid;mobile=m+"/trips/"+tid
    assert c.post(p+"/trips/import",headers=h,files={"file":("test.zip",raw,"application/zip")}).status_code==200
    code=c.post(p+"/mobile/pair",headers=h).json()["code"]
    d=c.post(m+"/pair",json={"code":code}).json()
    s=c.post(m+"/unlock",headers={"Authorization":"Bearer "+d["device_token"]},json={"pin":"123456"}).json()
    session={"Authorization":"Bearer "+s["session_token"]}
    b={"from":"2027-01-01","to":"2027-01-02","visits":[],"activities":[],"paths":[[{"time":"2027-01-01T09:00:00-08:00","lat":0.2,"lon":0.3}]]}
    assert c.post(mobile+"/timeline",headers=session,json=b).status_code==200
    assert c.get(mobile+"/timeline",headers=session).json()["data"]==b
    assert c.get(mobile+"/timeline").status_code==401
    assert "timeline.json" not in zipfile.ZipFile(io.BytesIO(c.get(web+"/export").content)).namelist()
    full=c.get(web+"/export?include_timeline=true").content
    assert json.loads(zipfile.ZipFile(io.BytesIO(full)).read("timeline.json"))==b
    assert json.loads(zipfile.ZipFile(io.BytesIO(c.get(mobile+"/offline?include_timeline=true",headers=session).content)).read("timeline.json"))==b
    assert c.post(p+"/trips/import",headers=h,files={"file":("test.zip",full,"application/zip")}).status_code==409
    assert c.get(web+"/timeline/map/3/1/1").status_code==400
    assert c.get(mobile+"/timeline/map/3/1/1").status_code==401
    create_user(c,h,"colleague");sign_in(c,h,"colleague")
    assert c.post(p+"/unlock",headers=h,json={"pin":"654321","confirm":"654321"}).status_code==200
    assert c.post(p+"/trips/import",headers=h,files={"file":("test.zip",full,"application/zip")}).status_code==200
    assert c.get(web+"/timeline").json()["data"]==b
    c.close()


def test_timeline_map_tiles_require_private_access_and_return_png(tmp_path, monkeypatch):
    import io
    from PIL import Image
    from app import personal_travel_tools

    calls = []
    image = io.BytesIO()
    Image.new("RGB", (768, 768), (220, 230, 238)).save(image, format="PNG")
    png = image.getvalue()

    def fake_tile(z, x, y, key):
        calls.append((z, x, y, key))
        return png

    monkeypatch.setattr(personal_travel_tools, "diary_tile", fake_tile)
    c, h = init(tmp_path)
    p = "/api/personal"
    mobile = "/api/mobile/v1"
    assert c.post(p + "/unlock", headers=h, json={"pin": "123456", "confirm": "123456"}).status_code == 200
    raw, manifest = sample()
    assert c.post(p + "/trips/import", headers=h, files={"file": ("test.zip", raw, "application/zip")}).status_code == 200

    tid = manifest["trip"]["id"]
    web_tile = p + "/trips/" + tid + "/timeline/map/3/1/1"
    response = c.get(web_tile)
    assert response.status_code == 200, response.text
    assert response.headers["content-type"].startswith("image/png")
    assert response.content == png
    assert calls[-1][:3] == (3, 1, 1)

    code = c.post(p + "/mobile/pair", headers=h).json()["code"]
    device = c.post(mobile + "/pair", json={"code": code}).json()
    token = c.post(
        mobile + "/unlock",
        headers={"Authorization": "Bearer " + device["device_token"]},
        json={"pin": "123456"},
    ).json()
    session = {"Authorization": "Bearer " + token["session_token"]}
    mobile_tile = mobile + "/trips/" + tid + "/timeline/map/3/1/1"
    assert c.get(mobile_tile).status_code == 401
    response = c.get(mobile_tile, headers=session)
    assert response.status_code == 200, response.text
    assert response.headers["content-type"].startswith("image/png")
    assert response.content.startswith(b"\\x89PNG")
    assert calls[-1][:3] == (3, 1, 1)
    assert calls == [(3, 1, 1, ""), (3, 1, 1, "")]
    c.close()
