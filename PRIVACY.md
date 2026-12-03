# Yosemite Arcade — Privacy Policy

*Effective 28 November 2026*

Yosemite Arcade is an unofficial television player for RomM, a self-hosted game library that people run
on their own hardware. This policy covers the Yosemite Arcade application itself (`com.yosemite.arcade`).
It does not cover any RomM server you connect it to, which is operated by you or somebody else.

## What we collect

**Nothing.** Yosemite Arcade has no analytics, no telemetry, no crash reporting, no advertising and no
account system of its own. It sends nothing to the developer and contains no service run by the
developer.

## What stays on your device

- **Your servers** (names and addresses) and **settings** (layout, players, sounds...) are stored
  in the app's private storage on the TV. Platform backup is off, so Android doesn't copy them off
  the device. Uninstalling the app deletes them.
- **Your RomM sign-in** is kept the way a browser keeps it: RomM's own session cookie, in the app's
  private web storage. Yosemite Arcade copies it only between the home and away addresses of the same
  server. Sign out at any time in Account › Sign out.
- **Covers and screenshots** from your library are cached on the TV so they appear quickly
  (Display › Picture cache; clearable there).
- **An error and event log** for troubleshooting stays on the TV (Updates & about › Recent errors
  & events). It is never sent anywhere.

## Who the app talks to

- **Your RomM server**, at the addresses you entered: its pages, its pictures, its games and its
  stream player. That traffic carries what any browser visit carries (your IP address, standard
  headers) and goes only to your server.
- **GitHub**, to check this project's releases for a newer version (once a day at most, or when you
  ask) and to download an update you choose to install.
- **Phone sign-in:** if you use it, your phone connects to the TV directly on your home network for
  a few minutes; your password goes from the phone to the TV and on to your RomM server only.

If you add a server by `http://`, that traffic (including a password typed into RomM's sign-in) is
not encrypted in transit. Use `https://` for any address reached across the internet.

## Children

Yosemite Arcade is a general-audience utility. It has no accounts, social features or advertising of its
own and collects no data from anyone, including children.

## Changes

If a future version changes any of the above, this document will be updated and the change noted in
the release notes.

## Contact

Open an issue at <https://github.com/mrain1p/yosemite-arcade/issues>.
