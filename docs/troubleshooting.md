# When something doesn't work

Start with two places in the app:

- **Settings › Updates & about › Recent errors & events**: what the app noticed, newest first.
- **Settings › Updates & about › This TV**: what your device can and can't do.

What each feature needs on the server, the TV and the network is in the
[guide](https://mrain1p.github.io/Yosemite-Arcade/guide/server.html#what-you-need).

## Finding the server and signing in

| What you see | What to try |
|---|---|
| The app doesn't find the server | Type its address, with the port if RomM has one (`http://192.168.x.x:8080`). The TV must be on the same network, or the address must be reachable from outside. |
| "No https address yet" under the server | Not an error. Playing away from home and a few bigger systems in the browser need an https address. At home, games stream on plain http when the home address goes through the reverse proxy in front of the stream seats, not straight to RomM's own port. |
| The phone can't open the sign-in page | The phone must be on the same Wi-Fi as the TV. Guest Wi-Fi networks often keep devices apart. |
| "Approve with a code" fails | It needs RomM 5.4 or newer, and a device that is already signed in to RomM to approve it. |
| Messages and parties say they are unavailable | At least one device on your server must be signed in with a password (the phone sign-in or typing on the TV). Devices signed in only with a code can join in, but can't open the room the others meet in. |

## Games in the browser (they run on the TV)

| What you see | What to try |
|---|---|
| The game opens and jumps straight back | This TV is signed in only with a code. Sign in again with the phone sign-in or by typing. |
| Slow, with stretched sound | The TV box is too slow for that console, or it runs 32-bit apps only. Stream that console from the server if you can. |
| A bigger system won't start, or "out of memory" | A 32-bit TV box can't run the big systems in its browser. Stream them. |
| "Can't play here" on a system RomM's web player covers | A few systems (PSP, DOS and 3DS at the time of writing) need an https address, Android System WebView 156 or newer, and a `Document-Isolation-Policy` header on RomM's player pages. Or stream them. |
| Every start takes a long time to load | On a plain `http://` address the TV can't keep RomM's web player between starts. An https address fixes it. |

## Streamed games (they run on the server)

| What you see | What to try |
|---|---|
| No Play button for a console you expected to stream | RomM doesn't list that console for streaming. That is set in RomM's `config.yml`, per stream seat. |
| "The console is in use" | Every stream seat that has this console is busy. One game runs per seat. Try again, pick another game, or add a seat on the server. |
| Loading never ends | Usually the server could not start the game: the file is missing on disk, or the game stopped at once. The stream seat's log on the server says which. |
| Black picture | The game stopped on the server: something that console needs is missing on the seat, or the seat can't run that file. |
| Picture stalls or breaks up now and then | Wi-Fi. Use 5 GHz or a network cable. Settings › Streaming & picture › Connection test measures your connection, and Stream picture 720p needs about half the data. |
| Sound comes late | Set the TV box's sound to Stereo or PCM instead of surround / Dolby (Fire TV: Settings › Display & Sounds › Audio › Surround Sound › PCM). Switch on the TV's Game mode. |
| Sound has gaps | The same Wi-Fi advice. The app adds a little delay by itself, and only after dropouts. |

## Controllers and phones

| What you see | What to try |
|---|---|
| A controller does nothing | Open **Players & controllers**. A controller takes a seat when you press a button on it. "Test a controller" shows what the TV receives from it. |
| "Pair a controller" opens the TV's settings | Pairing inside the app needs Android 12 or newer. Older TVs and Fire TV pair in their own Bluetooth settings. |
| The phone can't open the code's page | Same Wi-Fi as the TV. The page lives on the TV, so it doesn't work from outside your home. |
| The phone has no microphone or camera button | The page the TV serves can't use them: a browser allows them only on an https address. Serve the phone page from your server's https address (see [The phone page on your server](https://mrain1p.github.io/Yosemite-Arcade/guide/server.html#the-phone-page-on-your-server)), or install Yosemite Arcade on the phone. |

## Playing together

| What you see | What to try |
|---|---|
| A friend can't join your game | They need their own RomM account (an account can't join its own game), the game must be a streamed one, and **Others can join** must be Open. |
| A closed game can't be opened to others | A few consoles have no save states, so a running game there can't be opened afterwards. Start it with **Others can join: Open**. |
| "Voice only" on someone's tile, and no camera | The two devices can't reach each other directly (often a phone on mobile data), so voices go through your RomM server and cameras can't. In a game both travel with the stream. |
| No voice between games | Someone's app may be older than 0.27.93. Since then voices go through your server when the devices can't connect directly. Update it under Settings › Updates & about. |
| "Add friend" asks for a sign-in first | Friends on other servers need one sign-in with your password on that device. A code sign-in can't add them. |
| A friend's link doesn't work | A link works once, for ten minutes, and both apps must be open. Ask for a new one. A friend outside your home needs your server's https address. |
| A friend shows up several seconds late | Their device is signed in only with a code, so it asks the server every few seconds instead of being told at once. |

## Fire TV

- After an update, "Your Apps & Channels" can show an old or empty picture for the app. Restarting the
  Fire TV usually brings it back, and "Recently used apps" on Home always shows the current one. The app
  itself is not affected.

## Still stuck

[Open an issue](https://github.com/mrain1p/Yosemite-Arcade/issues/new/choose) with the app version, the
device, the RomM version and the lines from Recent errors & events around the time it happened. Leave out
passwords and your server's address.
