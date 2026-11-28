import os
import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio, json
from playwright.async_api import async_playwright
js=open(ASSETS + 'tv.js').read()
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    ctx=await b.new_context(viewport={"width":960,"height":540},device_scale_factor=2,is_mobile=True)
    await ctx.add_init_script("window.__arcadeCfg={width:1280,perf:true,sounds:false};\n"+js)
    pg=await ctx.new_page(); await pg.goto(os.environ["ROMM_URL"].rstrip("/") + "/login",wait_until="networkidle"); await pg.wait_for_timeout(1200)
    out={}
    out['button']=await pg.evaluate("(()=>{var a=document.getElementById('arcade-tv-home');if(!a)return null;var r=a.getBoundingClientRect(),cs=getComputedStyle(a);return {href:a.getAttribute('href'),text:a.innerText.replace(/\\n/g,' | '),visible:cs.display!=='none'&&r.width>0,pos:[Math.round(r.right),Math.round(r.bottom)],vw:innerWidth,vh:innerHeight}})()")
    await pg.screenshot(path="pill_login.png")
    # can the keyboard/D-pad reach it? tab through
    reached=False
    for i in range(12):
        await pg.keyboard.press("Tab")
        if await pg.evaluate("document.activeElement && document.activeElement.id==='arcade-tv-home'"): reached=True; break
    out['reachable_by_focus']=reached
    out['escape_with_nothing_open']=await pg.evaluate("__arcadeEscape()")
    await pg.evaluate("history.pushState({},'','/rom/1/stream')")
    out['hidden_on_stream']=await pg.evaluate("getComputedStyle(document.getElementById('arcade-tv-home')).display")
    await pg.evaluate("history.pushState({},'','/')")
    out['shown_again']=await pg.evaluate("getComputedStyle(document.getElementById('arcade-tv-home')).display")
    print(json.dumps(out,indent=1)); await b.close()
asyncio.run(main())
