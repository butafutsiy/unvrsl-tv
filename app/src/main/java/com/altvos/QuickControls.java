package com.altvos;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.EditText;
import android.widget.Toast;
import com.altvos.DeviceSettings.Row;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;

final class QuickControls {
    static final int ADD = 82;
    private final LauncherActivity host;
    private volatile String status = "";
    private volatile String query = "";
    private volatile String target = "";
    private final ArrayList<Row> menu = new ArrayList<>();

    QuickControls(LauncherActivity host) { this.host = host; }

    private boolean granted(String key) {
        return host.checkSelfPermission(key) == PackageManager.PERMISSION_GRANTED;
    }

    private void add(String title, String value, String action) {
        menu.add(new Row(title, value, action));
    }

    private void section(String title, int id) { add(title, "", "q:" + id); }

    static final int WIFI_PERMISSION = 83;
    private boolean askedWifi;

    // Enter once per click. rows() also runs on the periodic refresh.
    void enterWifi() {
        try {
            if (wifi() != null && wifi().isWifiEnabled()) {
                if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) afterPermission();
                else if (!askedWifi) requestWifi();
            }
        } catch (RuntimeException unavailable) {
            // The panel can still offer system settings.
        }
    }

    private void requestWifi() {
        askedWifi = true;
        host.runOnUiThread(() -> {
            host.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION}, WIFI_PERMISSION);
        });
    }

    void afterPermission() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) return;
        try {
            if (wifi() != null) wifi().startScan();
        } catch (RuntimeException ignored) {
            // Android may throttle scans. Keep the last available results.
        }
    }

    // VPN state is reported by Android, not a local toggle. Networks invisible
    // to the launcher (split tunnels / work profiles) cannot be asserted off.
    String vpnStatus() {
        try {
            ConnectivityManager cm = host.getSystemService(ConnectivityManager.class);
            if (cm == null) return "Неизвестно";
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities c = cm.getNetworkCapabilities(active);
                if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "Активен";
            }
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "Активен";
            }
            return "Не обнаружен";
        } catch (RuntimeException unavailable) { return "Неизвестно"; }
    }

    private SharedPreferences vpnPrefs() {
        return host.getSharedPreferences("unvrsl_altvos_v040", Activity.MODE_PRIVATE);
    }

    // Only installed launchable packages able to provide Android VpnService.
    // No blanket installed-package permission or fabricated provider catalog.
    private ArrayList<LauncherActivity.AppEntry> vpnClients() {
        ArrayList<LauncherActivity.AppEntry> result = new ArrayList<>();
        PackageManager pm = host.getPackageManager();
        for (LauncherActivity.AppEntry app : host.installedApps()) {
            if (app.info == null) continue;
            try {
                for (ResolveInfo service : pm.queryIntentServices(
                        new Intent(VpnService.SERVICE_INTERFACE).setPackage(app.packageName), 0)) {
                    if (service.serviceInfo != null &&
                            Manifest.permission.BIND_VPN_SERVICE.equals(service.serviceInfo.permission)) {
                        result.add(app); break;
                    }
                }
            } catch (RuntimeException unavailable) { /* Package disappeared. */ }
        }
        result.sort((a,b) -> a.title.compareToIgnoreCase(b.title));
        return result;
    }

    String vpnClientName() {
        String chosen = vpnPrefs().getString("vpnClient", "");
        for (LauncherActivity.AppEntry a : vpnClients()) if (a.packageName.equals(chosen)) return a.title;
        return "Android";
    }

    Row[] vpnRows() {
        ArrayList<Row> options = new ArrayList<>();
        String chosen = vpnPrefs().getString("vpnClient", "");
        ArrayList<LauncherActivity.AppEntry> clients = vpnClients();
        boolean found = false;
        for (LauncherActivity.AppEntry a : clients) found |= a.packageName.equals(chosen);
        options.add(new Row("Настройки VPN Android", found ? "" : "✓", "vpn:select:"));
        for (LauncherActivity.AppEntry a : clients)
            options.add(new Row(a.title, a.packageName.equals(chosen) ? "✓" : "", "vpn:select:" + a.packageName));
        if (clients.isEmpty()) options.add(new Row("Нет доступных VPN-приложений", "", ""));
        return options.toArray(new Row[0]);
    }

    boolean vpnApply(String action) {
        try {
            if (action.startsWith("select:")) {
                String candidate = action.substring(7);
                if (!candidate.isEmpty()) {
                    boolean found = false;
                    for (LauncherActivity.AppEntry a : vpnClients()) found |= a.packageName.equals(candidate);
                    if (!found) return false;
                }
                vpnPrefs().edit().putString("vpnClient", candidate).apply();
                return true;
            }
            if ("open".equals(action)) {
                String chosen = vpnPrefs().getString("vpnClient", "");
                if (!chosen.isEmpty()) {
                    for (LauncherActivity.AppEntry a : vpnClients()) {
                        if (a.packageName.equals(chosen) && host.openApp(a.packageName, a.activityName, a.category))
                            return true;
                    }
                }
                return host.settings().apply(Settings.ACTION_VPN_SETTINGS, 0)
                    || host.settings().apply(Settings.ACTION_WIRELESS_SETTINGS, 0);
            }
        } catch (RuntimeException unavailable) { return false; }
        return false;
    }

    private Intent rebootIntent(DeviceSettings settings) {
        Intent restart = new Intent("com.android.tv.settings.REBOOT_DEVICE")
                .setPackage("com.android.tv.settings");
        return host.getPackageManager().resolveActivity(restart,
                PackageManager.MATCH_SYSTEM_ONLY | PackageManager.MATCH_DEFAULT_ONLY) != null
                && settings.available(restart) ? restart : null;
    }

    private void power(DeviceSettings settings) {
        if (!PowerMenuService.ready()) {
            add("Включить «UNVRSL TV · Меню питания»", "", Settings.ACTION_ACCESSIBILITY_SETTINGS);
            return;
        }
        add("Выключить", "", "q:3");
        if (rebootIntent(settings) != null) add("Перезагрузить", "", "q:restart");
    }

    private Intent inputIntent(TvInputInfo input) {
        return new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(input.getId()));
    }

    private boolean selectable(TvInputInfo input) {
        return input != null && input.getType() == TvInputInfo.TYPE_HDMI && input.getParentId() == null
                && !input.isHidden(host) && host.settings().available(inputIntent(input));
    }

    // Only physical inputs on this Android device. CEC children share a port.
    private void inputs() {
        TvInputManager manager = host.getSystemService(TvInputManager.class);
        if (manager != null) {
            for (TvInputInfo input : manager.getTvInputList()) {
                if (!selectable(input)) continue;
                CharSequence label = input.loadCustomLabel(host);
                if (label == null) label = input.loadLabel(host);
                int state = manager.getInputState(input.getId());
                add(label == null ? "HDMI" : label.toString(),
                        state == TvInputManager.INPUT_STATE_DISCONNECTED ? "Нет сигнала" : "",
                        "q:input:" + input.getId());
            }
        }
        if (menu.isEmpty()) add("Нет доступных HDMI-входов", "", "");
    }

    private boolean selectInput(String id) {
        TvInputManager manager = host.getSystemService(TvInputManager.class);
        TvInputInfo input = manager == null ? null : manager.getTvInputInfo(id);
        if (!selectable(input)) return false;
        host.startActivity(inputIntent(input));
        return true;
    }

    Row[] rows(int id, DeviceSettings settings, boolean panel) {
        menu.clear();
        try {
            switch (id) {
                case 4: networks(panel); break;
                case 5:
                    add("VPN", vpnStatus(), "vpn:open");
                    add("Выбранный клиент", vpnClientName(), "vpn:open");
                    break;
                case 8:
                    for (Row r : settings.list("remotes")) menu.add(r);
                    BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                    if (adapter != null) {
                        if (Build.VERSION.SDK_INT >= 31 && !granted(Manifest.permission.BLUETOOTH_CONNECT))
                            add("Показать сопряжённые", "", "q:bluetooth");
                        else if (adapter.isEnabled()) {
                            for (android.bluetooth.BluetoothDevice d : adapter.getBondedDevices())
                                add("Сопряжено", d.getName()==null ? "Bluetooth" : d.getName(), "q:8");
                        } else add("Bluetooth", "Выкл.", "q:8");
                    }
                    break;
                case 10: inputs(); break;
            }
        } catch (RuntimeException unavailable) { add("Нет доступа к данным", "", ""); }
        if (menu.isEmpty()) section("Открыть в Android", id);
        return menu.toArray(new Row[0]);
    }

    private WifiManager wifi() { return host.getApplicationContext().getSystemService(WifiManager.class); }

    private void networks(boolean panel) {
        WifiManager wifi = wifi();
        String name = host.network();
        if (!target.isEmpty() && target.equals(name)) { status = "Подключено"; target = ""; }
        if (panel) {
            if (!name.isEmpty()) menu.add(new Row(name, "Подключено", "q:4", -1));
        } else add("Подключение", host.connection(), "");
        if (!status.isEmpty() && !(panel && status.equals("Подключено"))) add(status, "", "");
        if (!panel) section("Настроить Wi-Fi в Android", 4);
        if (wifi == null || !wifi.isWifiEnabled()) { add("Wi-Fi", "Выкл.", "q:4"); return; }
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            if (panel) {
                boolean retry = host.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
                add("Разрешить поиск сетей", "", retry ? "q:wifiPermission" : "app:" + host.getPackageName());
                section("Настройки Wi-Fi", 4);
                return;
            }
            add("Разрешить поиск сетей", "", "q:location");
            add("Разрешения UNVRSL TV", "", "app:" + host.getPackageName());
            return;
        }
        if (Build.VERSION.SDK_INT>=28 && !host.getSystemService(LocationManager.class).isLocationEnabled()) {
            add("Включить геолокацию", "", Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            return;
        }
        if (!panel) add("Обновить список", "", "q:scan");
        ArrayList<ScanResult> scans = new ArrayList<>(wifi.getScanResults());
        scans.sort((a,b) -> Integer.compare(b.level,a.level));
        HashSet<String> seen = new HashSet<>();
        for (ScanResult scan : scans) {
            String ssid = scan.SSID;
            if (ssid == null || ssid.isEmpty()) continue;
            String caps = scan.capabilities;
            String type = caps.contains("PSK") ? "psk" : caps.contains("SAE") ? "sae" :
                    caps.matches(".*(WEP|EAP|OWE|WAPI|RSN|WPA).*") ? "system" : "open";
            if (panel && ssid.equals(name)) continue;
            if (!seen.add(type+":"+ssid)) continue;
            String action = Build.VERSION.SDK_INT < 30 || type.equals("system") ? "q:4" : "q:join:"+type+":"+ssid;
            if (panel) {
                menu.add(new Row(ssid, type.equals("open") ? "Открытая" : "", action,
                        1 + WifiManager.calculateSignalLevel(scan.level, 4)));
            } else {
                add(ssid, (ssid.equals(name) ? "В сети " : type.equals("open") ? "Открытая " : "") +
                        scan.level + " дБм", action);
            }
        }
        if (panel) {
            add(seen.isEmpty() ? "Искать сети" : "Обновить список", "", "q:refreshWifi");
            section("Настройки Wi-Fi", 4);
        } else if (seen.isEmpty()) add("Нет видимых сетей", "", "");
    }

    boolean apply(String action) {
        try {
            switch (action) {
                case "wifiPermission": requestWifi(); return true;
                case "refreshWifi": afterPermission(); return true;
                case "restart":
                    Intent restart = rebootIntent(host.settings());
                    if (restart == null || !PowerMenuService.ready()) return false;
                    host.startActivity(restart);
                    return true;
                case "location":
                    host.runOnUiThread(() -> host.requestPermissions(new String[]{
                            Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},80));
                    return true;
                case "bluetooth":
                    host.runOnUiThread(() -> host.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},81));
                    return true;
                case "scan":
                    status = wifi().startScan() ? "Поиск запрошен" : "Последние результаты Android";
                    return true;
                case "priority": case "normal":
                    host.getSystemService(NotificationManager.class).setInterruptionFilter(
                            action.equals("normal") ? NotificationManager.INTERRUPTION_FILTER_ALL :
                                    NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                    return true;
                case "search":
                    host.runOnUiThread(() -> editor(null,null));
                    return true;
                default:
                    if (action.startsWith("input:")) return selectInput(action.substring(6));
                    if (action.startsWith("join:")) {
                        String[] parts = action.split(":",3);
                        host.runOnUiThread(() -> editor(parts[1],parts[2]));
                        return true;
                    }
                    if (action.startsWith("launch:")) {
                        for (LauncherActivity.AppEntry a : host.installedApps()) {
                            if (a.info!=null && a.packageName.equals(action.substring(7))) {
                                host.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(a.category)
                                        .setClassName(a.packageName,a.activityName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                                return true;
                            }
                        }
                        return false;
                    }
                    return host.control(Integer.parseInt(action));
            }
        } catch (RuntimeException unavailable) { return false; }
    }

    private void hideKeyboard(EditText field) {
        if (field.getWindowToken()!=null)
            host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(field.getWindowToken(),0);
    }

    private void editor(String type, String ssid) {
        if (host.isFinishing() || host.isDestroyed()) return;
        boolean search = type==null;
        boolean open = "open".equals(type);
        EditText text = new EditText(host);
        text.setInputType(InputType.TYPE_CLASS_TEXT | (search ? 0 : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        text.setSaveEnabled(false);
        text.setSingleLine(true);
        text.setImeOptions(search ? android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                : android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        if (search) { text.setText(query); text.selectAll(); }
        AlertDialog.Builder builder = new AlertDialog.Builder(host)
                .setTitle(search ? "Найти приложение" : ssid)
                .setNegativeButton("Отмена", (dialog,which) -> hideKeyboard(text))
                .setOnCancelListener(dialog -> hideKeyboard(text))
                .setPositiveButton(search ? "Найти" : "Продолжить", (dialog,which) -> {
                    hideKeyboard(text);
                    if (search) query = text.getText().toString().trim();
                    else if (Build.VERSION.SDK_INT>=30) join(type,ssid,text.getText().toString());
                });
        if (open) builder.setMessage("Добавить открытую сеть Wi-Fi?");
        else builder.setView(text);
        AlertDialog dialog = builder.show();
        if (!open) {
            text.setOnEditorActionListener((v, action, key) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                        && action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                return true;
            });
            text.requestFocus();
            dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    private void join(String type,String ssid,String password) {
        try {
            WifiNetworkSuggestion.Builder b = new WifiNetworkSuggestion.Builder().setSsid(ssid);
            if ("psk".equals(type)) b.setWpa2Passphrase(password);
            else if ("sae".equals(type)) b.setWpa3Passphrase(password);
            ArrayList<WifiNetworkSuggestion> list = new ArrayList<>();
            list.add(b.build());
            target = ssid;
            host.startActivityForResult(new Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                    .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST,list),ADD);
        } catch (IllegalArgumentException bad) {
            Toast.makeText(host,"Проверьте параметры сети",Toast.LENGTH_LONG).show();
        } catch (RuntimeException unavailable) {
            status = "Подключите сеть через Android";
        }
    }

    void result(int result, Intent data) {
        ArrayList<Integer> codes = data==null ? null : data.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST);
        if (result != Activity.RESULT_OK) { target = ""; status = "Добавление отменено"; }
        else if (codes==null || codes.isEmpty()) status = "Проверьте подключение";
        else if (codes.get(0)==Settings.ADD_WIFI_RESULT_SUCCESS) status = "Сеть сохранена";
        else if (codes.get(0)==Settings.ADD_WIFI_RESULT_ALREADY_EXISTS) status = "Уже сохранена";
        else status = "Не удалось добавить сеть";
    }
}
