# People: who is signed in, and who hears what

> **At a glance**
>
> - **Your sign-in goes only to your own server:** every signed-in call goes one way, to that server's own
>   addresses.
> - **Changing who's playing always asks first,** and nothing of the last person (inbox, searches, sign-in)
>   carries over.
> - **Private things stay private:** invites, messages and answers go only to the person they are for.
> - **Invites to a server** are RomM's own links: https (http only for a home address), never with a name in them.
> - **On a phone:** the chat keeps each person's history, and notifications always know who they were for.

The detail behind rules 2, 11 and 12 of `docs/architecture.md`, and the contracts of invites, the phone's chat
and notifications. Read it before changing a call to RomM or the sign-in, anything that switches the person or
the server, a cache or a setting, a hangout message kind, a party rule, an invite, the chat or a notification.
How to test with two devices is the `arcade-two-device` skill's. Tests named here are in `tests/unit/`.

## One HTTP client for signed-in calls (rule 2)

**One HTTP client for signed-in calls.** Every RomM call that carries a sign-in goes through `RommApi`;
`Auth.apply` adds the sign-in (cookies, CSRF header, bearer token) and only to that server's own origins: home,
away, and the one `Library` reached after one of them redirected (same host, http -> https), compared in one
spelling (`Romm.origin`, also for "already saved", `Store.byAddress`). An address saved without having answered
as that server (typed, "Save anyway": `Store.Server.unsure`) is not one of them: no token, no web sign-in carried or
shared there, and `Library.choose` uses it only once RomM answers there with the server's own mark, which makes it
one (`Auth.answeredAt`). The few plain calls to RomM outside it
carry no sign-in: the heartbeat probes (`Romm.probe`, `ServerForm`, `StartActivity`'s console count,
`ConnectionTestActivity`'s timing and speed test), the phone page's check (`StreamParty.phonePageAt`), the first run's look at a stream seat's path
(`Library.streamsElsewhere` / `Romm.websiteAt`: RomM's website answering there means the address goes straight to
RomM, not through the proxy in front of the seats),
`CoreCache`'s emulator cores, and `PasswordSignIn`'s login exchange, which is what makes a sign-in.
Every signed-in device holds its own token, the web sign-in's person's (`Auth.ensureToken`). Who is signed in on
the device for a server is one value, `Auth.SignIn`, with one writer, `Auth.replace`; an answer about a sign-in
is filed only while its `Auth.Stamp` still holds, under the one lock `Auth.WHO`. The cookie path mends its own
CSRF pair (`RommApi.keepCsrf` / `freshCsrf`). A refusal is told apart by `RommApi.Reply`: `signedOut()` (401),
`csrf()`, `forbidden()` (any other 403). A list of games goes out without the extras its screen doesn't read
(`RommApi.lean`; a caller that reads providers' raw data says so with `RommApi.withProviders`). Never build any
of this a second time. Checks: `ASignInIsOneServersOwnAndChangesWhole`,
`TheSignInTokenGoesToEveryAddressOfItsServer`, `ARefusalSaysWhyItWasRefused`,
`AGameListAsksOnlyForWhatItsScreenReads`.

## Changing who you are (rule 12)

**Changing who you are asks first, and one place does it.** Profile switch, sign-out, sign-in as someone
else, server switch and reset all go through `Party.askFirst`, because they end or leave a running party.
`Who.server(...)` makes a server the one in use and `Who.person(...)` marks another person (or nobody) on it.
Both forget what the app keeps in memory by game id, person or server (`Who.forgetKept`) and move the hangout;
a server switch also puts the person's own settings back with their profile on the server left
(`Profiles.serverChanged`), and a person change closes RomM's live feed. Nothing else calls `Store.setActive` or
`Hangout.server` / `whoChanged`. A new cache keyed by game id or by person is added to `forgetKept`; one filled
by a request drops an answer that lands after a `forgetKept` (a generation, as `LibraryFeed` does). Only a profile
switch and Reset start a new process (`Profiles.restart`; Reset itself is `Profiles.reset`).
**Where a setting lives is in `Prefs`**: every preferences file (Reset empties each one), a person's own keys
with their type (`Prefs.PERSON`, swapped with the profile), and the keys kept under a server's id (removing the
server takes them). A new file, per-person setting or per-server key is added there. Check:
`EachSettingHasOneOwner`.

## Private things are sent privately (rule 11)

**Private things are sent privately.** Every hangout kind has one row in `Kinds`: whether it may come through
the room, whether it waits for a screen, who may send it, and whether its `host` is its sender. Only a
newcomer's first `here` is broadcast; beacons, `party-open`, `party-closed` and `game-over` go to each
connection privately (`Hangout.sendEach`); messages, invites and party state go to named connections.
Receiving follows the same rule: a kind not in `Kinds` is dropped, a non-room kind that arrives as a broadcast is
dropped, and every message counts under the name RomM lists for its sender's connection, never one written in
it (`Hangout.senderName`; a broadcast from a connection RomM doesn't list is dropped, a `here` waits for the
list). `Party.message` checks each party kind's sender once (`Kinds.partySenderOk`); an invite-only party takes
only people on the host's invited list (`Party.allow`, `mayJoin`) and refuses the rest (`party-refused`).
A person can be on several devices: a party knows its people by connection (`Party.at`, `hostKey`), so what a
device outside the party answers never counts for the one inside, and it trusts one connection per person
once known (another under the same name takes over only when the known one is gone, `Party.takesOver`; real
proof waits on RomM, romm#5850). Checks: `EachMessageKindHasOneRule`, `OnlyHereGoesToEveryone`,
`APartyTrustsOneConnectionPerPerson`.
Every member's word (ready, suggest, phones, chat, invited) counts only from that member's connection
(`Party.speaksFor`); a join without an invite takes the host's connection from the open-parties listing
(`listedHostKey`); a line relayed from the game's room is marked "(in the game)" when its name is a member's.
A party ended while the host was off the hangout is said once they are back (`owesEnd`), and the host's state
carries the last chat lines so a member who was between connections reads them (`missed`).

## An invite to someone's server

- `ServerInvite` (plain Java): an invite to someone's server, RomM's own `https://host/register?token=...` link, found
  in any text (or a server's address on its own, in the invite field). https only (http for a home address), never
  with a user name in it, never a game's invite or a controller code (and those readers never take one). What the
  token says about itself (sender, expiry) is shown as "says", never trusted; it also holds RomM's account rules
  (`accountProblem`) and reads RomM's register answers into words. `InviteActivity`: the one screen for every way in
  (first run's "Got an invite?", Add a server's "Use an invite", Share, Join's Paste): the host shown large, then
  saving as `ServerForm.decide` says (a server saved under that address is used, never renamed; a home-only copy is
  asked about), then the switch (`Who.serverAsked`: never under a game, the party asked first; Back before signing
  in returns to the server in use; signed in there already: Add someone), then the account. A phone: `SignInActivity`
  with `EXTRA_INVITE` opens on "Make your account" (`PasswordSignIn.register`: RomM's register, then the password
  sign-in) while RomM says the invite is good (`PasswordSignIn.inviteState`), else on the sign-in. A TV: a QR to
  `PhoneLogin`'s page, which takes the pasted invite (stage PASTE), waits while the TV shows the host (WAIT), then
  makes the account or signs in (MAKE / SIGNIN): one page, one scan. The app keeps only the address: the token goes
  only to RomM's register, never to the log or the store.

## Friends on other servers

What it is for players and for someone who runs a server, in plain words: `docs/friends.md`.

A friend is not a user: no account on either server, no library. Adding puts each on the other's list, always both
ways. Nothing is added to RomM; RomM does the verifying.

- **Keys.** Each side holds one profile-only key (scope `me.read`) on the other's account, made with RomM's device
  pairing and approved by the account's own app (`Friends.pair`). It reads that account's profile and nothing else.
  A friend's key is a sign-in to someone else's server: it is sent by `RommApi.friend` alone, to that friend's origin
  only, with nothing of `Auth` beside it, forwards never followed (rule 2; `AFriendsKeyGoesOnlyToThatFriendsServer`).
  Keys are kept on the device (`Prefs.FRIENDS`, per server and person: `FriendBook`), never in RomM, so the friends
  list is each device's own.
- **Rooms.** While the app is on, each person's app opens a netplay room of its own (not the hangout, where an
  outside friend would learn everyone's names) and writes `{room, pw, sid}` under `arcade_friends` in its own
  `ui_settings`, which only that account's keys can read; never under "Appear offline". Opening a room needs the
  website sign-in, as the hangout does (`Friends.needsWebSignIn`). A friend reads the entry with their key, joins
  (no sign-in needed) and shows the key privately to the connection named there; the owner asks its own RomM whose
  key it is (`/api/users/me` with it: the account must be its own and `current_device_id` a friend's) once per
  connection. From then on that connection is that friend.
- **Messages.** Private `webrtc-signal` between those two connections only, marked `arcadeFriend: 1`, one table
  (`FriendKinds`): `ask`, `owner`, `add`, `added`, `refused`, `left` (adding); `key`, `nokey` (proving); `hello`, `msg`,
  `got`, `invite`, `removed` (between friends). A message counts under the friend its connection proved to be,
  never a name written in it (rule 11).
- **Adding.** A link (`FriendLinks`) on the maker's own server address:
  `https://host/arcade-tv/friend.html#n=NAME&r=ROOM&p=ROOMPASSWORD&k=SECRET&x=EXPIRES`. It works once and for ten
  minutes (`FriendOffers`). The secret never travels again: both sides prove they hold it with HMAC-SHA256
  signatures, and each hands the other a pairing code (`FriendAdd` is the opener's state machine). Every signature
  names the two connections it passes between, as RomM names them (`owner|nonce|asker|owner`, `add|name|base|code|
  asker|owner`, `added|name|code|asker|owner`), so someone else in the room who hands messages on gains nothing
  (`AnAnswerMeantForOneConnectionIsNoUseToAnother`). The name in a link is only its sender's word: who it is, is
  what their RomM says for the key (`FriendBook.whyNot`: blocked, or on the list already, ends it there), and the
  opener files its new key under a RomM device of its own, never one a friend is known by. A failure on either side
  deletes the key already made, and never a friend's (`FriendBook.spare`). Both sides need the website sign-in
  (the password): RomM refuses a pairing's approval to a sign-in made with a code (403, a device-bound token; measured
  2026-12-26 on a device), so `Friends.accept` says so (`password`) before it asks anything of the other side.
- **Neither side is left with half.** The maker's part is four calls to two servers, so the opener waits for its
  answer for two and a half minutes (`ADD_ANSWER_MS`; at 40 s a slow maker finished after the opener had given up
  and kept a friend who didn't have them, seen 2026-12-26). An opener that stops after its `add` went out (timed
  out, closed, or it can't keep who the maker turned out to be) says `left`, signed with the link's secret from the
  same connection (`left|offer|asker|owner`); the maker takes back the friend that link made, or keeps nothing if
  it was still at work (`FriendOffers.left`, `GivingUpOnAnAddUndoesBothHalves`). Where `left` can't be said (the
  connection is gone), the maker's key is refused and "Their key refused" below ends it.
- **Their key refused.** A friend's server answering 401 or 403 to my key means they removed me, but only when it is
  RomM's own answer, three times over ten minutes or more (`FriendBook.Refusals`): a proxy's bad moment ends nothing.
- **In the rest of the app** an outside friend is a person named `name@host` (`FriendLinks.handle`). Whether a name
  is one is asked of the list (`Friends.is`), never of the name's shape: someone on your own server whose RomM name
  has an `@` is one of your server's people. `Hangout.send`, `online`, `keysOf` and `alive` take a friend's name and
  go to `Friends`; what a friend sends comes in through `Hangout.fromFriend`, and only there: a connection in the
  server's hangout that calls itself by the handle of a friend, a former friend or a blocked person is neither
  listed nor heard (`Friends.claims`; `NobodyOnYourServerCanPoseAsAFriendFromAnother`). So cards, the chat, the
  outbox and the inbox need no second path; they show `Friends.shown(name)` and the mark "Other server". A friend's game invite is the game's invite link
  (hangout kind `friend-invite`) and opens Join with a link.
- **Remove** deletes both keys (mine on their server deletes itself; theirs on mine with my sign-in), tells them when
  reachable, and opens my room again under a new name and password. **Block** also remembers `name@host`.
  Switching person or server closes the rooms (`Friends.forget` from `Who.forgetKept`).

## A phone's chat

- A phone's chat (nothing on a TV): `ChatStore` (history per server and person; `Hangout.deliver` keeps every
  incoming message), `ChatLog` (plain Java, limits and unread), `ChatActivity` (the chat screen; a person's line
  through the hangout or `Outbox`, a party's through `Party.say`). A chat message that goes at once asks for a `got`
  receipt and waits in `Outbox` if none comes (`wid` shown once, `wrote`). A TV keeps the dialogs (`Messages`), and
  `TogetherData`'s inbox stays as it is; it keeps nothing back, but asks for the same receipt where the other app gives
  them and says "Not delivered" without one (`Messages.sendWatched`).
  A receipt means kept or shown: a phone sends it at once (it keeps the history), a TV only when a screen, the
  inbox or a dialog takes the message (`Hangout.receiptWaits`, `taken`); a message a TV drops is never confirmed.
- `Outbox` + `OutboxQueue` (plain Java): on a phone a message to someone who isn't on waits and goes once they say
  "here".

## Profile pictures

A person's picture is the one RomM keeps for their account (`docs/romm-api.md`). Only the id and whether there is one
travel in the app's own messages, never the image: a "here" carries `uid` (the sender's account) and `pic` (0 none,
1 there is one, more: the time a device of theirs saved a new one), taken only where a "here" is taken at its word
(`takesWord`). That is how an ordinary account, which cannot list users, finds the others' pictures, and how a new
one shows within seconds (`Hangout.pictureChanged`). `Faces` then fetches it from RomM through the picture cache.
Faces are drawn by name: someone from another server, or a guest on a phone, with the name of a person here would get
that person's picture.

## Notifications

- `Notify` (a phone's Android notifications; each carries who it was for, `ChatStore.who`, and a profile or server
  switch clears them). A tap goes through `NotifyOpen`, a see-through screen that never stops a running game; a
  Reply goes to `NotifyReceiver`, which sends it itself (`Outbox.sendNow`: at once, or kept until they are on).
  An ask to join that Android can't show (the app's notifications off, `Notify.shows`) is answered at once with
  `later` (the asker's ask stands, `PlayingWatch`) and waits for the game's card when its player is back.
  Nothing on a TV.
