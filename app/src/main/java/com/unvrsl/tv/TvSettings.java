package com.unvrsl.tv;

import android.content.*;
import android.os.Build;
import android.provider.Settings;
import android.view.KeyEvent;

final class TvSettings {
    static boolean isSettingsKey(int key, boolean map83) {
        return RuntimePolicy.gear(key,map83);
    }
    static boolean isTcl() {
        return (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(java.util.Locale.ROOT).contains("tcl");
    }
    static boolean start(Context c, Intent i) {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(i); return true; }
        catch (ActivityNotFoundException | SecurityException e) { return false; }
    }
    static boolean open(Context c) {
        for (String pkg : new String[]{"com.android.tv.settings", "com.google.android.tv.settings"}) {
            if (start(c, new Intent(Settings.ACTION_SETTINGS).setPackage(pkg))) return true;
            if (start(c, new Intent("com.android.settings.action.TV_SETTINGS").setPackage(pkg))) return true;
            if (start(c, new Intent().setClassName(pkg, pkg+".MainSettings"))) return true;
            Intent launch = c.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (launch != null && start(c, launch)) return true;
        }
        return start(c, new Intent(Settings.ACTION_SETTINGS)) || start(c,new Intent("com.android.settings.action.TV_SETTINGS"));
    }
    static boolean openPage(Context c, String action) { return start(c,new Intent(action)); }
}
