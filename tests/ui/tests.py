"""The UI tests: the app on an emulator, against the pretend RomM. Each one is named for what a player gets.

They run in this order on one device. The first signs in from a fresh install; the others start from the library
that left (and sign in again themselves if a test before them failed half way).
"""
import time

from harness import test, Failed
import mockromm
import mockroom

ADDRESS_HINT = "192.168.1.20:8080"


def expect(cond, what):
    if not cond:
        raise Failed(what)


# ---- getting to the library ------------------------------------------------------------------------------------

def pick_server(d, mock):
    """From a fresh install to the sign-in step."""
    d.fresh()
    mock.reset()
    d.start()
    d.wait("Type an address", 60)
    d.choose("Type an address")
    d.wait("Home-network address")
    if d.kind == "tv":
        d.focus(ADDRESS_HINT)
        d.key("DPAD_CENTER")
    else:
        d.choose(ADDRESS_HINT)
    d.type(mock.address)
    d.wait(mock.address)
    d.back()                                   # the keyboard down
    d.choose("Check", exact=True)
    d.wait("4 consoles", 40)                   # the pretend server's card: it answered, with its four consoles


def type_sign_in(d, name, password):
    """Fills the sign-in form and sends it. A TV opens the form from its QR step; a phone shows it at once."""
    if d.kind == "tv":
        d.choose("Type on this")
        d.wait("Sign in to RomM")
        d.choose("Username")                   # OK on a field brings the keyboard up
        d.type(name)
        d.wait(name)
        d.back()
        d.choose("Password")
        d.type(password)
        d.back()
    else:
        d.wait("Your name")
        for i, words in enumerate((name, password)):
            d.tap(d.fields()[i])
            d.clear_field()
            d.type(words)
            d.back()                           # the keyboard down
    d.choose("Sign in", exact=True)


def to_sign_in(d, mock):
    pick_server(d, mock)
    if d.kind == "tv":
        d.choose("4 consoles")                 # OK on the server's card goes on
    else:
        d.choose("Next", exact=True)
    d.wait_front("SignInActivity")


def first_run(d, mock, name="sam"):
    to_sign_in(d, mock)
    type_sign_in(d, name, "arcade")
    d.wait("Continue", 60)                     # the Check step
    d.choose("Continue", exact=True)
    d.wait("MAKE IT YOURS")
    d.choose("Continue", exact=True)
    d.wait("Skip", 30)                         # the short tour
    d.choose("Skip", exact=True)
    d.wait_front("LibraryActivity", 40)
    d.wait("Your consoles", 60)


def library(d, mock):
    """The library's Home, signed in as sam, whatever the test before left."""
    d.stop()
    mock.set(down=False, expired=False, slow_ms=0)
    d.start()
    try:
        d.wait_front("LibraryActivity", 25)
        d.wait("Your consoles", 40)
    except Failed:
        first_run(d, mock)
    mock.clear()


def tab(d, name, shows, secs=30):
    if d.kind == "tv":
        for _ in range(5):                     # RB steps through the tabs
            if d.screen().has(shows):
                break
            d.key("BUTTON_R1")
            try:
                return d.wait(shows, 6)
            except Failed:
                pass
    else:
        d.choose(name, exact=True)
    return d.wait(shows, secs)


def search(d, words):
    """On the Search tab: the words typed, by the on-screen letters with a remote and the keyboard by finger."""
    if d.kind == "tv":
        d.choose("Clear", exact=True)
        for letter in words.upper():
            d.choose(letter, exact=True)
    else:
        d.tap(d.fields()[0])
        d.clear_field()
        d.type(words)
        d.back()


# ---- first run and signing in -----------------------------------------------------------------------------------

@test()
def a_wrong_password_is_refused_and_can_be_typed_again(d, mock):
    to_sign_in(d, mock)
    type_sign_in(d, "sam", "wrong")
    d.until("RomM refused the wrong password", lambda: mock.seen("/api/login", "POST"), 20)
    s = d.wait("Wrong username or password", 20)
    expect("SignInActivity" in d.front(), "a wrong password left the sign-in screen (%s)" % d.front())
    expect(s.has("Type on this TV instead") if d.kind == "tv" else len(d.fields()) == 2, "after a refused password there is no way offered to type again")
    expect(not mock.seen("/api/auth/device/token"), "a device token was asked for after a refused password")
    # and typed right the second time, it signs in
    type_sign_in(d, "sam", "arcade")
    d.wait("HI, SAM", 60)
    d.stop()


