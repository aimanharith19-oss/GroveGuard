/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/**
 * Uninstall protection: while Groveguard is a device admin, Android won't uninstall it (by accident, or by another
 * app or a scammer on the phone) until protection is switched off in Groveguard first. It asks for no other powers.
 */
public class Admin extends DeviceAdminReceiver {
    public static ComponentName me(Context c) { return new ComponentName(c, Admin.class); }

    public static boolean on(Context c) {
        DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class);
        return d != null && d.isAdminActive(me(c));
    }

    /** Android's own confirm screen; with Shizuku it's switched on directly. */
    public static void turnOn(final android.app.Activity a, final int req, final Runnable done) {
        if (org.grove.guard.fw.Shell.backend(a) != null) {
            final Context c = a.getApplicationContext();
            App.IO.execute(new Runnable() {
                @Override public void run() {
                    org.grove.guard.fw.Shell.run(c, "dpm set-active-admin --user current " + me(c).flattenToShortString() + "\n");
                    App.MAIN.post(new Runnable() { @Override public void run() { if (on(c)) { if (done != null) done.run(); } else ask(a, req); } });
                }
            });
            return;
        }
        ask(a, req);
    }

    private static void ask(android.app.Activity a, int req) {
        a.startActivityForResult(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, me(a))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Stops Groveguard from being uninstalled by accident or by another app. Groveguard gets no other powers over your phone."), req);
    }

    public static void turnOff(Context c) {
        DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class);
        if (d != null) d.removeActiveAdmin(me(c));
    }

    @Override public void onEnabled(Context c, Intent i) { Events.add(Events.FW, "Uninstall protection on", "Groveguard can't be uninstalled until you switch it off"); }

    @Override public void onDisabled(Context c, Intent i) { Events.add(Events.FW, "Uninstall protection off", "Groveguard can be uninstalled again"); }

    @Override public CharSequence onDisableRequested(Context c, Intent i) { return "Groveguard will stop protecting itself from being uninstalled."; }
}
