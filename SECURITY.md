# Security

Yosemite Arcade is an app for a RomM server that you or a friend run at home. This page says what the app
protects, how, and what it leaves to you. What data goes where is in [PRIVACY.md](PRIVACY.md).

## Reporting a problem

Please don't post the details of a security problem in a public issue. Open an issue that only says you have
one to report and how to reach you, and we'll take it from there privately. Say which app version
(Settings › Updates & about) and device you saw it on.

Only the newest release gets fixes. The app updates itself, so that is the version almost everyone runs.

## What is protected, and how

**Your sign-in**
- RomM's session cookie and the device's sign-in token are kept in the app's private storage, which other
  apps can't read. Platform backup is off, so they are never copied off the device.
- Both are sent only to the addresses of the server they belong to (its home and away addresses). Another
  server, a link out of RomM, or a single sign-on page never receives them.
- Before the sign-in goes to a plain `http://` address or an address on a local network, the app checks that
  the server answering is the same RomM it saved (by its consoles). On someone else's Wi-Fi, the same private
  address could be a different machine.
- Signing out ends this device's sign-ins on RomM and removes them from the device.
- The app never stores your RomM password. A password typed on the phone sign-in page goes to the TV and on to
  your server only.

**The web views**
- RomM's pages run in a web view that can't open the device's files or other apps' data.
- It only opens your server's own pages (and a sign-on provider while signing in). Links that go elsewhere are
  blocked.
- The bridge between web pages and the app takes only a short list of messages (controllers, rumble, sounds),
  and only from your server's own pages. Any other page can do no more than say hello.
- RomM's pages can't use the microphone or camera. The party call page can, only when you have switched them on
  and Android has allowed the app.
- An https page with a bad certificate is refused.

**Phones on your Wi-Fi**
- The TV serves small pages to phones on the home network: the controller page, phone sign-in and pasting an
  invite. Each sits behind a long random code in its address (the QR code on the TV). Without that code a
  device gets nothing.
- These pages answer only connections that arrive on the home network, never on mobile data or a VPN.
- Each device gets only a few connections at a time, so one phone can't take the page from the others.
- Phone sign-in ends after 10 minutes or a handful of wrong passwords. The controller code changes after
  30 minutes with no phone, and **Remove the phone players** (Settings › Players & controllers) drops every
  phone and makes a new code.

**Updates**
- The app installs an update only if the download is Yosemite Arcade, is newer than what is installed, is
  signed with the same key as the installed app, and matches the SHA-256 checksum published with the release.
  Android's installer then checks the signature again and asks you to confirm.
- Updates come only from this project's GitHub releases, over https. A copy from an app store never updates
  itself.

**Logs**
- The error and event log stays on the device. Tokens, passwords and codes are removed from every line before
  it is written.
- Only while Debug mode is on does a copy go to the app's own folder and to Android's system log, and debug tools
  work at all. Switching Debug mode off deletes that copy.

**Other apps**
- Only the parts other apps need are open to them: the launcher entries, `yosemitearcade://open` (starts the app,
  reads nothing from the link), and on phones, a shared or tapped invite link (it opens a screen where you check
  the server and decide). Test hooks are closed to everything but a computer connected by USB debugging.

**Who sees what in Play together**
- Invites, messages and party details go only to the people they are for, through your server. Only people with
  an account on that server can reach you, plus anyone you give a game's invite link to.

## What is not protected

These are known and accepted. Know them before you set things up.

- **Plain `http://` is not encrypted.** A RomM address added as `http://` sends everything, including your
  sign-in, readable to anyone on the same network or along the way. That is usually fine on your own home Wi-Fi.
  Use an `https://` address for anything reached over the internet.
- **The phone pages on your Wi-Fi are plain http.** A password typed on the phone sign-in page crosses your
  Wi-Fi unencrypted. Use it on a network you trust, or approve the TV from a device that is already signed in
  instead.
- **The code on the TV is the key.** Anyone on your Wi-Fi who sees or photographs the TV's QR code can join as a
  controller, chat with the room, and get the game's invite link, until the code changes.
- **Certificates you installed yourself are trusted.** So that a home server with a self-made certificate works,
  the app trusts certificates the device's owner added in Android's settings, as well as the usual ones.
- **A party's voice and camera go directly between devices** where the network allows, so those devices see each
  other's IP address.
- **Your server is in charge.** Whoever runs the RomM server decides who has an account, and can see what goes
  through it. Only add servers from people you trust; the app shows the address large for that reason.
- **The phone page on your server** (`/arcade-tv/`, optional) is a copy you serve yourself. Keep it the same
  version as the app.

## For whoever runs the server

- Give RomM an `https://` address before you open it to the internet, and keep RomM up to date.
- Accounts on your server are the people who can message, invite and join your games. Make only the ones you
  mean to.