@test()
def a_fresh_install_signs_in_and_lands_in_the_library(d, mock):
    first_run(d, mock)
    expect(mock.seen("/api/login", "POST"), "the password never went to RomM's sign-in")
    expect(mock.seen("/api/auth/device/token", "POST"), "the device was never signed in for itself (no token asked)")
    s = d.screen()
    expect(s.has("sam"), "the library doesn't show who is signed in")
    expect(s.has("CONTINUE PLAYING"), "Home has no Continue playing, though sam has played two games")
    for console in ("SNES", "NES") + (("GBA", "PlayStation") if d.kind == "tv" else ()):   # (a phone's row shows two at a time)
        expect(s.has(console), "Home's consoles row is missing " + console)


@test()
def the_check_says_when_games_would_not_stream_at_this_address(d, mock):
    """Found before the beta (2026-12-23): a server added by RomM's own port lists its streamed consoles, and the
    first run's Check called that good, though no game can stream there (the seats sit behind the server's proxy).
    The Check now asks a seat's path: RomM's website answering there is said, a proxy answering is good."""
    try:
        to_sign_in(d, mock)
        mock.set(stream="starting")            # the server streams the PlayStation; its address is RomM's own port
        type_sign_in(d, "sam", "arcade")
        d.wait("Continue", 60)                 # the Check step
        d.wait("ot at this address", 40)
        expect(d.screen().has("goes straight to RomM"), "the Check doesn't say why games won't stream at this address")
        expect(d.screen().has("almost ready"), "the Check's heading doesn't say the device is only almost ready")
        expect(not d.screen().has("eady to play"), "the Check says ready to play though games can't stream at this address")
        mock.set(proxy=True)                   # the same address, now through a proxy in front of the seats
        d.choose("Check again")
        d.wait("1 console", 40)
        expect(not d.screen().has("ot at this address"), "a proxy answers the seat's path, and the Check still warns")
        expect(d.screen().has("is ready to play"), "games stream at this address, and the Check doesn't say ready to play")
    finally:
        mock.set(stream="", proxy=False)
        d.stop()


# ---- the library ----------------------------------------------------------------------------------------------

@test()
def every_tab_shows_its_part_of_the_library(d, mock):
    library(d, mock)
    s = tab(d, "Consoles", "4 consoles · 42 games")
    for name, n in (("Super Nintendo Entertainment System", 12), ("Nintendo Entertainment System", 14), ("Game Boy Advance", 9), ("PlayStation", 7)):
        expect(s.has(name) and s.has("%d games" % n), "Consoles doesn't show %s with its %d games" % (name, n))
    s = tab(d, "Collections", "Your collections")
    expect(s.has("Favorites") and s.has("1 game"), "Collections doesn't show Favorites with its one game")
    tab(d, "Search", "Type to search")
    d.wait_front("SearchActivity")
    d.back()
    d.wait_front("LibraryActivity")


@test("tv")
def a_console_opens_its_games(d, mock):
    library(d, mock)
    tab(d, "Consoles", "4 consoles · 42 games")
    d.choose("Game Boy Advance")
    d.wait_front("GamesActivity")
    d.until("the console's games were asked for", lambda: [r for r in mock.seen("/api/roms?") if "platform_ids=12" in r["path"]], 20)
    s = d.wait("All games  · 9", 30)
    expect(s.has("Browse by genre"), "the console's page has no genres to browse")
    played = d.until("the console's played games were asked for", lambda: [r for r in mock.seen("/api/roms?") if "platform_ids=12" in r["path"] and "last_played" in r["path"]], 20)
    expect(not s.has("9 | played"), "the console says all its games were played; sam played none of them")


