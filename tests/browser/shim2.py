import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio, json
from playwright.async_api import async_playwright
shim=open(ASSETS + 'padshim.js').read()
tv=open(ASSETS + 'tv.js').read()
PRE="window.ArcadeTV={sent:[],postMessage(m){this.sent.push(m)}};"
STREAM='''<div class="r-v2-stage__bar">
<button onclick="log.push('mute')"><i class="mdi mdi-volume-high"></i></button>
<div class="r-v2-stream__volume"><div role="slider" aria-valuenow="50" tabindex="0" id="sl"></div></div>
<button onclick="log.push('save')"><i class="mdi mdi-content-save-outline"></i></button>
<button onclick="log.push('load')"><i class="mdi mdi-restore"></i></button>
<button disabled onclick="log.push('disc')"><i class="mdi mdi-disc"></i></button>
<button onclick="log.push('saveExit')"><i class="mdi mdi-content-save-move-outline"></i></button>
<button onclick="log.push('stop')"><i class="mdi mdi-stop"></i></button></div>
<canvas id=c width=320 height=180></canvas><video id=v autoplay muted playsinline width=640 height=360></video>
<script>window.log=[];document.getElementById('sl').addEventListener('keydown',e=>{var s=e.target,v=+s.getAttribute('aria-valuenow');s.setAttribute('aria-valuenow',Math.max(0,Math.min(100,v+(e.key==='ArrowRight'?1:-1))))});
var c=document.getElementById('c'),x=c.getContext('2d'),i=0;setInterval(()=>{x.fillStyle='hsl('+(i++*7)+',80%,50%)';x.fillRect(0,0,320,180)},16);
document.getElementById('v').srcObject=c.captureStream(30);</script>'''
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox","--autoplay-policy=no-user-gesture-required"])
    ctx=await b.new_context(); await ctx.add_init_script(PRE+shim)
    pg=await ctx.new_page(); await pg.set_content(STREAM); await pg.evaluate(tv)
    out={}
    # rumble
    await pg.evaluate("ArcadeTV.onmessage({data:JSON.stringify({pads:[{id:'Pad',b:Array(17).fill(0),a:[0,0,0,0]},null,null,null]})})")
    await pg.evaluate("navigator.getGamepads()[0].vibrationActuator.playEffect('dual-rumble',{duration:150,strongMagnitude:0.8,weakMagnitude:0.3})")
    out['rumble_msg']=[m for m in await pg.evaluate("ArcadeTV.sent") if m.startswith('rumble')]
    # webrtc wrapper sanity
    out['rtc_ok']=await pg.evaluate("(()=>{var pc=new RTCPeerConnection();var ok=pc instanceof RTCPeerConnection && typeof RTCPeerConnection.generateCertificate==='function';pc.close();return ok})()")
    # stats
    await pg.evaluate("ArcadeTV.onmessage({data:JSON.stringify({stats:true})})"); await pg.wait_for_timeout(3300)
    st=[m for m in await pg.evaluate("ArcadeTV.sent") if m.startswith('stats:')]
    out['stats_count']=len(st); out['stats_last']=st[-1] if st else None
    # stream controls
    out['controls']=json.loads(await pg.evaluate("__arcadeStreamControls()"))
    for a in ['save','load','disc','mute','saveExit']: await pg.evaluate(f"__arcadeStreamDo('{a}')")
    out['volUp']=await pg.evaluate("__arcadeStreamDo('volUp')"); out['volDown']=await pg.evaluate("__arcadeStreamDo('volDown')")
    out['clicked']=await pg.evaluate("log")
    print(json.dumps(out,indent=1)); await b.close()
asyncio.run(main())
