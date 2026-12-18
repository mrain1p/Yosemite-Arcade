"""Run a JS file in the phone's Chrome tab whose address ends with /stream (RomM's stream page); print the result.
Needs: adb forward tcp:9333 localabstract:chrome_devtools_remote, and pip install websocket-client."""
import json, sys, urllib.request, websocket
tabs = json.load(urllib.request.urlopen('http://127.0.0.1:9333/json'))
tab = [t for t in tabs if t['type'] == 'page' and t['url'].rstrip('/').endswith('/stream')][0]
ws = websocket.create_connection(tab['webSocketDebuggerUrl'], suppress_origin=True)
ws.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {
    'expression': open(sys.argv[1], encoding='utf-8').read(), 'returnByValue': True, 'awaitPromise': True}}))
print(json.loads(ws.recv())['result']['result'].get('value', ''))
