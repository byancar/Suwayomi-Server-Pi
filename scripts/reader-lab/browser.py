'''Measure the real WebUI and emit only aggregate browser metrics.'''
import json
import time
from selenium import webdriver
from selenium.webdriver.chrome.service import Service


def chromium():
    opts = webdriver.ChromeOptions()
    opts.set_capability('goog:loggingPrefs', {'performance': 'ALL'})
    opts.binary_location = '/usr/bin/chromium'
    # Only for the disposable container with no external network or live data.
    for opt in ['--headless', '--no-sandbox', '--disable-gpu', '--window-size=1280,900',
                '--disable-background-networking', '--disable-dev-shm-usage']:
        opts.add_argument(opt)
    return webdriver.Chrome(service=Service('/usr/bin/chromedriver'), options=opts)


OBSERVER = '''
performance.setResourceTimingBufferSize(5000);
window.lab = {first:0, visible:0, loaded:0, outside:0};
document.addEventListener('load', e=>{
  const el=e.target;
  if (!(el instanceof HTMLImageElement) || !el.closest('a[href*="/manga/"]') || el.naturalWidth<50) return;
  const r=el.getBoundingClientRect();
  lab.loaded++;
  if(r.bottom>0 && r.top<innerHeight && r.width>0) {
    lab.visible++;
    if(!lab.first) lab.first=performance.now();
  } else lab.outside++;
},true);
'''
RESULT = '''
const resources=performance.getEntriesByType('resource');
const covers=resources.filter(e=>/^http/.test(e.name) && e.name.includes('/thumbnail'));
const gql=resources.filter(e=>e.name.includes('/graphql'));
return {...lab, cards:document.querySelectorAll('a[href*="/manga/"]').length,
  requests:covers.length, repeated:covers.length-new Set(covers.map(e=>e.name)).size,
  transfer:covers.reduce((n,e)=>n+e.transferSize,0),

  graphql:gql.length,slowestQuery:Math.round(Math.max(0,...gql.map(e=>e.duration))),
  firstRequest:Math.round(Math.min(...covers.map(e=>e.startTime))), maxImageMs:Math.round(Math.max(0,...covers.map(e=>e.duration)))};
'''


def timeline(browser):
    requests = {}
    rows = []
    hits = set()
    for record in browser.get_log('performance'):
        msg = json.loads(record['message'])['message']
        event = msg['method']
        args = msg['params']
        key = args.get('requestId')
        if event == 'Network.requestWillBeSent':
            req = args['request']
            path = req['url'].split('?')[0]
            if path.endswith('/graphql'):
                try:
                    op = json.loads(req.get('postData', '{}')).get('operationName')
                except (ValueError, AttributeError):
                    op = None
                label = op if op in ('GET_LIBRARY_INDEX', 'GET_LIBRARY_GRID', 'GET_ABOUT') else 'other'
            elif path.endswith('/thumbnail'):
                label = 'cover'
            elif req['url'].endswith('/library'):
                label = 'navigation'
            else:
                continue
            requests[key] = (label, args['timestamp'])
        elif event == 'Network.requestServedFromCache' or (
            event == 'Network.responseReceived' and args['response'].get('fromDiskCache')
        ):
            hits.add(key)
        elif event == 'Network.loadingFinished' and key in requests:
            label, start = requests[key]
            rows.append((label, start, args['timestamp'], args['encodedDataLength'], key))
    origin = min((r[1] for r in rows), default=0)
    return dict(coverBytes=sum(row[3] for row in rows if row[0] == 'cover'),
                cacheHits=sum(row[0] == 'cover' and row[4] in hits for row in rows),
                operations=[[name, round(1000*(start-origin)), round(1000*(end-origin))]
                            for name, start, end, _, _ in rows if name not in ('cover', 'navigation')])


def live(browser):
    browser.execute_cdp_cmd('Page.addScriptToEvaluateOnNewDocument', {'source': OBSERVER})
    for run in range(2):
        browser.get('http://127.0.0.1:4567/library')
        for _ in range(120):
            if browser.execute_script('return window.lab?.first>0'):
                break
            time.sleep(.25)
        time.sleep(3)
        print(json.dumps(dict(live=run, **browser.execute_script(RESULT), **timeline(browser))), flush=True)
    browser.get('about:blank')


if __name__ == '__main__':
    with chromium() as driver:
        live(driver)