@test()
def typing_a_search_finds_games_as_you_type(d, mock):
    library(d, mock)
    tab(d, "Search", "Type to search")
    search(d, "que")
    s = d.wait("Games matching", 30)
    for game in ("Amber Quest", "Nimbus Quest", "Umber Quest"):
        expect(s.has(game), "searching “que” didn't find " + game)
    expect(not s.has("Hollow Tactics"), "searching “que” shows a game that doesn't match")
    expect([r for r in mock.seen("/api/roms?") if "search_term=que" in r["path"]], "RomM was never asked for “que”")
    # a search that matches nothing says so, and says nothing else
    if d.kind == "tv":
        d.choose("Clear", exact=True)
        d.wait("Type to search", 15)
        d.type("zzz")                          # a real keyboard types straight in
    else:
        search(d, "zzz")
    d.until("RomM was asked for “zzz”", lambda: [r for r in mock.seen("/api/roms?") if "search_term=zzz" in r["path"]], 20)
    s = d.wait("zzz", 20)
    expect(not s.has("Quest"), "the last search's games are still shown for a search that matches nothing")


@test()
def a_game_page_shows_the_game_and_a_heart_saves(d, mock):
    library(d, mock)
    tab(d, "Search", "Type to search")
    search(d, "que")
    d.wait("Amber Quest", 30)
    d.choose("Amber Quest")
    d.wait_front("GameActivity")
    s = d.wait("A made-up game for the tests: Amber Quest", 30)
    expect(s.has("NINTENDO ENTERTAINMENT SYSTEM"), "the game's page doesn't name its console")
    expect(s.has("1-2 players"), "the game's page doesn't show how many can play")
    rom = mock.seen("/api/roms/107")
    expect(rom, "the game's page never asked RomM for the game")
    d.choose("Add to favorites")
    d.until("the heart reached RomM", lambda: mock.seen("/collections/1/roms", "POST"), 20)
    d.wait("Add to favorites", 20, gone=True)
    d.choose("favorite")                       # and off again, so the next run starts the same
    d.until("taking the heart off reached RomM", lambda: mock.seen("/collections/1/roms", "DELETE"), 20)
    d.back()
    d.wait_front("SearchActivity")


# ---- starting a streamed game (the pretend RomM has a seat; no pictures ever come) -------------------------------

def streamed_game():
    """A PlayStation game whose name no other game has (the pretend seat streams the PlayStation)."""
    names = [g["name"] for g in mockromm.GAMES]
    return next(g["name"] for g in mockromm.GAMES if g["platform_slug"] == "psx" and names.count(g["name"]) == 1)


def open_streamed_game(d, mock, answer):
    library(d, mock)
    mock.set(stream=answer)
    d.stop()                                   # (the app reads which consoles stream when it starts)
    d.start()
    d.wait_front("LibraryActivity", 30)
    d.wait("Your consoles", 40)
    name = streamed_game()
    tab(d, "Search", "Type to search")
    search(d, name.split()[0][:4].lower())
    d.wait(name, 30)
    d.choose(name)
    d.wait_front("GameActivity")
    d.wait("A made-up game for the tests: " + name, 30)
    d.choose("streams from")                   # (a TV: "streams from your server"; a phone names the server)
    d.until("the game was claimed on RomM", lambda: mock.seen("/api/streaming/sessions", "POST"), 40)
    return name


@test()
def a_game_that_is_starting_gives_its_console_back_on_back(d, mock):
    """A streamed game starts (claim, then RomM's status says it is starting). Back while it starts ends it and gives
    the console back to RomM, unsaved, and returns to the game's page."""
    try:
        open_streamed_game(d, mock, "starting")
        d.until("the app asked how the start is going", lambda: mock.seen("/status", "GET"), 30)
        d.wait_front("StreamActivity", 20)
        d.back()
        d.until("the console was given back to RomM", lambda: mock.seen("/api/streaming/sessions", "DELETE"), 30)
        d.wait_front("GameActivity", 30)
    finally:
        mock.set(stream="")


