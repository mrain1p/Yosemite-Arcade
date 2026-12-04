# Google Play (Android TV / Google TV) listing: copy-paste fields

The file to upload is `YosemiteArcade.aab` (`.\build.ps1 -Bundle`): the copy that never updates itself, as
the app bundle Google Play takes. Before uploading, run `tests\device\bundle-check.ps1` on an emulator: it
installs the app Play would make from the bundle and sees that it starts.

Pictures, all without transparency where Play wants that:

| Field in the Play Console | File |
|---|---|
| App icon, 512 x 512 | `store/graphics/play-icon-512.png` |
| Feature graphic, 1024 x 500 | `store/graphics/play-feature-1024x500.png` |
| TV banner, 1280 x 720 | `store/graphics/tv-banner-1280x720.png` |
| TV screenshots, 1920 x 1080 | `store/screenshots/01` to `05` (every game, cover and console name in them is made up) |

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

- **Play App Signing.** Play keeps the key that signs what people download; the key the bundle is signed
  with becomes the upload key. Which key Play should use is the owner's decision, made once, at the first
  upload. An app installed from Play and one installed from GitHub can replace each other only when both
  are signed with the same key.
- **A testing period, on a newer account.** A personal developer account opened after 13 November 2023
  must run a closed test with at least 12 testers for 14 days in a row before the app can go public
  (Play Console help, "App testing requirements for new personal developer accounts"). The Play Console
  shows on its dashboard whether this account has to.
- **Target API.** Checked 2026-12-04: a new TV app must target Android 14 (API 34) or higher, which is
  what the app targets. Look again at upload time: the rule moves up about once a year.
- **A demo server and a sign-in for the reviewer** (the "App access" section above).
- **Declarations in the Play Console:** the foreground service (special use: keeps a party connected while
  the app is in the background), the microphone and camera, and that the app has no ads.
