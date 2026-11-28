package com.yosemite.arcade;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Setup and server management. First launch lands here ("Connect to RomM");
 * later it's the server list. A server can carry a home address (used when
 * reachable) and an away address; discovery recognises an already-saved
 * server at a newly found address and offers to link the two.
 */
public class ServersActivity extends TvActivity {

    private Store store;
    private Discovery discovery;
    private LinearLayout col;
    private LinearLayout results;
    private TextView scanStatus;
    private boolean firstRun;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        discovery = new Discovery(this);
        render();
    }

    @Override
    protected void onDestroy() {
        discovery.cancel();
        super.onDestroy();
    }

    private void render() {
        List<Store.Server> servers = store.servers();
        firstRun = servers.isEmpty();
        col = Ui.page(this);
        col.addView(Ui.title(this, firstRun ? "Connect to RomM" : "Servers"));
        col.addView(Ui.text(this, firstRun
                ? "Arcade TV plays your RomM library on this TV. Find your server on the home network, or enter its address."
                : "Pick a server to use, or add another.", 16, Ui.MUTED));

        View first = null;
        if (!firstRun) {
            col.addView(Ui.heading(this, "Saved servers"));
            Store.Server active = store.active();
            for (final Store.Server s : servers) {
                boolean isActive = active != null && active.id.equals(s.id);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                TextView use = Ui.button(this, (isActive ? "✓  " : "") + s.name + "   ·   " + s.summary(), v -> choose(s));
                TextView edit = Ui.button(this, "Edit", v -> edit(s));
                LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                a.bottomMargin = Ui.dp(this, 8);
                LinearLayout.LayoutParams e = new LinearLayout.LayoutParams(Ui.dp(this, 120), ViewGroup.LayoutParams.WRAP_CONTENT);
                e.leftMargin = Ui.dp(this, 10);
                e.bottomMargin = Ui.dp(this, 8);
                row.addView(use, a);
                row.addView(edit, e);
                col.addView(row);
                if (first == null || isActive) first = use;
            }
        }

        col.addView(Ui.heading(this, "Add a server"));
        TextView find = Ui.button(this, "Find RomM on my network", v -> scan());
        col.addView(find);
        col.addView(Ui.button(this, "Enter an address", v -> form(null, null)));
        if (first == null) first = find;

        scanStatus = Ui.text(this, "", 15, Ui.MUTED);
        scanStatus.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        col.addView(scanStatus);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results);
        first.requestFocus();
    }

    private void choose(Store.Server s) {
        store.setActive(s.id);
        setResult(RESULT_OK);
        finish();
    }

    // ---- discovery ------------------------------------------------------------

    private void scan() {
        results.removeAllViews();
        scanStatus.setText("Searching your home network…");
        discovery.start(new Discovery.Listener() {
            @Override public void onFound(Romm.Probe p) {
                Store.Server known = store.byAddress(p.base);
                Store.Server same = known == null ? store.byFingerprint(p.fingerprint) : null;
                String label = "RomM " + p.version + "  at  " + Romm.shortForm(p.base);
                if (known != null) label += "   (saved: " + known.name + ")";
                else if (same != null) label += "   (home address of " + same.name + "?)";
                TextView b = Ui.button(ServersActivity.this, label, v -> add(p));
                results.addView(b);
                if (results.getChildCount() == 1) b.requestFocus();
            }
            @Override public void onProgress(int pct) {
                scanStatus.setText("Searching your home network…  " + pct + "%");
            }
            @Override public void onDone(int found, String note) {
                if (note != null) scanStatus.setText(note);
                else if (found == 0) scanStatus.setText("No RomM server found on the usual ports. Use \"Enter an address\" instead "
                        + "(for example 192.168.1.20:8080).");
                else scanStatus.setText("Found " + found + ". Pick one:");
            }
        });
    }

    // ---- adding -----------------------------------------------------------------

    interface Found { void onRomm(Romm.Probe p); }

    /** Resolve what the user typed in the background; report in plain words. */
    private void check(final String input, final Found then) {
        final AlertDialog wait = Ui.dialog(this, "Checking…").setMessage(Romm.clean(input)).setCancelable(false).show();
        new Thread(() -> {
            final Romm.Probe p = Romm.resolve(input);
            runOnUiThread(() -> {
                wait.dismiss();
                if (p.isRomm) then.onRomm(p);
                else Ui.dialog(this, "Couldn't use that address")
                        .setMessage(p.error == null ? "Nothing answered." : p.error)
                        .setPositiveButton("OK", null).show();
            });
        }, "arcade-check").start();
    }

    /** A verified RomM address: link it to a saved server or save a new one. */
    private void add(final Romm.Probe p) {
        discovery.cancel();
        final boolean local = Romm.isLocalUrl(p.base);
        Store.Server known = store.byAddress(p.base);
        if (known != null) { choose(known); return; }
        final Store.Server same = store.byFingerprint(p.fingerprint);
        if (same != null && (local ? same.local == null : same.remote == null)) {
            Ui.dialog(this, "Same server?")
                    .setMessage("This looks like " + same.name + ". Save " + Romm.shortForm(p.base) + " as its "
                            + (local ? "home-network" : "away (internet)") + " address? At home the app then uses "
                            + "the faster home address automatically.")
                    .setPositiveButton("Yes, link them", (d, w) -> {
                        if (local) same.local = p.base; else same.remote = p.base;
                        store.save(same);
                        choose(same);
                    })
                    .setNegativeButton("No, it's a different server", (d, w) -> saveNew(p, local))
                    .show();
            return;
        }
        saveNew(p, local);
    }

    private void saveNew(final Romm.Probe p, final boolean local) {
        form(null, p);
    }

    // ---- the server form: name, home address, away address, all in one ---------------------

    private static final String[] SCHEMES = {"http://", "https://"};

    /** One address row: an http/https switch and the rest of the address. */
    private static final class AddressField {
        final TextView scheme;
        final EditText rest;
        int which;
        AddressField(TextView scheme, EditText rest, int which) { this.scheme = scheme; this.rest = rest; this.which = which; }
        String value() {
            String r = rest.getText().toString().trim();
            if (r.isEmpty()) return null;
            if (Romm.hasScheme(r)) return Romm.clean(r); // typed a full address: take it as is
            return Romm.clean(SCHEMES[which] + r);
        }
    }

    private AddressField addressRow(LinearLayout box, String label, String current, int defaultScheme, String hint) {
        box.addView(Ui.text(this, label, 13, Ui.MUTED));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int which = defaultScheme;
        String rest = "";
        if (current != null) {
            which = current.startsWith("https://") ? 1 : 0;
            rest = current.replaceFirst("^https?://", "");
        }
        final TextView scheme = Ui.button(this, SCHEMES[which], null);
        scheme.setTextSize(16);
        scheme.setGravity(android.view.Gravity.CENTER);
        final EditText in = Ui.input(this, hint, rest);
        final AddressField f = new AddressField(scheme, in, which);
        scheme.setOnClickListener(v -> { f.which = 1 - f.which; scheme.setText(SCHEMES[f.which]); });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Ui.dp(this, 112), ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.rightMargin = Ui.dp(this, 10);
        row.addView(scheme, sl);
        row.addView(in, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.bottomMargin = Ui.dp(this, 12);
        box.addView(row, rl);
        return f;
    }

    /**
     * Add (target null) or edit a server in one form. found: a server discovery found, filled in.
     * Name is optional ("RomM" when left empty); each address picks http or https itself.
     */
    private void form(final Store.Server target, final Romm.Probe found) {
        discovery.cancel();
        String home = target != null ? target.local : null, away = target != null ? target.remote : null;
        if (found != null) { if (Romm.isLocalUrl(found.base)) home = found.base; else away = found.base; }
        final EditText name = Ui.input(this, "Optional, like Living room or Yosemite", target == null ? "" : target.name);
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout box = Ui.dialogBox(this);
        box.addView(Ui.text(this, "Server name", 13, Ui.MUTED));
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AddressField h = addressRow(box, "Home-network address (used whenever it answers)", home, 0, "192.168.1.20:8080");
        final AddressField a = addressRow(box, "Away address (used outside your home network)", away, 1, "romm.example.com");
        box.addView(Ui.text(this, "Fill in one or both. The app uses the home address whenever it answers.", 13, Ui.MUTED));
        AlertDialog.Builder b = Ui.dialog(this, target == null ? "Add a server" : "Edit " + target.name)
                .setView(box)
                .setPositiveButton("Save", (d, w) -> saveForm(target, name.getText().toString(), h.value(), a.value()))
                .setNegativeButton("Cancel", null);
        if (target != null) b.setNeutralButton("Remove", (d, w) -> Ui.dialog(this, "Remove " + target.name + "?")
                .setMessage("This only removes it from this TV.")
                .setPositiveButton("Remove", (d2, w2) -> { store.remove(target.id); render(); })
                .setNegativeButton("Cancel", null).show());
        Ui.showForm(b);
    }

    private void edit(final Store.Server s) {
        form(s, null);
    }

    /** Check each address (with the scheme picked), then save; say plainly what didn't work. */
    private void saveForm(final Store.Server target, final String name, final String home, final String away) {
        final AlertDialog wait = Ui.dialog(this, "Checking…").setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            Romm.Probe hp = null, ap = null;
            if (home != null) {
                hp = Romm.probe(home, 5000);
                if (!hp.isRomm) err = "Home address " + Romm.shortForm(home) + ": " + (hp.error == null ? "nothing answered." : hp.error);
            }
            if (err == null && away != null) {
                ap = Romm.probe(away, 8000);
                if (!ap.isRomm) err = "Away address " + Romm.shortForm(away) + ": " + (ap.error == null ? "nothing answered." : ap.error);
            }
            if (err == null && hp == null && ap == null) err = "Enter at least one address.";
            if (err == null && hp != null && ap != null && !hp.fingerprint.isEmpty() && !ap.fingerprint.isEmpty()
                    && !hp.fingerprint.equals(ap.fingerprint)) {
                err = "The home and away addresses answer as two different RomM servers. Save them as separate servers.";
            }
            final String error = err;
            final Romm.Probe h = hp, a = ap;
            runOnUiThread(() -> {
                wait.dismiss();
                if (error != null) {
                    Ui.dialog(this, "Not saved").setMessage(error)
                            .setPositiveButton("OK", null).show();
                    return;
                }
                String n = name.trim().isEmpty() ? "RomM" : name.trim();
                Store.Server s = target != null ? target : store.newServer(n);
                s.name = n;
                s.local = h == null ? null : h.base;
                s.remote = a == null ? null : a.base;
                Romm.Probe any = h != null ? h : a;
                s.fingerprint = any.fingerprint;
                store.save(s);
                Toast.makeText(this, "Saved " + n, Toast.LENGTH_SHORT).show();
                if (target == null) choose(s); else render();
            });
        }, "arcade-save").start();
    }

    @Override
    public void onBackPressed() {
        discovery.cancel();
        setResult(store.active() == null ? RESULT_CANCELED : RESULT_OK);
        super.onBackPressed();
    }
}
