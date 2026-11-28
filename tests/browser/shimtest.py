import pathlib
ASSETS = str(pathlib.Path(__file__).resolve().parents[2] / "app" / "assets") + "/"
import asyncio, json
from playwright.async_api import async_playwright
shim=open(ASSETS + 'padshim.js').read()
async def main():
  async with async_playwright() as p:
    b=await p.chromium.launch(channel="chrome",args=["--no-sandbox"])
    pg=await b.new_page()
    await pg.set_content("<html><body></body></html>")
    r=await pg.evaluate("""(shim)=>{
      window.ArcadeTV={sent:[],postMessage(m){this.sent.push(m)}};
      const ev=[]; addEventListener('gamepadconnected',e=>ev.push('conn:'+e.gamepad.index));
      addEventListener('gamepaddisconnected',e=>ev.push('disc:'+e.gamepad.index));
      eval(shim);
      const b=Array(17).fill(0); b[0]=1; b[12]=1;
      ArcadeTV.onmessage({data:JSON.stringify({pads:[{id:'Xbox Wireless',b:b,a:[0.5,-1,0,0]},null,null,null]})});
      const g=navigator.getGamepads()[0];
      const res={hello:ArcadeTV.sent, ev:[...ev], id:g.id, mapping:g.mapping, A:g.buttons[0].pressed, up:g.buttons[12].pressed, B:g.buttons[1].pressed, axes:g.axes, slots:navigator.getGamepads().length};
      ArcadeTV.onmessage({data:JSON.stringify({pads:[null,null,null,null]})});
      res.after=navigator.getGamepads()[0]; res.ev2=ev;
      return res;}""", shim)
    print(json.dumps(r,indent=1)); await b.close()
asyncio.run(main())