@test()
def a_start_romm_refuses_ends_at_once_and_says_why(d, mock):
    """Review L2: after the claim, a status RomM refuses (the sign-in no longer accepted) waited the full 2 minutes,
    then said only "didn't start in time". Now it ends within seconds, says why, and gives the console back."""
    try:
        open_streamed_game(d, mock, "refused")
        d.wait("no longer accepts", 30)
        expect(mock.seen("/api/streaming/sessions", "DELETE"), "the console wasn't given back")
    finally:
        mock.set(stream="")


# ---- parties: the hangout room, with one other person (mockroom.py) ---------------------------------------------

def with_alex(d, mock):
    """The library, with RomM's hangout room on and Alex (another person on the server, on his own device) in it."""
    mock.set(room=True)
    library(d, mock)
    if not mockromm.STATE["room"]:          # (this start was a first run, which resets the pretend RomM, the room too)
        mock.set(room=True)
        library(d, mock)
    d.until("the app joined the hangout", lambda: mockroom.CONNS and any(c.key for c in mockroom.CONNS), 40)


@test("tv")
def a_party_alex_is_invited_to_he_joins_and_leaves(d, mock):
    """Play together lists Alex as on now; "Start a party with Alex" sends him the invite, privately; he joins and the
    party says so; he leaves and it says that too. RomM's room and Alex are pretend (mockroom.py)."""
    try:
        with_alex(d, mock)
        d.choose("Play together", exact=True)
        d.wait("Alex is on Yosemite Arcade now", 40)
        for _ in range(8):                      # his card is under "On Yosemite Arcade now", further down
            if d.screen().find("Alex", exact=True):
                break
            d.key("DPAD_DOWN")
            time.sleep(0.6)
        d.choose("Alex", exact=True)
        d.choose("Start a party with Alex")
        d.until("the invite went to Alex alone", lambda: mockroom.heard("party-invite", to_alex=True), 20)
        expect(not mockroom.heard("party-invite", to_alex=False), "the invite went to the whole room")
        d.wait_front("PartyActivity", 20)
        d.wait("Alex joined the party", 20)
        pid = mockroom.heard("party-invite", to_alex=True)[0]["body"].get("pid", "")
        expect(pid, "the invite named no party")
        d.until("the party's state went to Alex", lambda: mockroom.heard("party-state", to_alex=True), 20)
        mockroom.say("party-leave", {"pid": pid})
        d.wait("Alex left the party", 20)
    finally:
        mock.set(room=False)
        d.stop()


@test()
def a_full_hangout_is_said_and_waited_for(d, mock):
    """RomM 5.6 lets 16 devices into the hangout and leaves a full room out of its list (seen on 5.6.0-alpha.1). A
    device that was in it and comes back asks for that room, is told "Room is full", says so on Play together, opens
    no second room, and gets in by itself once there is a place."""
    try:
        with_alex(d, mock)                      # in the hangout: the app keeps that room for next time
        d.stop()
        d.until("the app's connection closed", lambda: not mockroom.CONNS, 30)
        del mockroom.JOINED[:]
        mock.set(room="full")
        library(d, mock)
        d.until("the app asked for the room it was in last", lambda: mockroom.ROOM in mockroom.JOINED, 60)
        d.choose("Play together", exact=True)
        d.wait("Messages and parties are full right now", 40)
        expect(not mockroom.OPENED, "it opened a second room")
        expect(not d.screen().has("Turn on messages and parties"), "it asked for a sign-in that would not help")
        mock.set(room=True)                     # someone closed the app: there is a place
        d.until("the app got in by itself", lambda: any(c.key for c in mockroom.CONNS), 110)
        d.wait("Messages and parties are full right now", 20, gone=True)
        expect(not mockroom.OPENED, "it opened a second room")
    finally:
        mock.set(room=False)
        d.stop()


@test("tv")
def a_device_in_the_hangout_stays_when_only_a_younger_room_is_listed(d, mock):
    """The other half: its own room is full and so not listed, and the only one RomM lists is the overflow that a
    17th device opened. It must stay where it is (moving made the two rooms swap members for ever)."""
    try:
        with_alex(d, mock)
        del mockroom.JOINED[:]
        mock.set(room="younger")
        mock.clear()
        d.until("the app looked at RomM's list again", lambda: mock.seen("/api/netplay/list"), 100)
        time.sleep(4)                           # (a join would follow the list within a second)
        expect(not mockroom.JOINED, "it left its room for the younger one (%s)" % mockroom.JOINED)
        expect(any(c.key for c in mockroom.CONNS), "it is no longer in the hangout")
    finally:
        mock.set(room=False)
        d.stop()


