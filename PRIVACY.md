# Yosemite Arcade — Privacy Policy

*Effective 2 January 2027*

Yosemite Arcade is an unofficial app for RomM, a self-hosted game library that people run on their own
hardware. It runs on TVs, phones and tablets. This policy covers the Yosemite Arcade application itself
(`com.yosemite.arcade`). It does not cover any RomM server you connect it to, which is operated by you or
somebody else.

## What we collect

**Nothing.** Yosemite Arcade has no analytics, no telemetry, no crash reporting, no advertising and no
account system of its own. It sends nothing to the developer and contains no service run by the
developer.

## What stays on your device

- **Your servers** (names and addresses) and **settings** (layout, players, sounds...) are stored
  in the app's private storage. Platform backup is off, so Android doesn't copy them off the device.
  Uninstalling the app deletes them.
- **Your RomM sign-in**: RomM's own session cookie, in the app's private web storage, and a sign-in token
  RomM gives this device. Both go only to the home and away addresses of that same server. Sign out at
  any time in Settings › Server & sign-in › Sign out.
- **Your friends on other servers**: their names, their servers' addresses, and for each a small key that can read
  that person's RomM profile and nothing else. Kept in the app's private storage on this device only. Remove
  friend deletes it.
- **Covers and screenshots** from your library are cached on the device so they appear quickly
  (Settings › Updates & about › Picture cache; clearable there). So are the emulator programs an
  in-browser game needs. Never a game.
- **On a phone or tablet, your chats** with people on your server are kept on the device for 30 days, and
  a message to someone who is not on waits there until it can go.
- **An error and event log** for troubleshooting stays on the device (Settings › Updates & about ›
  Recent errors & events). It is never sent anywhere. While Debug mode is on, a copy sits in the app's
  own folder and its lines also go to Android's system log, where a computer connected to the device can read
  them. With Debug mode off, neither happens.

## Who the app talks to

- **Your RomM server**, at the addresses you entered: its pages, its pictures, its games and their
  streams. That traffic carries what any browser visit carries (your IP address, standard headers) and
  goes only to your server.
- **Your profile picture, on your server.** A picture you make in the app (Settings › Your profile) is kept by
  your RomM server as your account's picture, where everyone the server lets in can see it, in the app and on
  its website. Nothing is sent until you press Save.
- **Other people on your server, through your server.** Who is playing, invitations, parties and messages
  go through your RomM server to the people it lets in. In a game you play together, voices and cameras
  go through your server's stream service.
- **A friend's RomM server**, only after you add a friend on another server or open their link. The app talks to
  that server to see whether they are online, and to pass messages and game invites, so it sees your IP address.
  Your friend sees your name and whether you are online, and the game you play only if you allow it. They hold the
  same kind of small key for your profile. A friend link carries your own server's address. Joining a friend's game
  streams it from their server, and your controller presses go there. Your sign-in, library and saves never do.
- **Other people's devices, directly, in a party's call.** Voice and camera between games go from device
  to device where the network allows it, so those devices see each other's IP address. To find each
  other they use the connection helpers your server names; when it names none, Google's public STUN
  servers. A helper of that kind sees your IP address and never your voice or picture. Where two
  devices can't reach each other that way, their voices go through your RomM server instead, as in a
  game; it passes them on and keeps nothing.
- **YouTube**, only when you play a game's trailer: the video plays in YouTube's own player
  (`youtube-nocookie.com`), so YouTube sees your IP address and which video you watch.
- **The EmulatorJS project's download server** (`cdn.emulatorjs.org`), when you start an in-browser game:
  RomM's page loads the emulator program from there, as it does in any browser.
- **GitHub**, to check this project's releases for a newer version (every few hours at most, or when you
  ask) and to download an update you choose to install. A copy installed from an app store never does this;
  the store updates it.
- **Your own phone, on your home network:** phone sign-in and a phone used as a controller connect to
  the TV directly on your Wi-Fi. A password typed on the phone goes to the TV and on to your RomM server
  only.

If you add a server by `http://`, that traffic (including a password typed into RomM's sign-in) is
not encrypted in transit. Use `https://` for any address reached across the internet.

## Microphone, camera and Bluetooth

- **Microphone and camera** are used only while you have them switched on in a party or a game, and go
  only to the people in that party or game. Yosemite Arcade never records or stores them. A phone's camera
  is also used to scan a TV's code.
- **Bluetooth** is used only to pair a game controller from inside the app.

## Children

Yosemite Arcade is a general-audience app. It has no accounts or advertising of its own and collects no
data from anyone, including children. Parties, messages, voice and camera reach people who have an account on
the same RomM server (whoever runs that server decides who that is), anyone given an invite link to a game, and
friends on other servers that were added with a link.

## Changes

If a future version changes any of the above, this document will be updated and the change noted in
the release notes.

## Contact

Open an issue at <https://github.com/mrain1p/Yosemite-Arcade/issues>.
