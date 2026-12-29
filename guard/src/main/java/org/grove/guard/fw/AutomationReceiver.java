/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import org.grove.guard.Events;
import org.grove.guard.Prefs;
import org.grove.guard.RealtimeService;
import org.grove.guard.scan.Scanner;
import org.grove.guard.scan.Sigs;


/**
 * Lets Canopy Launcher, Tasker, MacroDroid or adb control Bastion:
 * <pre>
 *  adb shell am broadcast -a org.grove.guard.REALTIME -n org.grove.guard/.fw.AutomationReceiver --ez state true
 *  adb shell am broadcast -a org.grove.guard.SCAN -n org.grove.guard/.fw.AutomationReceiver
 *  adb shell am broadcast -a org.grove.guard.UPDATE -n org.grove.guard/.fw.AutomationReceiver
 * </pre>
 * Can be switched off in Settings ("Other apps can control Bastion").
 */
public class AutomationReceiver extends BroadcastReceiver {
    /** Small stand-in so the command code below can call pr.finish() both from a broadcast and a direct call. */
    private static final class PendingResult {
        private final Runnable r;
        PendingResult(Runnable r) { this.r = r; }
        void finish() { if (r != null) r.run(); }
    }

    @Override public void onReceive(final Context ctx, Intent i) {
        final Context c = ctx.getApplicationContext();
        String a = i.getAction();
        if (a == null) return;
        String mode = org.grove.guard.Trust.mode(c);
        if ("off".equals(mode) || ("key".equals(mode) && !org.grove.guard.Trust.keyOk(c, i.getStringExtra("key")))) {
            refused(c, a);
            return;
        }
        final BroadcastReceiver.PendingResult pr = goAsync();
        handle(c, i, new Runnable() { @Override public void run() { pr.finish(); } });
    }

    private static long lastRefusal;

    private static void refused(Context c, String action) {
        if (System.currentTimeMillis() - lastRefusal < 60000) return;
        lastRefusal = System.currentTimeMillis();
        Events.add(Events.ERROR, "Refused a command from another app", action + " · it didn't send Bastion's key (Settings > Security)");
    }

    /** Runs a command (from a broadcast with the right key, or from the trusted Grove Launcher through the status provider). */
    public static void handle(final Context c, Intent i, final Runnable done) {
        String a = i.getAction();
        final PendingResult pr = new PendingResult(done);
        switch (a) {
            case "org.grove.guard.REALTIME": {
                if (i.hasExtra("state")) {
                    Prefs.set(c, Prefs.REALTIME, i.getBooleanExtra("state", false));
                    RealtimeService.sync(c);
                    Events.add(Events.SCAN, i.getBooleanExtra("state", false) ? "Realtime scanning turned on" : "Realtime scanning turned off", "From another app");
                }
                pr.finish();
                break;
            }
            case "org.grove.guard.SCAN":
                if (!Scanner.start(c)) Toast.makeText(c, "Bastion: a scan is already running", Toast.LENGTH_SHORT).show();
                pr.finish();
                break;
            case "org.grove.guard.UPDATE":
                Sigs.update(c, true, null);
                pr.finish();
                break;
            default:
                pr.finish();
        }
    }
}
