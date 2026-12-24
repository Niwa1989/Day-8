import copy
import importlib.util
import json
from pathlib import Path
import tempfile
import threading
import unittest
import urllib.request
import urllib.error
spec=importlib.util.spec_from_file_location('finpulse_server',Path(__file__).with_name('server.py'))
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)

class ServerTests(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory()
  self.server=module.FinPulseServer(('127.0.0.1',0),Path(self.tmp.name)/'test.db')
  self.thread=threading.Thread(target=self.server.serve_forever,daemon=True);self.thread.start()
  self.url='http://127.0.0.1:'+str(self.server.server_port)
 def tearDown(self):
  self.server.shutdown();self.server.server_close();self.thread.join();self.tmp.cleanup()
 def post(self,path,data,token=None):
  headers={'Content-Type':'application/json'}
  if token:headers['Authorization']='Bearer '+token
  request=urllib.request.Request(self.url+path,json.dumps(data).encode(),headers,method='POST')
  try:
   with urllib.request.urlopen(request,timeout=10) as r:return r.status,json.load(r)
  except urllib.error.HTTPError as e:return e.code,json.load(e)
 def register(self,email='test@example.com'):
  code,body=self.post('/auth/register',{'email':email,'password':'example-password'})
  self.assertEqual(code,200,body);return body['token']
 def batch(self):
  return {'accounts':[{'id':'a','name':'Карта','opening':10000,'balance':9000,'currency':'RUB','colorHex':'#466B56','syncStatus':'PENDING'}],
    'categories':[{'id':'food','title':'Продукты','type':'EXPENSE','iconName':'circle','colorHex':'#466B56'}],
    'transactions':[{'id':'t','accountId':'a','categoryId':'food','amount':1000,'type':'EXPENSE','timestamp':1000,'note':'Тест','syncStatus':'PENDING','targetAccountId':None}],
    'budgets':[]}
 def test_registration_and_login(self):
  self.register()
  self.assertEqual(self.post('/auth/register',{'email':'test@example.com','password':'example-password'})[0],409)
  self.assertEqual(self.post('/auth/login',{'email':'test@example.com','password':'wrong-pass'})[0],401)
  self.assertEqual(self.post('/auth/login',{'email':'test@example.com','password':'example-password'})[0],200)
 def test_auth_required(self):
  self.assertEqual(self.post('/sync',{})[0],401)
  self.assertEqual(self.post('/sync',{},'invalid')[0],401)
 def test_sync_idempotence_and_unicode(self):
  token=self.register()
  for _ in range(2):
   code,body=self.post('/sync',self.batch(),token);self.assertEqual(code,200,body)
   self.assertEqual(len(body['transactions']),1);self.assertEqual(body['transactions'][0]['syncStatus'],'SYNCED')
   self.assertEqual(body['accounts'][0]['name'],'Карта')
 def test_two_devices_and_deletion(self):
  token=self.register();self.post('/sync',self.batch(),token)
  code,body=self.post('/sync',{},token);self.assertEqual(code,200);self.assertEqual(body['transactions'][0]['amount'],1000)
  change=copy.deepcopy(self.batch());change['transactions'][0]['syncStatus']='DELETED'
  self.assertEqual(self.post('/sync',change,token)[0],200)
  self.assertEqual(self.post('/sync',{},token)[1]['transactions'][0]['syncStatus'],'DELETED')
 def test_user_isolation(self):
  first=self.register();second=self.register('other@example.com')
  self.post('/sync',self.batch(),first)
  self.assertEqual(self.post('/sync',{},second)[1]['transactions'],[])
 def test_atomic_invalid_batch(self):
  token=self.register();batch=self.batch();batch['transactions'][0]['amount']=-1
  self.assertEqual(self.post('/sync',batch,token)[0],422)
  self.assertEqual(self.post('/sync',{},token)[1]['accounts'],[])
 def test_transfer_validation_and_rollback(self):
  token=self.register();batch=self.batch();batch['transactions'][0].update(type='TRANSFER',targetAccountId='a')
  self.assertEqual(self.post('/sync',batch,token)[0],422)
  self.assertEqual(self.post('/sync',{},token)[1]['accounts'],[])
 def test_ten_thousand_records(self):
  token=self.register();batch=self.batch();sample=batch['transactions'][0]
  batch['transactions']=[dict(sample,id=f't{i}',amount=i+1) for i in range(10000)]
  code,body=self.post('/sync',batch,token);self.assertEqual(code,200,body)
  self.assertEqual(len(body['transactions']),10000)
  self.assertEqual(len(self.post('/sync',{},token)[1]['transactions']),10000)
 def test_money_must_be_integer(self):
  token=self.register();batch=self.batch();batch['transactions'][0]['amount']=1.5
  self.assertEqual(self.post('/sync',batch,token)[0],422)

if __name__=='__main__':unittest.main()
