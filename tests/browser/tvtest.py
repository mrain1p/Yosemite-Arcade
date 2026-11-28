import os
import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio, json
from playwright.async_api import async_playwright
js=open(ASSETS + 'tv.js').read()
cfg="window.__arcadeCfg={width:1280,perf:true};\n"
CARD='''<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><main>
<a class="r-gc" href="#/rom/1" id="c1"><div class="r-gc__overlay" style="opacity:0">
<button class="r-v2-game-btn r-v2-game-btn--action-play" onclick="window.log.push('play1');event.preventDefault();event.stopPropagation()">p</button>
<button class="r-v2-game-btn r-v2-game-btn--action-stream" onclick="window.log.push('stream1');event.preventDefault();event.stopPropagation()">s</button>
<button class="r-v2-game-btn r-v2-game-btn--action-favorite" onclick="window.log.push('fav1')">f</button>
<button class="r-v2-game-btn r-v2-game-btn--action-more" onclick="window.log.push('more1')">m</button></div>Game 1</a>
<a class="r-gc" href="#/rom/2" id="c2">Game 2</a></main></body></html>'''
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    out={}
    # 1. real RomM page, TV-sized mobile viewport: does the layout width become 1280?
    ctx=await b.new_context(viewport={"width":960,"height":540},device_scale_factor=2,is_mobile=True,has_touch=False)
    await ctx.add_init_script(cfg+js)
    pg=await ctx.new_page()
    await pg.goto(os.environ["ROMM_URL"].rstrip("/") + "/login",wait_until="networkidle"); await pg.wait_for_timeout(1000)
    out["romm_layout_width"]=await pg.evaluate("innerWidth")
    out["reducedMotion"]=await pg.evaluate("localStorage.getItem('settings.v2.reducedMotion')")
    out["perf_class"]=await pg.evaluate("document.documentElement.className")
    out["style_injected"]=await pg.evaluate("!!document.getElementById('arcade-tv-style')")
    # 2. card actions on a model of RomM's card
    pg2=await (await b.new_context()).new_page()
    await pg2.set_content(CARD); await pg2.evaluate(cfg+js); await pg2.evaluate("window.log=[]")
    await pg2.focus("#c1")
    ev=lambda n: pg2.evaluate("n=>window.dispatchEvent(new CustomEvent('gamepad:buttondown',{detail:{name:n}}))",n)
    await ev('y'); out["Y_quickplay"]=await pg2.evaluate("log.slice()")
    await ev("x"); await pg2.wait_for_timeout(200); out["X_focus"]=await pg2.evaluate("document.activeElement.className")
    out["overlay_visible"]=await pg2.evaluate("getComputedStyle(document.querySelector('.r-gc__overlay')).opacity")
    await pg2.keyboard.press("ArrowRight"); out["right_focus"]=await pg2.evaluate("document.activeElement.className")
    await pg2.keyboard.press("ArrowRight"); await pg2.keyboard.press("ArrowRight")
    out["wrap_focus"]=await pg2.evaluate("document.activeElement.className")
    await pg2.keyboard.press("Escape"); out["after_escape"]=await pg2.evaluate("document.activeElement.id+' open='+document.querySelector('#c1').classList.contains('arcade-open')")
    out["remote_longpress"]=await pg2.evaluate("__arcadeCardActions()")
    await pg2.evaluate("document.querySelector('#c2').focus()"); out["longpress_on_plain_card"]=await pg2.evaluate("__arcadeCardActions()")
    out["url_unchanged"]=pg2.url
    print(json.dumps(out,indent=1)); await b.close()
asyncio.run(main())
