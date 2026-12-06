"""Integration checks against the isolated test service only. Never accepts a production DB.
Run on test host: python3 test_stock_alert_config.py /home/jshERP-test/stock-alert-release/config/application.properties
Creates two dedicated demo companies, leaves their sample data for browser acceptance.
"""
import sys, json, uuid, hashlib, time, subprocess, secrets
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
import pymysql

p = dict(line.strip().split('=', 1) for line in Path(sys.argv[1]).read_text().splitlines()
         if '=' in line and not line.strip().startswith('#'))
assert '/jsh_ert_test?' in p['spring.datasource.url'] or p['spring.datasource.url'].endswith('/jsh_ert_test')
assert p['spring.redis.port'] == '6381' and p['server.port'] == '9998'
c = pymysql.connect(host='127.0.0.1', user=p['spring.datasource.username'], password=p['spring.datasource.password'],
                    database='jsh_ert_test', charset='utf8mb4', autocommit=True)
x = c.cursor()
base = 'http://127.0.0.1:3001/jshERP-boot'
def sql(s, args=()):
    x.execute(s, args)
    return x.fetchall()
def redis(*args):
    return subprocess.check_output(['/usr/bin/redis-cli','-p','6381','--raw']+list(args)).decode().strip()
def api(path, token=None, body=None):
    headers = {'Content-Type':'application/json'}
    if token: headers['X-Access-Token'] = token
    req = Request(base+path, headers=headers, data=None if body is None else json.dumps(body).encode())
    try:
        with urlopen(req,timeout=90) as r: return json.load(r)
    except HTTPError as e:
        try: return json.loads(e.read())
        except ValueError: return {'code':e.code}
def session(uid, tid):
    token=uuid.uuid4().hex+'_'+str(tid); redis('HSET',token,'userId',str(uid)); redis('EXPIRE',token,'1800');return token
def insert(table, row):
    cols=','.join('`'+k+'`' for k in row)
    sql('INSERT INTO '+table+'('+cols+') VALUES ('+','.join(['%s']*len(row))+')',tuple(row.values()))

A,B,EMP=900001,900002,900003
assert not sql('SELECT id FROM jsh_user WHERE id IN (%s,%s,%s)',(A,B,EMP)), 'Fixtures already exist; inspect before rerunning.'
password='Test-'+secrets.token_urlsafe(10)
if not sql("SELECT id FROM jsh_function WHERE number='010104'"):
    insert('jsh_function',dict(id=262,number='010104',name='库存预警',parent_number='0101',enabled=1,delete_flag='0'))
functions=''.join('['+str(r[0])+']' for r in sql("SELECT id FROM jsh_function WHERE IFNULL(delete_flag,'0')<>'1'"))
for tid,name in [(A,'alert_test_a'),(B,'alert_test_b')]:
    insert('jsh_tenant',dict(tenant_id=tid,login_name=name,user_num_limit=10,type='0',enabled=1,create_time='2026-01-01',expire_time='2036-01-01',delete_flag='0'))
    insert('jsh_user',dict(id=tid,tenant_id=tid,username='预警测试公司'+name[-1],login_name=name,password=hashlib.md5(password.encode()).hexdigest(),ismanager=0,isystem=0,status=0,delete_flag='0'))
    insert('jsh_role',dict(id=tid,name='测试管理员',type='公共',price_limit='1',enabled=1,tenant_id=tid,delete_flag='0'))
    insert('jsh_user_business',dict(type='UserRole',key_id=str(tid),value='['+str(tid)+']',tenant_id=tid,delete_flag='0'))
    insert('jsh_user_business',dict(type='RoleFunctions',key_id=str(tid),value=functions,tenant_id=tid,delete_flag='0'))
    insert('jsh_depot',dict(id=tid,name='测试仓库',tenant_id=tid,enabled=1,delete_flag='0'))
insert('jsh_user',dict(id=EMP,tenant_id=A,username='测试员工',login_name='alert_test_staff',password=hashlib.md5(password.encode()).hexdigest(),ismanager=1,isystem=0,status=0,delete_flag='0'))
insert('jsh_user_business',dict(type='UserRole',key_id=str(EMP),value='['+str(A)+']',tenant_id=A,delete_flag='0'))
for mid,tid,state in [(900101,A,'STOCK_ALERT'),(900102,A,'RISK_IGNORED'),(900103,B,'STOCK_ALERT')]:
    insert('jsh_material',dict(id=mid,tenant_id=tid,name='周期测试商品'+str(mid),unit='件',enabled=1,delete_flag='0',stock_alert_status=state,last_six_months_sales=100,stock_alert_ignored_at='2026-01-01' if state=='RISK_IGNORED' else None))
    insert('jsh_material_extend',dict(material_id=mid,bar_code=str(mid),commodity_unit='件',commodity_decimal=10,default_flag='1',tenant_id=tid,delete_flag='0'))
    insert('jsh_material_current_stock',dict(material_id=mid,depot_id=tid,current_number=50,tenant_id=tid,delete_flag='0'))
    for months,qty in [(1,20),(5,80)]:
        sql("INSERT INTO jsh_depot_head(type,sub_type,status,oper_time,tenant_id,delete_flag,number) VALUES ('出库','销售','1',DATE_SUB(NOW(),INTERVAL %s MONTH),%s,'0',%s)",(months,tid,'ALERT-TEST-'+str(mid)+'-'+str(months)))
        head=x.lastrowid
        insert('jsh_depot_item',dict(header_id=head,material_id=mid,depot_id=tid,basic_number=qty,oper_number=qty,tenant_id=tid,delete_flag='0'))

