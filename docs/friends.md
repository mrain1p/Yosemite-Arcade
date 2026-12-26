# Friends on other servers

> **At a glance**
>
> - **What it is:** someone who runs their own RomM server can be your friend in Yosemite Arcade. You see when
>   each other is online, message each other, and invite each other into streamed games.
> - **What it is not:** an account. A friend gets no sign-in on your server and can't see or open your library.
> - **What a server needs:** nothing added to RomM. Both of you only need the app. An address that works from
>   outside the home (https) is needed for friends who are not on your network.
> - **What each person needs:** one sign-in with their password on the device they add friends from.

This page is for players and for people who run a server. How it is built is in `docs/people.md`, "Friends on
other servers".

## Adding a friend

1. **Make a link.** Play together › People › Add friend. On a phone, Share link sends a short message with the
   link. On a TV, the screen shows a code to scan with a phone.
2. **Send it** by text, chat or email. The link works once, and for ten minutes; the screen counts down and
   "Send a new link" makes another.
3. **Your friend opens it.**
   - **Phone with the app:** share or paste the message into Yosemite Arcade (Play together › People › Add
     friend › Got a link › Paste), or tap the link and press "Open in Yosemite Arcade" on the page that opens.
   - **TV only:** in the TV app, open Play together › People › Add friend › Got a link. The TV shows a code:
     scan it with a phone on the same Wi-Fi and paste the message on the page that opens.
4. **They press Add friend.** Both lists have the other a moment later. It is always both ways.

Both apps have to be open for the adding to finish. If yours is closed when your friend accepts, theirs says it
is waiting.

## What friends can and can't do

| A friend can | A friend can't |
|---|---|
| See that you are online, and what you play if you allow it | See or open your library, saves or collections |
| Message you while you are both on | Sign in to your server |
| Invite you into their streamed game, and be invited into yours | See who else is on your server or who your other friends are |

A game invite works as an invite link always has: the game runs on the host's server and the guest gets the
picture and a controller seat, nothing else.

## The friends list

Play together › People › Friends lists the people on your own server who are on now, and your friends on other
servers, marked **Other server**, online or not. Choosing a friend offers Message, Remove friend and Block.

- **What friends see** (on the same list): "Online and what I'm playing", "Online only" (the default) or "Appear
  offline". It covers friends on other servers only; people on your own server see you as before.
- **Remove friend** takes you off each other's lists at once. To be friends again, one of you sends a new link.
- **Block** removes them and makes their links do nothing on your device from then on. They aren't told. A
  blocked person is listed under Blocked on the same screen, where they can be unblocked.

## Limits of this first version

- **Adding needs a password sign-in.** RomM lets only a sign-in made with the password make the small key a
  friend holds. A device signed in with a code says so and offers the sign-in ("Turn on messages and parties" on
  Play together). After that one sign-in the device can add friends and be found by them.
- **Messages are live.** A message reaches a friend's TV only while both apps are open. A phone keeps a message
  for a friend who is away and sends it when they are next on.
- **The list lives on the device.** A friend added on your phone is not on your TV. Keep friends on one device
  per person.
- **Not yet:** parties and voice or video with friends on other servers, a friend request that waits for someone
  who is away, in-browser games across servers, and a switch for a server's owner to turn friends off.

## For someone who runs a server

- **Nothing is installed on RomM.** The app uses what RomM has: its sign-in with a code, its user profile and
  its netplay rooms. Tested on RomM 5.5.2.
- **Your address is shared with friends.** A friend's app has to reach your server, so a friend link carries
  its address. Give links to people you know.
- **An https address** is needed for friends outside your network. A plain http address works only for a friend
  on the same network, and the app says so when a link can't be made.
- **Ordinary accounts can use it.** It relies on the "play in the browser" permission RomM gives users by
  default. An account without it cannot open the room where friends meet.
- **What you will see in RomM:** each friend adds one row to that person's device list, named "Yosemite Arcade
  friend: name@server", with a key that can read that person's profile and nothing else. Remove friend deletes
  the key; a row without a key can be deleted on RomM's website.
- **The link's page (optional).** `friend.html` from the app's `app/assets` folder, put beside `phone.html` on
  the server, is what a tapped link shows in a browser: the steps above and an "Open in Yosemite Arcade" button.
  Without it a tapped link shows RomM's website; sharing or pasting the message into the app still works.