@test("tv")
def a_servers_sign_in_mark_stays_with_that_server(d, mock):
    """0.27.79 (regression): RomM refuses to open a room for a code sign-in, and Play together then asks for a password
    sign-in ("Turn on messages and parties"). That mark is the server's: after a switch to another server, whose
    hangout isn't reachable, it must not show (it did: the last server's mark came along)."""
    import harness
    if not TWIN:
        TWIN.append(harness.Mock(mock.port + 1))
    try:
        library(d, mock)                        # (a first run resets the pretend RomM: the room is set after it)
        mock.set(room=True)
        mockromm.STATE["room_at"] = {mock.port: "refuse", TWIN[0].port: False}
        library(d, mock)                        # (started again: the hangout asks this server's room from the start)
        d.choose("Play together", exact=True)
        d.wait("Turn on messages and parties", 60)
        d.back()
        settings(d, "Server & sign-in", "Add a server")
        d.choose("Add a server")
        d.wait("Home address", 20)
        d.focus("192.168.1.20:8080")
        d.key("DPAD_CENTER")
        d.type("10.0.2.2:%d" % TWIN[0].port)
        d.wait("10.0.2.2:%d" % TWIN[0].port)
        d.back()
        d.choose("Save", exact=True)
        d.wait("Is this your server?", 40)
        d.key("DPAD_CENTER")                   # Save as another server: the TV moves to it
        d.wait("http://10.0.2.2:%d" % TWIN[0].port, 30)
        leave_settings(d)
        d.choose("Play together", exact=True)
        d.wait("People somewhere else", 30)
        time.sleep(8)                           # (the hangout's try on this server, which can't reach a room)
        expect(not d.screen().has("Turn on messages and parties"), "the last server's sign-in mark came along")
    finally:
        mockromm.STATE.pop("room_at", None)
        mock.set(room=False)
        d.fresh()                               # (two servers saved: the next test starts from none)


# ---- settings that change what the app does -------------------------------------------------------------------

def settings(d, section, shows):
    if "SettingsActivity" not in d.front():
        d.choose("Settings", exact=True)
        d.wait_front("SettingsActivity")
    if d.kind != "tv":                         # a phone: the sections are a list, each its own page
        if not d.screen().has(shows):
            d.choose(section, exact=True)
        for _ in range(6):                     # (and the item may be further down the page)
            if d.screen().find(shows, exact=True) or d.screen().has(shows):
                return
            d.sh("input swipe 540 1700 540 700 300")
            time.sleep(0.6)
        d.wait(shows, 10)
        return
    for _ in range(7):
        if d.screen().has(shows):
            return
        d.key("BUTTON_R1")
    d.wait(shows, 10)


def leave_settings(d):
    """Back to the library: from a row deep in a section, Back first steps out to the sections."""
    for _ in range(4):
        if "LibraryActivity" in d.front():
            return
        d.back()
        time.sleep(0.6)
    d.wait_front("LibraryActivity")


@test("tv")
def hiding_a_home_row_takes_it_off_home(d, mock):
    library(d, mock)
    settings(d, "Home & library", "Rows on Home")
    d.choose("Your consoles")
    s = d.screen()
    hide = s.find("Hide") or s.find("Off")
    expect(hide is not None, "OK on a Home row offers no way to hide it: " + " | ".join(s.texts)[:400])
    d.choose(hide.text)
    d.back()
    d.wait_front("LibraryActivity")
    try:
        d.wait("Jump back in", 30)
        d.wait("Your consoles", 15, gone=True)
    finally:                                   # back on, whatever happened
        settings(d, "Home & library", "Rows on Home")
        d.choose("Your consoles")
        s = d.screen()
        show = s.find("Show") or s.find("On", exact=True)
        if show is not None:
            d.choose(show.text, exact=True)
        d.back()
    d.wait("Your consoles", 40)


