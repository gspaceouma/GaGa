"""Exercise the additive upgrade against the released Room schema and real SQLite."""
import json
from pathlib import Path
import re
import sqlite3
import sys

root = Path(__file__).resolve().parents[1]
schemas = root / 'core/database/schemas/app.gagachat.core.database.GagaDatabase'
old = json.loads((schemas / '9.json').read_text())
entity = next(e for e in old['database']['entities'] if e['tableName'] == 'messages')
connection = sqlite3.connect(':memory:')
connection.execute(entity['createSql'].replace('${TABLE_NAME}', 'messages'))
columns = connection.execute('pragma table_info(messages)').fetchall()
values = {c[1]: (0 if c[2] == 'INTEGER' else 'legacy') if c[3] else None for c in columns}
values.update(localId='legacy-contact', contactName='Old shared person', contactPhone='+8801700000000', status='PENDING', type='CONTACT')
connection.execute('insert into messages (' + ','.join(values) + ') values (' + ','.join('?' for _ in values) + ')', list(values.values()))
before = connection.execute('select * from messages').fetchone()
source = (root / 'core/database/src/main/kotlin/app/gagachat/core/database/GagaDatabase.kt').read_text()
sql = re.search(r'val MIGRATION_9_10.*?db.execSQL\("([^"\n]+)"\)', source, re.S).group(1)
connection.execute(sql)
after = connection.execute('select * from messages').fetchone()
assert after[:-1] == before and after[-1] is None, 'Existing messages changed during upgrade'
assert connection.execute('pragma table_info(messages)').fetchall()[-1][1:4] == ('contactUserId', 'TEXT', 0)
new_path = schemas / '10.json'
if new_path.exists():
    new = json.loads(new_path.read_text())
    fields = next(e for e in new['database']['entities'] if e['tableName'] == 'messages')['fields']
    assert {f['columnName'] for f in fields} == set(values) | {'contactUserId'}
    assert next(f for f in fields if f['columnName'] == 'contactUserId')['notNull'] is False
    if '--print-schema' in sys.argv:
        print('GAGA_ROOM_SCHEMA_10=' + json.dumps(new, separators=(',', ':')))
print('Contact-card migration preserved the legacy message and pending-send state')
