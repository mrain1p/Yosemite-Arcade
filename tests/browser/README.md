# Browser tests

Playwright scripts used during development (headless Chrome). They load the app's page layers
(`app/assets/tv.js`, `padshim.js`) into either the live RomM sign-in page or small mock pages, and print
JSON results to compare by eye.

    pip install playwright
    python tvtest.py        # TV layout width, performance mode, card actions (X/Y/long-press)
    python shim2.py         # rumble; in-game controls answer nothing outside an in-browser game
    python pilltest.py      # the ⌂ Yosemite Arcade button (visible, focusable, hidden on stream pages)
    python dbgtest.py       # debug-mode event logging
    python remotetest.py    # first-arrow focus, Back on sign-in, wrong-password sign-in (one failed login on the server)
    python routertest.py    # Quick Menu jumps through RomM's router
    python shimtest.py      # controller shim basics

They use your installed Chrome (`channel="chrome"`). Tests that load a live RomM read its address from the `ROMM_URL` environment variable (for example `$env:ROMM_URL="https://romm.example.com"`).
