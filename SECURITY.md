# Is Yosemite Arcade safe to run?

The short answer, then the details. Which data goes where is in [PRIVACY.md](PRIVACY.md).

## The short answer

- **It's open source.** Every line of the app is in this repository, and every release is built from it.
- **It collects nothing.** No analytics, no ads, no crash reports, no account with us. It talks to your RomM server,
  to the people you play with, to the servers of friends you add, and to GitHub for updates. YouTube is used only for
  trailers. That's all ([the full list](PRIVACY.md#who-the-app-talks-to)).
- **It can't read your files, photos, contacts or other apps.** It doesn't ask for those permissions.
- **It downloads no games.** Everything plays from your RomM server. Uninstalling it leaves nothing behind.
- **Updates are checked before they install** (see below), and Android asks you first.
- **Your password is never stored.** The app keeps only the sign-in your server gives it, in its own private storage.

## What the app may use on your device, and when

| Permission | Used for | When |
|---|---|---|
| Internet, network and Wi-Fi state | Reaching your server, the connection test, a steady Wi-Fi while streaming | Always |
| Microphone, camera | Talking to and seeing the people you play with; a phone's camera scans a TV's code | Only when you switch them on. Android asks first |
| Bluetooth | Pairing a controller from inside the app (never used for location) | Only when you press Pair |
| Notifications | A party's messages on a phone | Asked once, in a party |
| Install apps | Handing an update you chose to Android's installer | Only when you press Update |
| Vibrate, keep awake, run in the background | Controller rumble; keeping a party connected while you step out | During a game or a party |

## Checking the app you downloaded

- Each release has a `YosemiteArcade.apk.sha256` file. Compare it with your download
  (`Get-FileHash YosemiteArcade.apk -Algorithm SHA256` on Windows) to make sure it's the published file.
- After that, the app updates itself. It installs an update only if all of these are true:
  - the download is Yosemite Arcade;
  - it's newer than the version you have;
  - it's signed with the same key as your copy;
  - it matches the checksum published with the release.

  A release without a checksum is refused. Android checks the signature again and asks you to confirm.
- A copy from an app store never updates itself. The store does that.

## Your sign-in

- The sign-in is kept in the app's private storage and is never backed up off the device.
- It's sent only to the server it belongs to. Before sending it to a plain `http://` or local address, the app checks
  that the server answering really is your RomM, because on someone else's Wi-Fi the same address could be a
  different machine.
- Signing out (your face at the top right › Your profile) ends this device's sign-in on RomM too. So do removing
  someone from the device (Who's playing) and Reset.
- **Lost a device, or gave one away?** Your profile lists every device where your account is signed in with an app,
  and signs any of them out from here. It shows only your own account's devices. Sign-ins on RomM's own website
  aren't listed there.
- **A PIN per person (optional).** On a TV several people share, each person can set a 4-digit PIN that is asked
  before anyone switches to them. It keeps people out of each other's profiles on that device; it is not encryption.
  The PIN is kept as a slow salted hash, and wrong guesses make the app wait longer each time.
- The error log stays on the device. Passwords, tokens and codes are removed from every line.

## Friends on other servers

- A friend gets no account and no sign-in on your server. Their app holds a small key that can read your RomM profile
  and nothing else: not your library, saves or settings. Remove friend deletes it.
- A friend link works once, for ten minutes, and both of you end up on each other's list or neither does.
- A friend's key is sent only to that friend's server, never together with your own sign-in.
- A friend link carries your server's address. Don't post one in public.

More: [docs/friends.md](docs/friends.md).

## Inside the app

- RomM's pages open in a locked-down browser view: no access to the device's files, links to other sites blocked,
  no microphone or camera. A page with a bad https certificate is refused.
- Only your server's own pages can talk to the app. Any other page can do no more than say hello.
- Other apps can only start Yosemite Arcade or hand it an invite link to check. Test tools are closed to everything
  except a computer connected for USB debugging.

## Phones on your Wi-Fi

- A phone joins through a QR code on the TV. Its address contains a long random code. Without the code, a device on
  your Wi-Fi gets nothing, and nothing outside your home network gets in at all.
- The phone sign-in page closes after 10 minutes or a few wrong passwords.
- The controller code changes when a game ends with no phone connected, and after 30 minutes without a phone.
  **Remove the phone players** (Settings › Players & controllers) drops every phone and makes a new code.

## Good to know

- **`http://` isn't encrypted.** With a plain `http://` server address, your sign-in can be read by anyone on the same
  network or along the way. That's usually fine on your own home Wi-Fi, and the sign-in screen says so. Use an
  `https://` address for anything that crosses the internet.
- **The phone pages on your Wi-Fi are always plain http**, so a password typed there crosses your Wi-Fi
  unencrypted. The page says so. On a network you don't trust, approve the TV from a device that's already
  signed in instead.
- **The QR code on the TV is a key.** Anyone on your Wi-Fi who scans or photographs it can join as a controller,
  chat with the room, and get the game's invite link, until the code changes.
- **Certificates you installed yourself are trusted**, so a home server with a self-made certificate works. If your
  device has certificates from work or school installed, keep that in mind.
- **A party's voice and camera go directly between devices** when the network allows, so those devices see each
  other's IP address.
- **Your server is in charge.** Whoever runs it decides who has an account and can see what goes through it. Only
  add servers from people you trust. The app shows the address large so you can check it.

## Reporting a security problem

Please don't post details in a public issue. Report it privately from this repository's **Security** tab
(**Report a vulnerability**), at <https://github.com/mrain1p/Yosemite-Arcade/security/advisories/new>. Say which app
version (Settings › Updates & about) and device you saw it on.

Fixes go into the newest release. The app updates itself, so that's the version almost everyone runs.
