"""Opt-in personal weather lookups. Only explicit requests contact Open-Meteo."""
import math, json, time, threading
from collections import OrderedDict
from datetime import datetime, timezone
from urllib.parse import urlencode
from .personal_travel_tools import json_fetch, fail

def _number(value, minimum, maximum):
 if isinstance(value,bool) or not isinstance(value,(int,float)) or not math.isfinite(value) or not minimum<=value<=maximum:
  fail("Coordinate non valide")
 return round(value,2)

def _value(value):
 return value if isinstance(value,(int,float)) and not isinstance(value,bool) and math.isfinite(value) else None

def _condition(code):
 if code==0:return "Sereno"
 if code in (1,2):return "Parzialmente nuvoloso"
 if code==3:return "Nuvoloso"
 if code in (45,48):return "Nebbia"
 if code in (51,53,55,56,57):return "Pioviggine"
 if code in (61,63,65,66,67,80,81,82):return "Pioggia"
 if code in (71,73,75,77,85,86):return "Neve"
 if code in (95,96,99):return "Temporali"
 return "Non disponibile"

# Saved city selections belong to the private trip owner, not browser storage.
# No forecasts or personal itinerary text are persisted in this table.
def ensure(c):
 c.execute("""CREATE TABLE IF NOT EXISTS travel_weather_preferences(
  owner TEXT NOT NULL,trip_id TEXT NOT NULL,data TEXT NOT NULL,
  PRIMARY KEY(owner,trip_id),FOREIGN KEY(owner,trip_id) REFERENCES trips(owner,id) ON DELETE CASCADE)""")

def preference(c,owner,tid):
 row=c.execute("SELECT data FROM travel_weather_preferences WHERE owner=? AND trip_id=?",(owner,tid)).fetchone()
 return json.loads(row[0]) if row else {"selected":None,"places":[]}

def save_preference(c,owner,tid,body):
 if body.get("clear") is True:
  c.execute("DELETE FROM travel_weather_preferences WHERE owner=? AND trip_id=?",(owner,tid))
  return {"selected":None,"places":[]}
 label=body.get("label")
 if not isinstance(label,str) or not 1<=len(label.strip())<=360:fail("Località non valida")
 if any(ord(x)<32 for x in label):fail("Località non valida")
 place={"label":label.strip(),"latitude":_number(body.get("latitude"),-90,90),"longitude":_number(body.get("longitude"),-180,180)}
 old=preference(c,owner,tid)
 places=[place]+[p for p in old["places"] if (p["latitude"],p["longitude"])!=(place["latitude"],place["longitude"])]
 data={"selected":place,"places":places[:8]}
 c.execute("INSERT OR REPLACE INTO travel_weather_preferences(owner,trip_id,data) VALUES(?,?,?)",(owner,tid,json.dumps(data,ensure_ascii=False)))
 return data

def _icon(code,is_day=True):
 if code==0:return "sun" if is_day else "moon"
 if code in (1,2):return "cloud-sun" if is_day else "cloud-moon"
 if code==3:return "cloud"
 if code in (45,48):return "fog"
 if code in (51,53,55,56,57):return "drizzle"
 if code in (61,63,65,66,67,80,81,82):return "rain"
 if code in (71,73,75,77,85,86):return "snow"
 if code in (95,96,99):return "storm"
 return "unknown"

_CACHE=OrderedDict()
_CACHE_LOCK=threading.Lock()
_CACHE_SECONDS=900

def search(body):
 name=body.get("query")
 if not isinstance(name,str) or not 2<=len(name.strip())<=120:fail("Inserisci il nome della città (2–120 caratteri)")
 raw=json_fetch("https://geocoding-api.open-meteo.com/v1/search?"+urlencode({"name":name.strip(),"count":5,"language":"it","format":"json"}),limit=65536)
 if not isinstance(raw,dict) or raw.get("error"):fail("Ricerca meteo non disponibile",502)
 results=[]
 for row in (raw.get("results") or [])[:5]:
  if not isinstance(row,dict):continue
  lat,lon=row.get("latitude"),row.get("longitude")
  if _value(lat) is None or _value(lon) is None or not -90<=lat<=90 or not -180<=lon<=180:continue
  label=", ".join(str(row.get(k))[:120] for k in ("name","admin1","country") if row.get(k))
  if label:results.append({"label":label,"latitude":round(lat,2),"longitude":round(lon,2)})
 return {"places":results}

def forecast(body):
 lat=_number(body.get("latitude"),-90,90);lon=_number(body.get("longitude"),-180,180)
 key=(lat,lon)
 with _CACHE_LOCK:
  hit=_CACHE.get(key)
  if hit and time.monotonic()-hit[0]<_CACHE_SECONDS:
   _CACHE.move_to_end(key)
   return {**hit[1],"cached":True}
 raw=json_fetch("https://api.open-meteo.com/v1/forecast?"+urlencode({
  "latitude":lat,"longitude":lon,"timezone":"auto","forecast_days":14,
  "current":"temperature_2m,weather_code,is_day","daily":"weather_code,temperature_2m_min,temperature_2m_max,precipitation_probability_max",
  "temperature_unit":"celsius"}),limit=131072)
 if not isinstance(raw,dict) or raw.get("error"):fail("Previsioni meteo non disponibili",502)
 daily=raw.get("daily") or {};current=raw.get("current") or {}
 if not isinstance(daily,dict) or not isinstance(current,dict):fail("Risposta meteo non valida",502)
 dates=daily.get("time")
 if not isinstance(dates,list) or not dates:fail("Previsioni meteo non disponibili",502)
 def at(key,i):
  values=daily.get(key)
  return _value(values[i]) if isinstance(values,list) and i<len(values) else None
 days=[]
 for i,day in enumerate(dates[:14]):
  if not isinstance(day,str):continue
  try:datetime.strptime(day,"%Y-%m-%d")
  except ValueError:continue
  days.append({"date":day,"min":at("temperature_2m_min",i),"max":at("temperature_2m_max",i),"rain":at("precipitation_probability_max",i),"condition":_condition(at("weather_code",i)),"icon":_icon(at("weather_code",i))})
 if not days:fail("Previsioni meteo non disponibili",502)
 result={"source":"Open-Meteo","updated_at":datetime.now(timezone.utc).isoformat(),"timezone":str(raw.get("timezone") or "")[:100],
  "current":{"temperature":_value(current.get("temperature_2m")),"condition":_condition(_value(current.get("weather_code"))),"icon":_icon(_value(current.get("weather_code")),current.get("is_day")!=0),"time":str(current.get("time") or "")[:30]},"days":days,"cached":False}
 with _CACHE_LOCK:
  _CACHE[key]=(time.monotonic(),result)
  _CACHE.move_to_end(key)
  while len(_CACHE)>128:_CACHE.popitem(last=False)
 return result
