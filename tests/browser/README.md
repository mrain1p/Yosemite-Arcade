# Browser tests

Playwright scripts used during development (headless Chrome). They load the app's page layers
(`app/assets/tv.js`, `padshim.js`) into either the live RomM sign-in page or small mock pages, and print
JSON results to compare by eye.

    pip install playwright
    python tvtest.py        # TV layout width, performance mode, card actions (X/Y/long-press)
    python shim2.py         # rumble; in-game controls answer nothing outside an in-browser game
    python shimtest.py      # controller shim basics

`node tests/browser/pspsaves.mjs` needs no browser: it runs tv.js's rule for which `.zip` save an in-browser game may
start from (a seat's archive never, RomM 5.6's in-browser PSP save yes). Last line: `psp saves: N passed`.

They use your installed Chrome (`channel="chrome"`). tvtest.py loads a live RomM and reads its address from the `ROMM_URL` environment variable (for example `$env:ROMM_URL="https://romm.example.com"`).
