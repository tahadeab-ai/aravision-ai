from pathlib import Path
import json, sqlite3
db = sqlite3.connect(':memory:')
db.execute('PRAGMA foreign_keys=ON')
schema=json.loads(next(Path('core/database/schemas').glob('*/1.json')).read_text())['database']
for e in schema['entities']:
    for statement in [e,*e.get('indices',[])]:
        db.execute(statement['createSql'].replace('${TABLE_NAME}',e['tableName']))
db.execute("INSERT INTO documents VALUES('d','مسح',1)")
insert="INSERT INTO pages(id,documentId,position,originalPath,processedPath) VALUES(?,'d',?,?,?)"
for i in [1,0]:
    db.execute(insert,(str(i),i,f'{i}_orig.jpg',f'{i}_proc.jpg'))
assert db.execute("SELECT position,embeddingStatus,ocrText,aiStructuredJson,visualCaption,ocrConfidence,processedByModel FROM pages ORDER BY position").fetchall()==[(i,'PENDING',None,None,None,None,None) for i in [0,1]]
try:
    db.execute(insert,('third',0,'a','b'))
    raise AssertionError('duplicate position')
except sqlite3.IntegrityError:
    pass
db.execute("DELETE FROM documents")
assert db.execute('SELECT COUNT(*) FROM pages').fetchone()[0]==0
print('Room v1 SQL: order, AI defaults, unique position, cascade OK')
