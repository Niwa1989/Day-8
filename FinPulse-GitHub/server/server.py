"""Локальный учебный сервер FinPulse. Только стандартная библиотека Python 3.10+."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import argparse
from contextlib import contextmanager
import hashlib
import hmac
import json
import secrets
import sqlite3
import time

SCHEMA = """
CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY, email TEXT UNIQUE NOT NULL, salt BLOB NOT NULL, password BLOB NOT NULL);
CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY, user_id INTEGER NOT NULL, expires INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS records(user_id INTEGER NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(user_id, kind, id));
"""
KINDS = ('accounts', 'categories', 'transactions', 'budgets')
@contextmanager
def connection(path):
    db=sqlite3.connect(path,timeout=30)
    try:
        with db: yield db
    finally: db.close()


def integer(value, positive=False):
    if type(value) is not int or not -(2**63) <= value < 2**63 or (positive and value <= 0):
        raise ValueError('Invalid money/integer value')

def validate(kind, row):
    if not isinstance(row, dict) or not isinstance(row.get('id'), str) or not 1 <= len(row['id']) <= 100:
        raise ValueError('Invalid record ID')
    if kind != 'categories' and row.get('syncStatus') not in ('PENDING','SYNCED','DELETED'):
        raise ValueError('Invalid syncStatus')
    if kind == 'accounts':
        if row.get('currency') not in ('RUB','USD','EUR') or not str(row.get('name','')).strip(): raise ValueError('Invalid account')
        integer(row['opening']); integer(row.get('balance',row['opening']))
    if kind == 'categories':
        if row.get('type') not in ('INCOME','EXPENSE') or not row.get('title'): raise ValueError('Invalid category')
    if kind == 'transactions':
        integer(row['amount'],True);integer(row['timestamp'])
        if row.get('type') not in ('INCOME','EXPENSE','TRANSFER') or len(row.get('note',''))>10000: raise ValueError('Invalid transaction')
    if kind == 'budgets':
        integer(row['limitAmount'],True)
        import datetime
        datetime.datetime.strptime(row['periodMonth'],'%Y-%m')
        if row.get('currency') not in ('RUB','USD','EUR') or type(row.get('notifyAtPercent')) is not int or not 1<=row['notifyAtPercent']<=99: raise ValueError('Invalid budget')

class FinPulseServer(ThreadingHTTPServer):
    daemon_threads = True
    def __init__(self, address, database):
        self.database = str(database)
        with connection(self.database) as db: db.executescript(SCHEMA)
        super().__init__(address, Handler)

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_): pass  # Пароли и токены не выводятся в журнал.
    def reply(self, code, body):
        raw=json.dumps(body,ensure_ascii=False).encode('utf-8')
        self.send_response(code);self.send_header('Content-Type','application/json; charset=utf-8');self.send_header('Content-Length',str(len(raw)));self.end_headers();self.wfile.write(raw)
    def do_GET(self):
        self.reply(200,{'service':'FinPulse local training server','endpoints':['POST /auth/register','POST /auth/login','POST /sync']})
    def do_POST(self):
        try:
            length=int(self.headers.get('Content-Length','0'))
            if not 0<length<=32_000_000: return self.reply(413,{'error':'Request too large or empty'})
            data=json.loads(self.rfile.read(length))
            if not isinstance(data,dict): raise ValueError('Expected an object')
            with connection(self.server.database) as db:
                if self.path in ('/auth/login','/auth/register'):
                    email=data.get('email',''); password=data.get('password','')
                    if not isinstance(email,str): raise ValueError('Invalid email')
                    email=email.strip().lower()
                    if not isinstance(password,str) or not 8<=len(password)<=128 or '@' not in email or len(email)>254: raise ValueError('Invalid credentials')
                    if self.path.endswith('register'):
                        salt=secrets.token_bytes(16);digest=hashlib.pbkdf2_hmac('sha256',password.encode(),salt,600000)
                        try:
                            cursor=db.execute('INSERT INTO users(email,salt,password) VALUES(?,?,?)',(email,salt,digest));user=cursor.lastrowid
                        except sqlite3.IntegrityError: return self.reply(409,{'error':'Account already exists'})
                    else:
                        row=db.execute('SELECT id,salt,password FROM users WHERE email=?',(email,)).fetchone()
                        salt=row[1] if row else bytes(16)
                        digest=hashlib.pbkdf2_hmac('sha256',password.encode(),salt,600000)
                        if not row or not hmac.compare_digest(digest,row[2]): return self.reply(401,{'error':'Invalid credentials'})
                        user=row[0]
                    token=secrets.token_urlsafe(48)
                    db.execute('INSERT INTO sessions VALUES(?,?,?)',(hashlib.sha256(token.encode()).hexdigest(),user,int(time.time())+30*86400));db.commit()
                    return self.reply(200,{'token':token})
                if self.path != '/sync': return self.reply(404,{'error':'Not found'})
                auth=self.headers.get('Authorization','')
                if not auth.startswith('Bearer '): return self.reply(401,{'error':'Authentication required'})
                token=hashlib.sha256(auth[7:].encode()).hexdigest()
                session=db.execute('SELECT user_id FROM sessions WHERE token=? AND expires>?',(token,int(time.time()))).fetchone()
                if not session: return self.reply(401,{'error':'Session expired'})
                user=session[0]
                # Полный пакет принимается атомарно. Повтор запроса с теми же ID не создаёт дублей.
                db.execute('BEGIN IMMEDIATE')
                for kind in KINDS:
                    rows=data.get(kind,[])
                    if not isinstance(rows,list) or len(rows)>100000: raise ValueError('Invalid batch')
                    for row in rows:
                        validate(kind,row);row=dict(row)
                        if kind!='categories' and row['syncStatus']!='DELETED': row['syncStatus']='SYNCED'
                        db.execute('INSERT INTO records VALUES(?,?,?,?) ON CONFLICT(user_id,kind,id) DO UPDATE SET payload=excluded.payload',(user,kind,row['id'],json.dumps(row,ensure_ascii=False)))
                result={kind:[] for kind in KINDS}
                for kind,payload in db.execute('SELECT kind,payload FROM records WHERE user_id=?',(user,)): result[kind].append(json.loads(payload))
                accounts={a['id']:a for a in result['accounts']};categories={c['id']:c for c in result['categories']}
                for t in result['transactions']:
                    if t['syncStatus']=='DELETED': continue
                    if t.get('accountId') not in accounts: raise ValueError('Account missing')
                    if t['type']=='TRANSFER':
                        a=accounts[t['accountId']];b=accounts.get(t.get('targetAccountId'))
                        if not b or a['id']==b['id'] or a['currency']!=b['currency']: raise ValueError('Invalid transfer')
                    elif t.get('categoryId') not in categories or categories[t['categoryId']]['type']!=t['type']: raise ValueError('Category missing or wrong type')
                db.commit()
                return self.reply(200,result)
        except (ValueError,KeyError,TypeError,UnicodeError) as error: self.reply(422,{'error':str(error)})
        except sqlite3.Error: self.reply(503,{'error':'Storage temporarily unavailable'})
        except (BrokenPipeError,ConnectionResetError): pass

if __name__=='__main__':
    parser=argparse.ArgumentParser(description='FinPulse local server')
    parser.add_argument('--host',default='127.0.0.1');parser.add_argument('--port',type=int,default=8080)
    parser.add_argument('--database',default=str(Path(__file__).with_name('finpulse.db')))
    args=parser.parse_args();server=FinPulseServer((args.host,args.port),args.database)
    print(f'FinPulse server: http://{args.host}:{args.port}/',flush=True)
    try: server.serve_forever()
    except KeyboardInterrupt: pass
    finally: server.server_close()
