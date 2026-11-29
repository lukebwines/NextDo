"""Opt-in personal weather lookups. Only explicit requests contact Open-Meteo."""
import math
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
 raw=json_fetch("https://api.open-meteo.com/v1/forecast?"+urlencode({
  "latitude":lat,"longitude":lon,"timezone":"auto","forecast_days":14,
  "current":"temperature_2m,weather_code","daily":"weather_code,temperature_2m_min,temperature_2m_max,precipitation_probability_max",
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
  days.append({"date":day,"min":at("temperature_2m_min",i),"max":at("temperature_2m_max",i),"rain":at("precipitation_probability_max",i),"condition":_condition(at("weather_code",i))})
 if not days:fail("Previsioni meteo non disponibili",502)
 return {"source":"Open-Meteo","updated_at":datetime.now(timezone.utc).isoformat(),"timezone":str(raw.get("timezone") or "")[:100],
  "current":{"temperature":_value(current.get("temperature_2m")),"condition":_condition(_value(current.get("weather_code"))),"time":str(current.get("time") or "")[:30]},"days":days}