def beside(words, anchor):
    """Picks the item that says words on the same line as the one that says anchor (an "Off" has many namesakes)."""
    def pick(s):
        a = s.find(anchor)
        same = [n for n in s.nodes if n.text == words and a is not None and abs(n.mid[1] - a.mid[1]) < 40]
        return same[0] if same else None
    return pick


def region_line(d, shown):
    """Searches “que” and says whether the covers' region and language line is as wanted."""
    tab(d, "Search", "Type to search")
    search(d, "que")
    s = d.wait("Amber Quest", 30)
    expect(any("EN ·" in t for t in s.texts) == shown, "covers %s the region and language line" % ("don't show" if shown else "still show"))
    d.back()
    d.wait_front("LibraryActivity")


@test("tv")
def region_marks_on_covers_follow_their_setting(d, mock):
    library(d, mock)
    try:
        settings(d, "Home & library", "Region and language on covers")
        d.choose("Off", pick=beside("Off", "Flag + language"))
        leave_settings(d)
        region_line(d, False)
    finally:                                   # back to how a fresh install has it
        settings(d, "Home & library", "Region and language on covers")
        d.choose("Flag + language")
        leave_settings(d)
    region_line(d, True)


@test("tv")
def the_app_opens_where_its_setting_says(d, mock):
    library(d, mock)
    settings(d, "Server & sign-in", "When Yosemite Arcade starts")
    d.focus("Your library", exact=True)
    d.key("DPAD_RIGHT", "DPAD_RIGHT", "DPAD_CENTER")       # Your library · The RomM website · Settings
    d.stop()
    d.start()
    try:
        d.wait_front("SettingsActivity", 30)
    finally:                                   # back to the library, wherever it opened
        if "SettingsActivity" not in d.front():
            settings(d, "Server & sign-in", "When Yosemite Arcade starts")
        d.wait("When Yosemite Arcade starts", 30)
        d.focus("Your library", exact=True)
        d.key("DPAD_CENTER")
    d.stop()
    d.start()
    d.wait_front("LibraryActivity", 30)


# ---- Reset ------------------------------------------------------------------------------------------------------

@test("tv")
def reset_forgets_everything_and_starts_as_if_just_installed(d, mock):
    library(d, mock)
    settings(d, "Server & sign-in", "Reset Yosemite Arcade")
    d.choose("Reset…", exact=True)
    d.wait("Reset Yosemite Arcade?")                     # it opens on Cancel: a stray OK must not wipe the TV
    d.choose("Reset", exact=True)
    d.wait("Type an address", 60)                        # the first screen of a new install, by itself
    real = [l for l in d.crashes() if "has died" not in l]
    if real:
        raise Failed("the app crashed during the Reset: " + real[0][:300])
    d.clear_log()                                        # (a Reset ends the app's processes on purpose: not a crash)
    d.stop()
    d.start()
    d.wait("Type an address", 60)                        # and it stays forgotten
    if d.screen().has(mock.address):
        raise Failed("the server's address is still offered after a Reset")


# ---- when the server isn't there ---------------------------------------------------------------------------------

TWIN = []


@test("tv")
def a_lookalike_address_is_asked_about_and_kept_apart(d, mock):
    """Phase 5 X6: an address that answers like a server already here (same version and consoles) can't be proved to
    be it. The question says so, and the safe choice, Save as another server, is the one focused."""
    import harness
    if not TWIN:
        TWIN.append(harness.Mock(mock.port + 1))   # the same pretend RomM at another address
    library(d, mock)
    settings(d, "Server & sign-in", "Add a server")
    d.choose("Add a server")
    d.wait("Home address", 20)
    d.focus("192.168.1.20:8080")
    d.key("DPAD_CENTER")
    d.type("10.0.2.2:%d" % TWIN[0].port)
    d.wait("10.0.2.2:%d" % TWIN[0].port)
    d.back()
    d.choose("Save", exact=True)
    s = d.wait("Is this your server?", 40)
    expect(s.has("can't check that it is the same server"), "the question doesn't say it can't be checked")
    expect("Save as another server" in s.focus_words(), "the focused choice isn't Save as another server: " + s.focus_words())
    expect(s.has("It's mine"), "there is no way to say it is yours")
    d.back()
    d.stop()


