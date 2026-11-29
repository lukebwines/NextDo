"""Weather lookups use mocked responses and never contact the external provider in CI."""
from urllib.parse import urlparse,parse_qs
import pytest
from fastapi import HTTPException
from app import travel_weather as weather

def test_search_explicit_city(monkeypatch):
 def fake(url,**kwargs):
  assert urlparse(url).hostname=="geocoding-api.open-meteo.com"
  assert parse_qs(urlparse(url).query)["name"]==["Test city"]
  return {"results":[{"name":"Test city","country":"Test country","latitude":12.34567,"longitude":34.56789}]}
 monkeypatch.setattr(weather,"json_fetch",fake)
 assert weather.search({"query":"Test city"})=={"places":[{"label":"Test city, Test country","latitude":12.35,"longitude":34.57}]}

def test_forecast_missing_values_and_precision(monkeypatch):
 def fake(url,**kwargs):
  assert urlparse(url).hostname=="api.open-meteo.com"
  q=parse_qs(urlparse(url).query)
  assert q["latitude"]==["12.35"] and q["longitude"]==["34.57"]
  assert q["forecast_days"]==["14"] and q["timezone"]==["auto"]
  return {"timezone":"UTC","current":{"temperature_2m":18.5,"weather_code":0,"time":"2026-01-01T10:00"},"daily":{"time":["2026-01-01","2026-01-02"],"weather_code":[0,61],"temperature_2m_min":[10,None],"temperature_2m_max":[20,17],"precipitation_probability_max":[0]}}
 monkeypatch.setattr(weather,"json_fetch",fake)
 result=weather.forecast({"latitude":12.34567,"longitude":34.56789})
 assert result["current"]["condition"]=="Sereno"
 assert result["days"][1]["min"] is None and result["days"][1]["rain"] is None
 assert result["days"][1]["condition"]=="Pioggia"

@pytest.mark.parametrize("body",[{},{"latitude":91,"longitude":0},{"latitude":True,"longitude":0},{"latitude":float("nan"),"longitude":0}])
def test_invalid_coordinates_never_contact_provider(monkeypatch,body):
 def fake(*args,**kwargs):pytest.fail("Unexpected external request")
 monkeypatch.setattr(weather,"json_fetch",fake)
 with pytest.raises(HTTPException) as exc:weather.forecast(body)
 assert exc.value.status_code==400
