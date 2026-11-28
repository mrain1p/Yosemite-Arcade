import os
import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio
from playwright.async_api import async_playwright
js=open(ASSETS + 'tv.js').read()
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    ctx=await b.new_context(); await ctx.add_init_script("window.__arcadeCfg={width:1280,perf:true,sounds:false,debug:true};\n"+js)
    pg=await ctx.new_page(); logs=[]
    pg.on("console", lambda m: logs.append(f"{m.type}: {m.text}") if (m.text.startswith('[arcade]') or m.type=='error') else None)
    await pg.goto(os.environ["ROMM_URL"].rstrip("/") + "/login",wait_until="networkidle"); await pg.wait_for_timeout(800)
    await pg.keyboard.press("ArrowDown"); await pg.keyboard.press("Enter")
    await pg.evaluate("document.querySelector('#arcade-tv-home').focus()"); 
    await pg.evaluate("document.body.insertAdjacentHTML('beforeend','<a class=\"r-gc\" href=\"/rom/42\" aria-label=\"Super Metroid\" id=card>x</a>')")
    await pg.evaluate("document.getElementById('card').addEventListener('click',e=>e.preventDefault());document.getElementById('card').click()")
    await pg.evaluate("window.dispatchEvent(new CustomEvent('gamepad:buttondown',{detail:{name:'a'}}))")
    await pg.evaluate("setTimeout(()=>Promise.reject(new Error('test failure in game page')),0)"); await pg.wait_for_timeout(300)
    print("\n".join(l for l in logs if 'arcade' in l or 'test failure' in l))
    await b.close()
asyncio.run(main())