Path('/home/jshERP-test/stock-alert-release/demo-credentials.txt').write_text('公司A: alert_test_a\n公司B: alert_test_b\n员工: alert_test_staff\n密码: '+password+'\n')
Path('/home/jshERP-test/stock-alert-release/demo-credentials.txt').chmod(0o600)
a,b,staff=session(A,A),session(B,B),session(EMP,A)
checks=[]
def check(label, condition):
    assert condition,label
    checks.append(label);print('PASS',label,flush=True)
check('default six months',api('/stockAlertSettings',a)['data']['months']==6)
check('owner may edit',api('/stockAlertSettings',a)['data']['canEdit'])
check('staff reads shared setting',not api('/stockAlertSettings',staff)['data']['canEdit'])
check('staff cannot write',api('/stockAlertSettings',staff,dict(months=3,version=0))['code']==403)
for invalid in [0,25,1.5,'3',None]:
    check('reject invalid months '+str(invalid),api('/stockAlertSettings',a,dict(months=invalid,version=0))['code']==400)
check('reject tenant override',api('/stockAlertSettings',a,dict(months=3,version=0,tenantId=B))['code']==400)
before=sql('SELECT material_id,current_number FROM jsh_material_current_stock ORDER BY id')
started=time.monotonic();r=api('/stockAlertSettings',a,dict(months=3,version=0));elapsed=time.monotonic()-started
check('save and recalculate',r['code']==200)
check('three month sales and status',sql('SELECT stock_alert_status,last_six_months_sales FROM jsh_material WHERE id=900101')[0]==('NO_RISK',20))
check('ignored decision retained, cache refreshed',sql('SELECT stock_alert_status,last_six_months_sales,stock_alert_ignored_at FROM jsh_material WHERE id=900102')[0][:2]==('RISK_IGNORED',20))
check('other company unchanged',sql('SELECT stock_alert_status,last_six_months_sales FROM jsh_material WHERE id=900103')[0]==('STOCK_ALERT',100))
check('staff sees three months',api('/stockAlertSettings',staff)['data']['months']==3)
check('unchanged setting skips recompute',api('/stockAlertSettings',a,dict(months=3,version=1))['code']==200)
check('stale version rejected',api('/stockAlertSettings',a,dict(months=6,version=0))['code']==409)
check('rapid edits rejected',api('/stockAlertSettings',a,dict(months=6,version=1))['code']==409)
sql('UPDATE jsh_stock_alert_config SET updated_at=DATE_SUB(NOW(),INTERVAL 2 MINUTE) WHERE tenant_id=%s',(A,))
r=api('/stockAlertSettings',a,dict(months=6,version=1))
check('switch back to six months',r['code']==200 and sql('SELECT stock_alert_status,last_six_months_sales FROM jsh_material WHERE id=900101')[0]==('STOCK_ALERT',100))
check('inventory unchanged',before==sql('SELECT material_id,current_number FROM jsh_material_current_stock ORDER BY id'))
check('cross tenant refocus denied',api('/depotItem/focusStockRisk',a,dict(materialId=900103))['code']!=200)
check('own refocus works',api('/depotItem/focusStockRisk',a,dict(materialId=900102))['code']==200)
sql('UPDATE jsh_stock_alert_config SET updated_at=DATE_SUB(NOW(),INTERVAL 2 MINUTE) WHERE tenant_id=%s',(A,))
sql("RENAME TABLE jsh_stock_alert_config_history TO jsh_stock_alert_config_history_test_hold")
try:
    snapshot=sql('SELECT id,stock_alert_status,last_six_months_sales,stock_alert_updated_at FROM jsh_material WHERE tenant_id=%s ORDER BY id',(A,))
    r=api('/stockAlertSettings',a,dict(months=3,version=2))
    check('failed calculation rolls back config',r.get('code')!=200 and api('/stockAlertSettings',a)['data']['months']==6)
    check('failed calculation rolls back partial results',snapshot==sql('SELECT id,stock_alert_status,last_six_months_sales,stock_alert_updated_at FROM jsh_material WHERE tenant_id=%s ORDER BY id',(A,)))
finally: sql('RENAME TABLE jsh_stock_alert_config_history_test_hold TO jsh_stock_alert_config_history')
captcha=api('/user/randomImage')['data'];code=redis('GET','captcha_codes:'+captcha['uuid'])
login=api('/user/login',body=dict(loginName='alert_test_a',password=hashlib.md5(password.encode()).hexdigest(),uuid=captcha['uuid'],code=code))
check('browser login flow',login['code']==200 and bool(login['data'].get('token')))
r=api('/depotItem/getMaterialStockWithDailyOutOptimized?currentPage=1&pageSize=10',a)
check('dashboard endpoint',r['code']==200 and r['data']['stockAlertMonths']==6)
print(json.dumps({'passed':len(checks),'two_product_recalculation_seconds':round(elapsed,3)}))
for token in [a,b,staff]:redis('DEL',token)
c.close()
