import os
import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio
from playwright.async_api import async_playwright
js=open(ASSETS + 'tv.js').read()
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    ctx=await b.new_context(); await ctx.add_init_script("window.__arcadeCfg={width:1280,perf:true,sounds:false};\n"+js)
    pg=await ctx.new_page(); await pg.goto(os.environ["ROMM_URL"].rstrip("/") + "/login",wait_until="networkidle")
    print("router found:", await pg.evaluate("(()=>{var el=document.querySelector('#app')||document.querySelector('[data-v-app]');return !!(el&&el.__vue_app__&&el.__vue_app__.config.globalProperties.$router)})()"))
    await pg.evaluate("window.__marker=1")
    print("go(search):", await pg.evaluate("__arcadeGo('search')")); await pg.wait_for_timeout(1500)
    print("no reload (marker kept):", await pg.evaluate("window.__marker===1"), " url:", pg.url)
    print("stream controls on non-stream page:", await pg.evaluate("__arcadeStreamControls()"))
    await b.close()
asyncio.run(main())