@test()
def another_romm_at_the_home_address_is_sent_no_sign_in(d, mock):
    """Phase 5 X2: the same private address on another network can be anyone's RomM. One that answers with other
    consoles is not this server: nothing signed goes to it. Back to its own consoles (or a RomM update), it is again."""
    library(d, mock)
    d.stop()
    mock.set(stranger=True)
    mock.clear()
    d.start()
    d.until("the app asked who answers at the home address", lambda: mock.seen("/api/heartbeat"), 30)
    time.sleep(12)
    signed = [r for r in mock.seen("/api/") if r.get("user")]
    expect(not signed, "a signed request went to another RomM at the home address: %s" % signed[:3])
    expect("com.yosemite.arcade" in d.front(), "the app left the screen when another RomM answered")
    mock.set(stranger=False, version="9.9.9")
    d.stop()
    d.start()
    d.wait_front("LibraryActivity", 30)
    d.wait("Your consoles", 40)
    expect([r for r in mock.seen("/api/") if r.get("user")], "this server after a RomM update got no signed request")
    mock.set(version=mockromm.VERSION)


@test()
def a_romm_that_hides_its_consoles_is_still_this_server(d, mock):
    """RomM 5.6 names its consoles only to who is signed in (seen on 5.6.0-alpha.1). The home address was told by them,
    so after that update nothing opened at home. This server's own covers tell it now; another RomM there, which
    hasn't them, still gets nothing signed."""
    library(d, mock)
    d.stop()                                   # (library() forgets what was asked while the app opened)
    mock.clear()
    d.start()
    d.until("the app learnt this server's covers", lambda: mock.seen("limit=40&offset=0&order_by=id"), 40)
    time.sleep(4)
    d.stop()
    mock.set(hidden=True, version="5.6.0")
    mock.clear()
    try:
        d.start()
        d.wait_front("LibraryActivity", 30)
        d.wait("Your consoles", 40)
        expect([r for r in mock.seen("/api/") if r.get("user")], "this server got no signed request after the update to RomM 5.6")
        d.stop()
        mock.set(stranger=True)
        mock.clear()
        d.start()
        d.until("the app asked who answers at the home address", lambda: mock.seen("/api/heartbeat"), 30)
        time.sleep(12)
        signed = [r for r in mock.seen("/api/") if r.get("user")]
        expect(not signed, "a signed request went to another RomM 5.6 at the home address: %s" % signed[:3])
    finally:
        mock.set(stranger=False, hidden=False, version=mockromm.VERSION)


@test("tv")
def removing_a_second_entry_leaves_the_first_signed_in(d, mock):
    """The same RomM saved twice (at two addresses) is one device there. Removing one entry ended every sign-in of that
    device, and the entry that stayed was signed out."""
    import harness
    if not TWIN:
        TWIN.append(harness.Mock(mock.port + 1))
    try:
        library(d, mock)
        settings(d, "Server & sign-in", "Add a server")
        d.choose("Add a server")
        d.wait("Home address", 20)
        d.focus("192.168.1.20:8080")
        d.key("DPAD_CENTER")
        d.type("10.0.2.2:%d" % TWIN[0].port)
        d.wait("10.0.2.2:%d" % TWIN[0].port)
        d.back()
        d.choose("Save", exact=True)
        d.wait("Is this your server?", 40)
        d.key("DPAD_CENTER")                   # Save as another server: the TV moves to it
        d.wait("http://10.0.2.2:%d" % TWIN[0].port, 30)
        leave_settings(d)
        d.wait("Your consoles", 60)            # (the website's sign-in goes by host, not port: signed in there at once)
        time.sleep(6)                          # (and the device's own sign-in is approved with it)
        mock.clear()
        settings(d, "Server & sign-in", "Add a server")
        d.choose("http://10.0.2.2:%d" % TWIN[0].port)
        d.wait("Remove this server", 20)
        d.choose("Remove this server")
        d.wait("Remove this server?", 20)
        d.choose("Remove", exact=True)
        d.until("RomM was asked which device this is", lambda: mock.seen("/api/devices", "GET"), 30)
        time.sleep(6)
        expect(not mock.seen("/api/client-tokens/", "DELETE"), "the device's sign-in was ended at RomM though the other entry uses it")
        expect("mock-token-sam" not in mockromm.STATE["revoked"], "the sign-in the other entry uses is no longer good")
    finally:
        d.fresh()                              # (the next test starts from no server)


