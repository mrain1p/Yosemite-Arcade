# Google Play (Android TV / Google TV) listing: copy-paste fields

The store copy is built with `.\build.ps1 -Store` (it never updates itself). Google Play takes an app
bundle (`.aab`), not an APK: that build step does not exist here yet (Wave TV's `build-aab.ps1` is the model).
Pictures: `store/screenshots/` (every game, cover and console name in them is made up).

## App name (max 30)

    Yosemite Arcade: RomM client

## Short description (max 80)

    TV client for your own self-hosted RomM server and your personal game library.

## Full description (max 4000)

Use the long description in `store/amazon/listing.md`, with "Fire TV" read as "TV". It names no console
or game maker and makes no claim about included content, which is what Play's review looks for.

## Category and tags

    Category: Tools (the app includes no games)
    Tags: self-hosted, game library, streaming client

## Contact and policy

    Website:         https://github.com/mrain1p/Yosemite-Arcade
    Privacy policy:  https://github.com/mrain1p/Yosemite-Arcade/blob/main/PRIVACY.md

## App access (sign-in needed)

Choose "All or some functionality is restricted" and give the demo server, as in the Amazon file's
"Testing instructions for the reviewer". Fill the address, user and password in the Play Console only.

## Data safety form

- Data collected or shared by the developer: **none**. The app talks only to the server the user adds.
- Data is encrypted in transit when the user's server has an https address. A home address may be plain
  http on the user's own network: say so in the form's free text if asked.
- No account with the developer, so no account deletion to offer.

## Permissions to explain

| Permission | Why, in one line |
|---|---|
| Microphone, camera | Voice and camera in a party with people on the same private server; off until the user switches them on |
| Bluetooth scan / connect | Pairing a game controller inside the app (Android 12+); never used for location |
| Notifications | "Your friend started a game" while a party runs in the background |
| Foreground service (special use) | Keeps a party connected after the TV's Home button, until the party ends |
| Wi-Fi state, network state | The connection test, and telling the user about 2.4 GHz Wi-Fi |

The store copy does not ask for "install unknown apps".

## Content rating questionnaire

No included content; user-to-user messages, voice and camera between people who each have an account on
the owner's own private server. No purchases, no ads, no gambling, no location.

## Before the first upload

- An app bundle build (`.aab`) and the choice about Play App Signing: see `design/backlog.md`,
  "Store build". The signing key is the owner's decision.
- Play's target-API rule for TV apps at the time of upload (the app targets API 34 today).
