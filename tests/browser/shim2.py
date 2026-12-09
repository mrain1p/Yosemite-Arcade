import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio, json
from playwright.async_api import async_playwright
shim=open(ASSETS + 'padshim.js').read()
tv=open(ASSETS + 'tv.js').read()
PRE="window.ArcadeTV={sent:[],postMessage(m){this.sent.push(m)}};"
# Rumble, and the in-game controls answering nothing outside an in-browser game (streams play in the app's own
# player: the page layer has no stream toolbar any more).
PAGE='<div id=app></div>'
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    ctx=await b.new_context(); await ctx.add_init_script(PRE+shim)
    pg=await ctx.new_page(); await pg.set_content(PAGE); await pg.evaluate(tv)
    out={}
    await pg.evaluate("ArcadeTV.onmessage({data:JSON.stringify({pads:[{id:'Pad',b:Array(17).fill(0),a:[0,0,0,0]},null,null,null]})})")
    await pg.evaluate("navigator.getGamepads()[0].vibrationActuator.playEffect('dual-rumble',{duration:150,strongMagnitude:0.8,weakMagnitude:0.3})")
    out['rumble_msg']=[m for m in await pg.evaluate("ArcadeTV.sent") if m.startswith('rumble')]
    out['controls_outside_a_game']=json.loads(await pg.evaluate("__arcadeStreamControls()"))   # expect {}
    out['do_outside_a_game']=await pg.evaluate("__arcadeStreamDo('save')")                    # expect "none"
    print(json.dumps(out,indent=1)); await b.close()
asyncio.run(main())
