"""Run after npm run build. Requires Python Playwright and Chromium.
Serve only local dist assets and fixtures, with all browser traffic intercepted.
"""
from pathlib import Path
from urllib.parse import urlparse
import os, shutil, re
from playwright.sync_api import sync_playwright

dist = Path(__file__).resolve().parents[1] / 'dist'
out = Path(os.environ.get('SHOTS','/tmp/workbench'))
out.mkdir(exist_ok=True)
base = 'http://workbench.test'
date = '2026-12-25T08:45:10'
admin = dict(id='1',username='alex',displayName='Alex Chen',role='ADMIN',status='ACTIVE',createdAt=date)
dev = dict(admin,id='2',username='li',displayName='Li Ming',role='DEVELOPER')
project = dict(id='p',name='Commerce',code='commerce',status='ACTIVE',createdAt=date)
env = dict(project,id='e',name='Staging',projectId='p',projectName='Commerce',projectCode='commerce',code='staging',clusterName='sandbox',namespace='staging')
service = dict(env,id='s',serviceName='Orders API',serviceCode='orders-api',environmentId='e',environmentName='Staging',environmentCode='staging',buildType='MAVEN',replicas=2,servicePort=8080)
policy = dict(service,helmChartPath='deploy/chart',helmReleaseName='orders',approvalRequired=True)
run = dict(id='1042',serviceId='s',projectId='p',environmentId='e',status='SUCCESS',createdAt=date,gitRef='release/2.4',parameterSnapshot='{}')
artifact = dict(id='a',imageRepository='registry.test/orders',imageTag='v2.4',imageDigest='sha256:'+'ab'*32,pipelineRunId='1042',status='PUBLISHED')
snapshot = dict(mode='mock',workloads=[dict(name=n,image='registry.test/'+n+':v2.4',ready=i,desired=2) for n,i in [('orders-api',2),('payments',1),('catalog',2)]],
    pods=[dict(name='worker-'+str(i),phase='Running',ready=i!=2,restarts=i,containers=['app','sidecar']) for i in range(3)],
    events=[dict(type='Warning',reason='Unhealthy',target='worker-2',message='Readiness check',time=date)])
def page(*items):
    return dict(records=items,current=1,size=10,total=len(items),pages=1)

fixtures = {
 'login':dict(accessToken='mock',user=admin),'logout':None,
 'dashboard':dict(projects=2,services=3,environments=2,waiting=1,builds=12,succeeded=10,failed=1,deployed=5),
 'projects':page(project,dict(project,id='q',name='Analytics and observability platform',code='analytics')),
 'p':project,'environments':page(env,dict(env,id='f',name='Testing',code='test')),
 'environment-options':[env],'environment-bindings':page(service),'services':page(service),
 'release-configuration':dict(buildType='MAVEN',defaultBranch='main',environmentPolicies=[policy]),
 'pipeline-runs':[run,dict(run,id='1043',status='RUNNING')], 'details':dict(run=run,seconds=42),
 'image-artifacts':[artifact], 'deployments':[dict(run,imageArtifactId='a',operationType='DEPLOY',helmReleaseName='orders')],
 'reviews':[dict(id='r',review_state='WAITING',created_at=date,requested_by='li',service='orders',environment='Staging',actionable=True,tag='v2.4',operation_type='DEPLOY')],
 'grants':[dict(id='2',username='li',display_name='Li Ming',request=True,review=False)],
 'configuration-audit':[],'rights':dict(request=True),'users':[admin,dev],
 '2':None,'runtime':snapshot,'logs':'INFO ready\nWARN retry\nERROR timeout'
}
requests,errors=[],[]
def intercept(route):
    u=urlparse(route.request.url)
    if u.hostname!='workbench.test':
        errors.append(u.hostname)
        return route.abort()
    if u.path.startswith('/api/'):
        requests.append((route.request.method,u.path,u.query))
        key=u.path.split('/')[-1]
        if key not in fixtures:
            errors.append(u.path)
            return route.abort()
        data=['p'] if u.path=='/api/v1/users/2/projects' else fixtures[key]
        return route.fulfill(json=dict(success=True,data=data,message=''))
    path=dist/u.path.lstrip('/') if u.path.startswith('/assets/') else dist/'index.html'
    return route.fulfill(path=path)

