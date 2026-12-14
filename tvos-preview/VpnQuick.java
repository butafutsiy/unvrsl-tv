package com.techgenius.tvoslauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/** One native control tile; no VPN credentials, shell, or background service. */
final class VpnQuick {
    private static final String[] CLIENTS = {
        "com.happproxy", "su.happ.proxyutility", "com.v2ray.ang", "com.v2ray.ang.fdroid",
        "com.v2raytun.android", "dev.hexasoftware.v2box", "com.wireguard.android",
        "de.blinkt.openvpn", "net.openvpn.openvpn", "app.hiddify.com",
        "org.amnezia.vpn", "moe.nb4a", "com.nebula.karing", "com.clashforandroid",
        "com.github.kr328.clash", "com.surfshark.vpnclient.android", "com.nordvpn.android",
        "com.protonvpn.android", "com.expressvpn.vpn"
    };
    private VpnQuick() {}
    private static ConnectivityManager manager(Context c) {
        return (ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
    }
    // -1: unknown, 0: disconnected, 1: a visible system VPN is active.
    @SuppressWarnings("deprecation")
    static int state(Context c) {
        ConnectivityManager cm = manager(c);
        if (cm == null) return -1;
        try {
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return 1;
            }
            return 0;
        } catch (RuntimeException e) { return -1; }
    }
    static String status(Context c) {
        int s = state(c);
        return I18n.resourceString(c, s == 1 ? R.string.unvrsl_vpn_on :
                s == 0 ? R.string.unvrsl_vpn_off : R.string.unvrsl_vpn_unknown);
    }
    private static String client(Context c) {
        for (String p : CLIENTS) {
            try { c.getPackageManager().getApplicationInfo(p, 0); return p; }
            catch (PackageManager.NameNotFoundException | SecurityException ignored) {}
        }
        return null;
    }
    /** Only explicit, exported, permission-compatible client widget commands. */
    static boolean toggle(Context c) {
        String p = client(c);
        if (p == null) return false;
        boolean supported = false;
        for (int i = 0; i < 6; i++) if (CLIENTS[i].equals(p)) supported = true;
        if (!supported) return false;
        PackageManager pm = c.getPackageManager();
        Intent command = new Intent(p + ".action.widget.click").setPackage(p);
        try {
            for (ResolveInfo ri : pm.queryBroadcastReceivers(command, 0)) {
                ActivityInfo a = ri.activityInfo;
                if (a == null || !p.equals(a.packageName) || !a.exported || !a.enabled) continue;
                if (a.permission != null && c.checkSelfPermission(a.permission) != PackageManager.PERMISSION_GRANTED) continue;
                c.sendBroadcast(new Intent(command).setComponent(new ComponentName(p, a.name)));
                return true;
            }
            ComponentName fallback = new ComponentName(p, p + ".receiver.WidgetProvider");
            ActivityInfo a = pm.getReceiverInfo(fallback, 0);
            if (a.exported && a.enabled && p.equals(a.packageName) &&
                    (a.permission == null || c.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED)) {
                c.sendBroadcast(command.setComponent(fallback));
                return true;
            }
        } catch (RuntimeException | PackageManager.NameNotFoundException ignored) {}
        return false;
    }
    static void openClient(Context c) {
        String p = client(c);
        try {
            Intent i = p == null ? null : c.getPackageManager().getLeanbackLaunchIntentForPackage(p);
            if (i == null && p != null) i = c.getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
        } catch (RuntimeException ignored) {}
        try {
            c.startActivity(new Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
            Toast.makeText(c, I18n.resourceString(c, R.string.unvrsl_vpn_choose), Toast.LENGTH_SHORT).show();
        }
    }
    static void bind(Context c, View tile, TextView label) {
        final ConnectivityManager cm = manager(c);
        Runnable refresh = () -> {
            if (!tile.isAttachedToWindow()) return;
            String value = status(c);
            label.setText(value);
            tile.setContentDescription("VPN, " + value);
        };
        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { tile.post(refresh); }
            @Override public void onLost(Network n) { tile.post(refresh); }
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities nc) { tile.post(refresh); }
        };
        tile.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private boolean registered;
            @Override public void onViewAttachedToWindow(View v) {
                refresh.run();
                if (cm == null || registered) return;
                try {
                    NetworkRequest request = new NetworkRequest.Builder()
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                        .addTransportType(NetworkCapabilities.TRANSPORT_VPN).build();
                    cm.registerNetworkCallback(request, callback);
                    registered = true;
                } catch (RuntimeException ignored) {}
            }
            @Override public void onViewDetachedFromWindow(View v) {
                if (registered && cm != null) {
                    try { cm.unregisterNetworkCallback(callback); } catch (RuntimeException ignored) {}
                    registered = false;
                }
                tile.removeCallbacks(refresh);
            }
        });
    }
}