@test()
def a_romm_too_old_is_refused_and_says_why(d, mock):
    """Review L5: nothing checked RomM's version, and an old one met unexplained failures. Adding it now says which
    RomM answered and what the app needs; nothing is saved."""
    d.fresh()
    mock.reset()
    mock.set(version="4.8.1")
    try:
        d.start()
        d.wait("Type an address", 60)
        d.choose("Type an address")
        d.wait("Home-network address")
        if d.kind == "tv":
            d.focus(ADDRESS_HINT)
            d.key("DPAD_CENTER")
        else:
            d.choose(ADDRESS_HINT)
        d.type(mock.address)
        d.wait(mock.address)
        d.back()
        d.choose("Check", exact=True)
        d.wait("needs RomM 5.4 or newer", 40)
        expect(d.screen().has("RomM 4.8"), "the refusal doesn't say which RomM answered")
        expect(not [r for r in mock.seen("/api/") if r.get("user")], "a signed request went to the too-old RomM")
    finally:
        mock.set(version=mockromm.VERSION)


@test()
def signing_out_ends_the_sign_in_at_romm(d, mock):
    """Phase 5 X10: Sign out ended the sign-in on the device only; a copied token stayed good at RomM. Now the app
    revokes this device's token at RomM (and ends the website session) before it forgets them."""
    library(d, mock)
    mock.clear()
    settings(d, "Server & sign-in" if d.kind == "tv" else "Your profile", "Sign out")   # (a phone: Sign out is on Your profile)
    if d.kind == "tv":
        d.focus("Sign out", exact=True)
        d.key("DPAD_CENTER")
    else:
        d.choose("Sign out", exact=True)
    # (two rows say "Sign out" here since Your profile lists the signed-in devices: this device's own row asks
    # "Sign out Yosemite Arcade?", the profile's asks "Sign out of this TV?"; either ends this device's sign-in at RomM)
    d.until("it asked before signing out", lambda: d.screen().has("Sign out of this") or d.screen().has("Sign out Yosemite Arcade?"), 30)
    d.choose("Sign out", exact=True)
    d.until("RomM was told the token ends", lambda: mock.seen("/api/client-tokens/", "DELETE"), 30)
    expect("mock-token-sam" in mockromm.STATE["revoked"], "the token is still good at RomM")


@test("tv")
def a_sign_in_romm_stops_accepting_is_noticed_on_any_screen(d, mock):
    """Review S5: a console page whose calls RomM refuses goes to signing in again, not a blank page."""
    library(d, mock)
    tab(d, "Consoles", "4 consoles · 42 games")
    d.choose("Game Boy Advance")
    d.wait_front("GamesActivity")
    d.wait("All games", 30)
    mock.set(expired=True)
    d.back()                                   # Home again, then the console once more: its calls are refused now
    try:
        d.wait_front("LibraryActivity", 15)
        d.choose("Game Boy Advance")           # (Home's own reload may already have found it: then it signs in)
    except Failed:
        pass
    d.until("the app went to signing in again",
            lambda: any(n in d.front() for n in ("SignInActivity", "ProfilesActivity")), 40)
    expect(mock.seen("/api/users/me"), "RomM's who-am-I was never asked to check the refusal")
    mock.set(expired=False)


@test()
def a_server_that_stops_answering_is_said_and_comes_back(d, mock):
    library(d, mock)
    d.stop()
    mock.set(down=True)
    d.start()
    d.until("the app asked the server while it was down", lambda: mock.seen("/api/"), 30)
    s = d.wait("", 5)
    expect("com.yosemite.arcade" in d.front(), "the app left the screen while its server was down")
    mock.set(down=False)
    d.stop()
    d.start()
    d.wait_front("LibraryActivity", 30)
    d.wait("Your consoles", 40)
