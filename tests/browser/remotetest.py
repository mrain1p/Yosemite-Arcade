import os
import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio, json
from playwright.async_api import async_playwright
js=open(ASSETS + 'tv.js').read()
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    pg=await (await b.new_context(viewport={"width":960,"height":540})).new_page()
    await pg.goto(os.environ["ROMM_URL"].rstrip("/") + "/login",wait_until="networkidle"); await pg.wait_for_timeout(1500)
    await pg.evaluate("window.__arcadeCfg={width:0,perf:false,sounds:false};"+js)
    before=await pg.evaluate("document.activeElement.tagName")
    await pg.keyboard.press("ArrowDown")
    after=await pg.evaluate("(()=>{const a=document.activeElement;return a.tagName+' '+(a.getAttribute('type')||'')+' '+(a.getAttribute('autocomplete')||a.name||'')})()")
    stream=await pg.evaluate("__arcadeIsStream()")
    await pg.evaluate("__arcadeLogin('arcade-tv-selftest','definitely-wrong')")
    for _ in range(40):
      r=await pg.evaluate("window.__arcadeLoginResult")
      if r!='pending': break
      await pg.wait_for_timeout(250)
    print("login result:",r, pg.url); await pg.wait_for_timeout(1500); await pg.evaluate("window.__arcadeCfg={width:0,perf:false,sounds:false};"+js); back=await pg.evaluate("__arcadeBack()"); await pg.wait_for_timeout(800)
    print(json.dumps({"focus_before":before,"focus_after_arrow":after,"isStream":stream,"wrong_login":r,"back_on_login":back,"url":pg.url}))
    await b.close()
asyncio.run(main())