with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=shutil.which('chromium'))
    p=browser.new_page(service_workers='block')
    p.route('**/*',intercept)
    p.on('pageerror',lambda e:errors.append(str(e)))
    p.set_default_timeout(4000)
    def go(path):
        p.goto(base+'/'+path)
        p.wait_for_selector('h1')
        p.wait_for_timeout(220)
    def shot(name):
        assert p.evaluate('document.documentElement.scrollWidth <= innerWidth')
        p.screenshot(path=out/(name+'.png'),animations='disabled')
    try:
        p.goto(base+"/login")
        if not os.environ.get("ONLY_INTERACTIONS"):
            for width,height in [(1440,900),(1280,800)]:
                p.set_viewport_size(dict(width=width,height=height))
                for lang,theme in [('zh-CN','light'),('en-US','dark'),('en-US','light'),('zh-CN','dark')]:
                    p.goto(base+'/login')
                    p.evaluate('([l,t])=>{localStorage.clear();localStorage.setItem("workbench.locale",l);localStorage.setItem("workbench.theme",t)}',[lang,theme])
                    prefix=f'{width}-{lang}-{theme}-'
                    go('login')
                    shot(prefix+'login')
                    p.locator('input').first.fill('alex')
                    p.locator('input[type=password]').fill('fixture')
                    p.locator('.login-button').click()
                    p.wait_for_url('**/dashboard')
                    for path in ['dashboard','projects','environments','microservices','pipelines','deployments','reviews','runtime','settings/users']:
                        go(path)
                        assert urlparse(p.url).path=='/'+path
                        if lang=='en-US':
                            han=re.findall('[一-龥]+',p.locator('body').inner_text().replace('中文',''))
                            if han:errors.append((path,han))
                        shot(prefix+path.replace('/','-'))
                    p.locator('.top button').last.click()
                    p.wait_for_url('**/login')
                    print(prefix,errors[:4],flush=True)
        p.evaluate('u=>{localStorage.setItem("devops-current-user",JSON.stringify(u));localStorage.setItem("devops-access-token","fixture");localStorage.setItem("workbench.locale","en-US");localStorage.setItem("workbench.theme","dark")}',admin)
        p.set_viewport_size(dict(width=1440,height=900))
        go('runtime')
        def click(text,scope='body'):
            p.locator(scope).get_by_text(text,exact=True).first.click()
        click('orders-api','.tree')
        p.wait_for_selector('.inspector')
        assert not any(path.endswith('/logs') for _,path,_ in requests)
        click('worker-1','.tree')
        click('Logs','.inspector')
        p.wait_for_selector('.inspector .console')
        p.wait_for_timeout(300)
        assert 'INFO ready' in p.locator('.inspector .console').inner_text()
        assert 'pod=worker-1&container=app' in requests[-1][2]
        shot('runtime-log-dark')
        handle=p.locator('.el-splitter-bar__dragger').first.bounding_box()
        before=p.locator('.inspector').bounding_box()['width']
        p.mouse.move(handle['x']+handle['width']/2,handle['y']+60)
        p.mouse.down()
        p.mouse.move(handle['x']-50,handle['y']+60,steps=6)
        p.mouse.up()
        p.wait_for_timeout(180)
        assert p.locator('.inspector').bounding_box()['width']>before+25
        p.keyboard.press('Tab')
        p.locator('.tree button').first.hover()
        shot('focus-hover')
        requests_before=len(requests)
        p.locator('.language').click()
        p.locator('button[title="切换主题"]').click()
        p.wait_for_timeout(300)
        assert requests_before==len(requests)
        shot('runtime-log-light')
        click('Testing','.tree')
        p.wait_for_url('**/*env=f*')
        p.reload()
        p.wait_for_selector('.tree .branch button.active:has-text("Testing")')
        assert 'INFO ready' not in p.locator('body').inner_text()
        p.locator('button[title="资源栏"]').click()
        assert not p.locator('.tree').is_visible()
        p.locator('button[title="资源栏"]').click()
        p.locator('a[href="/projects"]').first.click()
        p.wait_for_selector('.table-card')
        p.go_back()
        p.wait_for_selector('.stat-grid')
        p.go_forward()
        p.wait_for_selector('.table-card')
        p.locator('.language').click()
        p.locator('.action-create').first.click()
        p.wait_for_selector('.el-dialog')
        shot('project-dialog')
        p.keyboard.press('Escape')
        p.locator('.operation-column button[title="Disable"]').first.click()
        click('Cancel','.el-message-box')
        go('pipelines')
        click('Start build')
        click('Cancel','.el-message-box')
        click('Details & logs')
        p.wait_for_selector('.details')
        shot('build-drawer')
        go('deployments')
        click('Deploy','.el-table')
        click('Cancel','.el-message-box')
        go('reviews')
        click('Reviews','.el-table')
        click('Reject release')
        click('OK','.el-message-box')
        p.wait_for_selector('.el-message-box__errormsg')
        click('Cancel','.el-message-box')
        go('settings/users')
        click('Li Ming · li','.tree')
        p.wait_for_selector('.grant-form')
        click('Revoke','.permission-card')
        click('Cancel','.el-message-box')
        go('projects/p/environments')
        go('projects/p/services')
        go('projects/p/environments/e/services')
        p.evaluate('u=>localStorage.setItem("devops-current-user",JSON.stringify(u))',dev)
        go('settings/users')
        assert p.url.endswith('/dashboard')
        assert not p.locator('a[href="/settings/users"]').count()
        go('pipelines')
        assert 'Start build' not in p.locator('body').inner_text()
        p.set_viewport_size(dict(width=390,height=844))
        go('runtime')
        shot('runtime-mobile')
        snapshot['mode']='disabled'
        go('runtime')
        p.wait_for_selector('.el-empty')
        snapshot['mode']='kubernetes'
        go('runtime')
        assert 'kubernetes' in p.locator('#mode').text_content()
        p.clock.install()
        go('runtime')
        def polls():
            return sum(path.endswith('/runtime') for _,path,_ in requests)
        n=polls()
        p.clock.fast_forward(30001)
        p.wait_for_timeout(200)
        assert polls()==n+1
        p.evaluate("Object.defineProperty(document,'hidden',{configurable:true,value:true})")
        p.clock.fast_forward(30001)
        p.wait_for_timeout(200)
        assert polls()==n+1
        p.evaluate("delete document.hidden")
        p.locator('.rail a[href="/dashboard"]').click()
        p.wait_for_selector('.stat-card')
        p.clock.fast_forward(30001)
        p.wait_for_timeout(200)
        assert polls()==n+1
        assert all(method=='GET' or '/auth/' in path for method,path,_ in requests)
        # Exercise only in-memory mutation endpoints after confirming all prior actions were read-only.
        p.evaluate('u=>localStorage.setItem("devops-current-user",JSON.stringify(u))',admin)
        p.set_viewport_size(dict(width=1280,height=800))
        fixtures['projects']['total']=22
        fixtures['projects']['pages']=3
        fixtures['projects']['records'][1]['status']='DISABLED'
        go('projects')
        p.locator('.filter-field input').first.fill('commerce')
        click('Search','.filter-actions')
        p.wait_for_timeout(200)
        assert 'keyword=commerce' in requests[-1][2]
        click('Reset','.filter-actions')
        p.locator('.btn-next').click()
        p.wait_for_timeout(200)
        assert 'current=2' in requests[-1][2]
        p.locator('.el-table__body .el-checkbox').last.click()
        p.locator('.table-toolbar .action-delete').click()
        click('Cancel','.el-message-box')
        p.locator('.action-create').first.click()
        p.locator('.el-dialog:visible input').first.fill('demo')
        p.locator('.el-dialog:visible input').nth(1).fill('Demo')
        click('Create','.el-dialog:visible')
        p.wait_for_selector('.el-dialog',state='hidden')
        p.locator('button[title="Edit"]').first.click()
        click('Save','.el-dialog:visible')
        p.wait_for_selector('.el-dialog',state='hidden')
        click('Commerce','.tree')
        p.wait_for_selector('.el-drawer')
        go('deployments')
        click('Roll back here','.el-table')
        click('Cancel','.el-message-box')
        go('reviews')
        click('Environment access')
        click('Save access')
        p.wait_for_timeout(250)
        click('Configuration audit')
        assert 'No configuration changes' in p.locator('body').inner_text()
        writes=[(method,path) for method,path,_ in requests if method!='GET' and '/auth/' not in path]
        assert writes==[('POST','/api/v1/projects'),('PUT','/api/v1/projects/p'),('PUT','/api/v1/projects/p/environments/e/grants/2')],writes
    except Exception:
        print(p.locator('body').inner_text()[-550:])
        shot('failure')
        raise
    finally:
        print(errors[:8],requests[-4:])
        browser.close()
    assert not errors
