"""Attachments stored in the protected personal agenda database."""
from io import BytesIO
from pathlib import PurePosixPath
from urllib.parse import quote
from zipfile import ZIP_DEFLATED, ZipFile

from fastapi import File, Request, UploadFile
from fastapi.responses import Response

from . import private_items

MAX_FILE = 5 * 1024 * 1024
MAX_ACCOUNT = 25 * 1024 * 1024
MAX_FILES = 20
TYPES = {
 '.pdf': 'application/pdf', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg',
 '.png': 'image/png', '.webp': 'image/webp',
 **dict.fromkeys(('.txt', '.csv', '.doc', '.docx', '.xls', '.xlsx', '.ppt',
                  '.pptx', '.odt', '.ods', '.odp', '.rtf'), 'application/octet-stream'),
}
ACCEPT = ','.join(TYPES)


def ensure(c):
 c.execute("""CREATE TABLE IF NOT EXISTS private_item_attachments(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  item_id INTEGER NOT NULL REFERENCES private_items(id) ON DELETE CASCADE,
  name TEXT NOT NULL, mime TEXT NOT NULL, content BLOB NOT NULL)""")
 c.execute("CREATE INDEX IF NOT EXISTS private_item_attachments_item ON private_item_attachments(item_id)")


def require_item(c, uid, item_id):
 if not c.execute("SELECT 1 FROM private_items WHERE id=? AND owner_id=?", (item_id, uid)).fetchone():
  private_items.fail("Impegno non trovato", 404)


def describe(c, uid, item_id):
 require_item(c, uid, item_id)
 rows = c.execute("""SELECT id,name,mime,length(content) AS size
  FROM private_item_attachments WHERE item_id=? ORDER BY id""", (item_id,))
 items = [dict(row) for row in rows]
 used = c.execute("""SELECT COALESCE(SUM(length(a.content)),0)
  FROM private_item_attachments a JOIN private_items i ON i.id=a.item_id
  WHERE i.owner_id=?""", (uid,)).fetchone()[0]
 return {"items": items, "used": used, "limit": MAX_ACCOUNT,
         "file_limit": MAX_FILE, "accept": ACCEPT}


def response(data, name, mime="application/octet-stream", inline=False):
 disposition = "inline" if inline else "attachment"
 return Response(data, media_type=mime, headers={
  "Content-Disposition": f"{disposition}; filename*=UTF-8''{quote(name, safe='')}",
  "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
 })


def attach_routes(app, conn, prefix, authorize):
 path = prefix + "/items/{item_id}/attachments"

 @app.get(path)
 def list_attachments(item_id: int, req: Request):
  identity = authorize(req, False)
  with conn() as c:
   return describe(c, private_items.owner_id(c, identity), item_id)

 @app.post(path)
 async def upload(item_id: int, req: Request, file: UploadFile = File(...)):
  identity = authorize(req, True)
  with conn() as c:
   require_item(c, private_items.owner_id(c, identity), item_id)
  name = PurePosixPath((file.filename or '').replace('\\', '/')).name.strip()
  mime = TYPES.get(PurePosixPath(name).suffix.lower())
  if not mime or name.startswith('.') or len(name.encode('utf-8')) > 180 or not name.isprintable():
   private_items.fail("Nome o formato non consentito")
  content = await file.read(MAX_FILE + 1)
  if not content:
   private_items.fail("Il file è vuoto")
  if len(content) > MAX_FILE:
   private_items.fail("Allegato oltre 5 MB", 413)
  if mime == "application/pdf" and not content.startswith(b'%PDF-'):
   private_items.fail("PDF non valido")
  identity = authorize(req, True)
  with conn() as c:
   c.execute("BEGIN IMMEDIATE")
   info = describe(c, private_items.owner_id(c, identity), item_id)
   if len(info["items"]) >= MAX_FILES or info["used"] + len(content) > MAX_ACCOUNT:
    private_items.fail("Spazio allegati personale esaurito", 413)
   row = c.execute("INSERT INTO private_item_attachments(item_id,name,mime,content) VALUES(?,?,?,?)",
                   (item_id, name, mime, content))
   return {"id": row.lastrowid}

 @app.get(path + "/export")
 def export(item_id: int, req: Request):
  identity = authorize(req, False)
  output = BytesIO()
  with conn() as c, ZipFile(output, "w", ZIP_DEFLATED) as archive:
   require_item(c, private_items.owner_id(c, identity), item_id)
   for row in c.execute("SELECT id,name,content FROM private_item_attachments WHERE item_id=? ORDER BY id", (item_id,)):
    archive.writestr(f"{row['id']}-{row['name']}", row["content"])
  return response(output.getvalue(), "allegati-nextdo.zip", "application/zip")

 @app.get(path + "/{attachment_id}")
 def read(item_id: int, attachment_id: int, req: Request, download: bool = False):
  identity = authorize(req, False)
  with conn() as c:
   require_item(c, private_items.owner_id(c, identity), item_id)
   row = c.execute("SELECT name,mime,content FROM private_item_attachments WHERE id=? AND item_id=?",
                   (attachment_id, item_id)).fetchone()
   if not row:
    private_items.fail("Allegato non trovato", 404)
  return response(row["content"], row["name"], row["mime"], not download and row["mime"] == "application/pdf")

 @app.delete(path + "/{attachment_id}")
 def remove(item_id: int, attachment_id: int, req: Request):
  identity = authorize(req, True)
  with conn() as c:
   require_item(c, private_items.owner_id(c, identity), item_id)
   if not c.execute("DELETE FROM private_item_attachments WHERE id=? AND item_id=?", (attachment_id, item_id)).rowcount:
    private_items.fail("Allegato non trovato", 404)
  return {"ok": True}
