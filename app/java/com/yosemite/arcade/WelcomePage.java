package com.yosemite.arcade;

import android.view.KeyEvent;
import android.view.View;

/**
 * One step of the first run in WelcomeActivity: Check (WelcomeCheck), Make it yours (WelcomeYours) or the Tour
 * (WelcomeTour). The host makes a new page for each step it shows, and again when the accent changes (rebuild).
 */
interface WelcomePage {

    /**
     * The whole page, header included (SetupSteps.bar through a.steps; the Tour has none). It names its one purple button
     * with a.primary(...), which takes the focus first, and its other focus places with a.key(...) for a rebuild.
     */
    View build(WelcomeActivity a);

    /** The phone turned (or a Fold opened): the same views re-arranged for the form, never built again (rule 16). */
    void arrange(int form, boolean newForm);

    /** A key, before focus moves: true when the page used it. */
    boolean key(KeyEvent e);

    /** Back: true when the page handled it (a step back inside the run); false leaves the app, the step still owed. */
    boolean back();

    /** The hints bar's pairs ("OK", "Continue", "Back", "Leave"); asked again by a.hints(). */
    String[] hints();

    /** A quiet line at the right end of the hints bar (a TV; null: none). */
    default String hintsNote() { return null; }

    /** What the host knows changed (the server check answered, the person's name came): show it. */
    void changed();

    /** The page goes: its listeners and animations stop. */
    void gone();
}
