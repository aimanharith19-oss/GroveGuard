/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.grove.guard.fw.Firewall;

/** After a restart or an app update: restart realtime scanning, re-apply the firewall, schedule updates. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || "android.intent.action.QUICKBOOT_POWERON".equals(a)) {
            Firewall.onBoot(c.getApplicationContext());
            org.grove.guard.fw.Dns.onBoot(c.getApplicationContext());
        }
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) org.grove.guard.fw.Dns.ensure(c.getApplicationContext());
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a) || "android.intent.action.QUICKBOOT_POWERON".equals(a)) {
            RealtimeService.sync(c);
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) Firewall.ensureLocked(c);
            final Context ac = c.getApplicationContext();
            App.IO.execute(new Runnable() { @Override public void run() { org.grove.guard.fw.Lockdown.reapplyAll(ac); org.grove.guard.fw.PrivateDns.watch(ac); org.grove.guard.fw.PrivateDns.recheck(ac); } });
            Jobs.schedule(c);
        }
    }
}
