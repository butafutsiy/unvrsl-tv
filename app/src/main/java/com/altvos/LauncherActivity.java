package com.altvos;

import android.app.ActivityOptions;
import android.app.NativeActivity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.provider.ContactsContract;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.text.format.DateFormat;
import java.util.Date;
import java.io.File;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.provider.Settings;

import java.util.LinkedHashMap;
import java.util.Map;

public final class LauncherActivity extends NativeActivity {


    private SetupAssistant setup;
    private volatile AppearancePreview appearance;
    private final Object appearanceLock=new Object();
    AppearancePreview appearance(){
        if(appearance==null)synchronized(appearanceLock){if(appearance==null)appearance=new AppearancePreview(this);}
        return appearance;
    }
    public boolean appearancePreviewActive(){return appearance().active();}

    // Native system click/focus sounds only. Never change stream volume, mute,
    // sound settings, or substitute an asset on devices without these effects.
    private long lastNavigationSound = -1000L;
    public synchronized void navigationSound(int dx, int dy) {
        if (!hasWindowFocus() || isFinishing() || isDestroyed()) return;
        try {
            if (!appearance().bool(false,"navigationSounds",true)
                    || Settings.System.getInt(getContentResolver(),
                        Settings.System.SOUND_EFFECTS_ENABLED, 1) == 0) return;
            final long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastNavigationSound < 100L) return;
            final android.media.AudioManager audio = getSystemService(android.media.AudioManager.class);
            if (audio == null) return;
            final int effect = dx < 0 ? android.media.AudioManager.FX_FOCUS_NAVIGATION_LEFT
                    : dx > 0 ? android.media.AudioManager.FX_FOCUS_NAVIGATION_RIGHT
                    : dy < 0 ? android.media.AudioManager.FX_FOCUS_NAVIGATION_UP
                    : dy > 0 ? android.media.AudioManager.FX_FOCUS_NAVIGATION_DOWN
                    : android.media.AudioManager.FX_KEY_CLICK;
            lastNavigationSound = now;
            audio.playSoundEffect(effect);
        } catch (RuntimeException unavailable) {
            // OEM firmware may omit sound effects; remain silent.
        }
    }

    public int setupAction(int command) {
        if (command >= 0) {
            setup.state = SetupFlow.WAITING;
            runOnUiThread(() -> setup.action(command));
        }
        return setup.state;
    }

    final UpdateCenter updates = new UpdateCenter(this);
    final PhoneCompanion phone = new PhoneCompanion(this);
    public int pollPhoneCommand(boolean home) { return desks.tick(home)?10:phone.takeCommand(home); }
    public String takePhoneCatalogue() { return phone.takeCatalogue(); }
    public int commitPhoneCatalogue(long request, String order, String favorites) {
        return phone.commitCatalogue(request,order,favorites);
    }
    public void completePhoneCatalogue(long request, int code, String response) {
        phone.completeCatalogue(request,code,response);
    }
    Wallpapers walls;
    DeskScenes desks;
    DeskBackup backup;
    DesktopLayouts desktop;
    public int wallpaperFrame(int current, int w, int h, int art, int soft) {
        return walls.frame(current, w, h, art, soft);
    }
    public int wallpaperForegroundMask() { return walls==null?0:walls.foregroundMask(); }
    public int wallpaperWidgetInk(int count,boolean centered) {
        return walls==null?0:walls.widgetForegroundMask(count,centered);
    }
    public boolean wallpaperWidgetRowDark(int count,boolean centered){return walls!=null&&walls.widgetRowDark(count,centered);}
    public boolean wallpaperClockInkLayout(int position){return walls!=null&&walls.clockInkLayout(position);}
    public int wallpaperWidgetInkLayout(int count,boolean centered,int wideMask,int alignment){
        return walls==null?0:walls.widgetForegroundMaskLayout(count,centered,wideMask,alignment);
    }
    public int wallpaperWidgetGridInk(int count,int position,boolean shown,int code,boolean editing){
        return walls==null?0:walls.widgetForegroundMaskGrid(count,position,shown,code,editing,desktop.current()==2);
    }
    public boolean wallpaperWidgetRowDarkLayout(int count,boolean centered,int wideMask,int alignment){
        return walls!=null&&walls.widgetRowDarkLayout(count,centered,wideMask,alignment);
    }
    public int wallpaperChanged() {
        return walls.changed.getAndSet(false) ? 2 : walls.needsFrame() ? 1 : 0;
    }
    private DeviceSettings deviceSettings;

    DeviceSettings settings() {
        if (deviceSettings == null) deviceSettings = new DeviceSettings(this);
        return deviceSettings;
    }

    private final QuickControls quick = new QuickControls(this);
    QuickControls quickControls() { return quick; }
    public String vpnStatus() { return quick.vpnStatus(); }
    private DashboardWidgets dashboardWidgets;
    synchronized DashboardWidgets dashboard() {
        if (dashboardWidgets == null) dashboardWidgets = new DashboardWidgets(this);
        return dashboardWidgets;
    }
    public DashboardWidgets.Card[] dashboardCards() { return dashboard().cards(); }
    public String dashboardSpotifyArtKey() { return dashboard().spotifyArtKey(); }
    public int[] dashboardSpotifyArtPixels() { return dashboard().spotifyArtPixels(); }
    public String dashboardNewsArtKey() { return dashboard().newsArtKey(); }
    public int[] dashboardNewsArtPixels(String key) { return dashboard().newsArtPixels(key); }
    public boolean dashboardMediaWidgetOpen(){return dashboard().openMediaWidget();}
    public String dashboardMediaWidgetArtKey(){return dashboard().mediaWidgetArtKey();}
    public int[] dashboardMediaWidgetArtPixels(){return dashboard().mediaWidgetArtPixels();}
    public boolean openProviderWidget(String id){return dashboard().openProviderWidget(id);}
    public boolean scrollMedia(int provider,int step){return dashboard().scrollMedia(provider,step);}
    public int dashboardMediaRevision(){return dashboard().mediaDesktopRevision();}
    public MediaShelfPanel.DesktopEntry[] dashboardMediaRows(){return dashboard().mediaDesktopRows();}
    public int dashboardVpnPlacement() { return dashboard().vpnPlacement(); }
    public boolean dashboardCenterClock() { return dashboard().centerClock(); }
    public int dashboardClockStyle() { return dashboard().clockStyle(); }
    public int dashboardWidgetInkMode(){return dashboard().widgetInkMode();}
    public int dashboardClockSize() { return dashboard().clockSize(); }
    public int[] dashboardAppearance() { return dashboard().appearanceSnapshot(); }
    public String dashboardPreviewWidgetInfo(int index) { return dashboard().previewWidgetInfo(index); }
    public String dashboardDate() {
        java.util.Locale locale = java.util.Locale.getDefault();
        String date = new java.text.SimpleDateFormat("EEEE, d MMMM", locale).format(new java.util.Date());
        if (!date.isEmpty()) date = date.substring(0,1).toUpperCase(locale) + date.substring(1);
        String weather = dashboard().centerWeatherCaption();
        return DashboardPolicy.clockCaption(dashboard().showClockDate(),date,weather);
    }
    public String dashboardClockText() {
        return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(new java.util.Date());
    }

    public DeviceSettings.Row[] settingsRows(String page) {
        if(page.equals("desktop"))return desktop.rows();
        if(page.equals("desktop-editor"))return desktop.editRows();
        if(page.equals("desks"))return desks.rows();
        if (page.equals("widgets") || page.startsWith("widgets-")) return dashboard().rows(page);
        if (page.startsWith("panel") || page.startsWith("quick"))
            return quick.rows(Integer.parseInt(page.substring(5)), settings(), page.startsWith("panel"));
        return settings().list(page);
    }

    public void enterWifi() { quick.enterWifi(); }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == SetupAssistant.REQUEST) setup.result();
        if (request == QuickControls.WIFI_PERMISSION) quick.afterPermission();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (backup!=null && backup.result(request,result,data))return;
        if (request == Wallpapers.PICK && result == RESULT_OK && data != null) walls.result(data);
        if (request == SetupAssistant.REQUEST) setup.result();
        updates.result(request, result);
        if (request == QuickControls.ADD) quick.result(result, data);
    }
    public String desktopEditorTarget(){return desktop.selected();}
    public boolean settingsApply(String action, int direction) {
        phone.cancelLayout();
        if(action.equals("desktop:pages")||action.equals("desktop:reverse")||action.equals("desktop:nextPage"))return desktop.pageAction(action);
        if(action.equals("desktop:title"))return desktop.titleToggle();
        if(action.equals("desktop:clockSize"))return desktop.clockSize(direction);
        if(action.matches("desktop:[0-3]"))return desktop.switchTo(Integer.parseInt(action.substring(8)));
        if(action.startsWith("editor:select-start:")){
            if(appearance().active())return false;
            desktop.begin(action.substring(20));
            return appearance().begin();
        }
        if(action.startsWith("editor:"))return desktop.edit(action.substring(7),direction);
        if("preview:begin".equals(action)){appearance().begin();dashboard().previewStarted();preview.stop();return true;}
        if("preview:apply".equals(action))return appearance().apply();
        if("preview:cancel".equals(action))return appearance().cancel();
        if("preview:reset".equals(action))return appearance().reset();
        if("preview:clock:-1".equals(action)||"preview:clock:1".equals(action)){
            if(!appearancePreviewActive())return false;
            return dashboard().apply("widget:clockSize",action.endsWith(":-1")?-1:1);
        }
        if("preview:style:-1".equals(action)||"preview:style:1".equals(action)){
            if(!appearancePreviewActive())return false;
            return dashboard().apply("widget:clockStyle",action.endsWith(":-1")?-1:1);
        }
        if("preview:position:-1".equals(action)||"preview:position:1".equals(action)){
            if(!appearancePreviewActive())return false;
            return dashboard().changeClockPosition(action.endsWith(":-1")?-1:1);
        }
        if(action.startsWith("preview:widgetMove:")||action.startsWith("preview:widgetToggle:"))
            return dashboard().previewWidgetAction(action);
        if(appearancePreviewActive()&&!PreviewValues.actionAllowed(action))return false;
        if(action.startsWith("desk:"))return desks.apply(action.substring(5),direction);
        if (action.startsWith("widget:")) return dashboard().apply(action, direction);
        return action.startsWith("q:") ? quick.apply(action.substring(2)) : settings().apply(action, direction);
    }
    public int settingsFlags() { return settings().flags(); }
    public int motionFlags() { return settings().motionFlags(); }

    static final class AppEntry {
        final String packageName;
        final String activityName;
        final String category;
        final int libraryCategory;
        final String title;
        final ActivityInfo info;
        final long revision;

        AppEntry() {
            packageName = "com.unvrsl.tv.universal.settings";
            title = "Настройки лаунчера";
            activityName = category = "";
            libraryCategory=-1;
            info = null;
            revision = 0;
        }

        // A reserved catalogue action; info stays null so it can never be
        // offered as an installed VPN client or package-manager launch target.
        AppEntry(String key) {
            if(!VpnTilePolicy.KEY.equals(key))throw new IllegalArgumentException("Invalid catalogue action");
            packageName=key;
            title="VPN";
            activityName=category="";
            libraryCategory=-1;
            info=null;revision=0;
        }

        AppEntry(ActivityInfo activity, String category, String title) {
            packageName = activity.packageName;
            activityName = activity.name;
            this.category = category;
            this.libraryCategory = activity.applicationInfo.category;
            this.title = title;
            this.info = activity;
            revision = new java.io.File(activity.applicationInfo.sourceDir).lastModified();
        }
    }

    // Called on the Rust UI thread. PackageManager queries do not require the Android UI thread.
    public AppEntry[] installedApps() {
        PackageManager manager = getPackageManager();
        Map<String, AppEntry> apps = new LinkedHashMap<>();
        collectApps(manager, Intent.CATEGORY_LEANBACK_LAUNCHER, apps);
        collectApps(manager, Intent.CATEGORY_LAUNCHER, apps);
        apps.put("com.unvrsl.tv.universal.settings", new AppEntry());
        if(vpnTileEnabled())apps.put(VpnTilePolicy.KEY,new AppEntry(VpnTilePolicy.KEY));
        return apps.values().toArray(new AppEntry[0]);
    }

    private void collectApps(PackageManager manager, String category, Map<String, AppEntry> apps) {
        Intent filter = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo resolved : manager.queryIntentActivities(filter, 0)) {
            ActivityInfo activity = resolved.activityInfo;
            if (activity == null || !activity.exported || !activity.enabled
                    || getPackageName().equals(activity.packageName)
                    || VpnTilePolicy.KEY.equals(activity.packageName) || apps.containsKey(activity.packageName)) {
                continue;
            }
            if (activity.permission != null
                    && manager.checkPermission(activity.permission, getPackageName()) != PackageManager.PERMISSION_GRANTED) {
                continue;
            }

            CharSequence label = resolved.loadLabel(manager);
            String title = label == null ? activity.packageName : label.toString();
            apps.put(activity.packageName, new AppEntry(activity, category, title));
        }
    }

    public int[] loadIcon(AppEntry entry, int size) {
        try {
            PackageManager manager = getPackageManager();
            ActivityInfo info = entry.info;
            Drawable icon = info.loadBanner(manager);
            if (icon == null) icon = info.applicationInfo.loadBanner(manager);
            if (icon == null) icon = info.loadIcon(manager);
            return readIcon(icon, size);
        } catch (RuntimeException unavailable) {
            return new int[0];
        }
    }

    private static int[] readIcon(Drawable icon, int size) {
        if (icon == null) {
            return new int[0];
        }
        boolean wide = icon.getIntrinsicWidth() > 1.4 * icon.getIntrinsicHeight();
        int height = wide ? size * 9 / 8 : size;
        int width = wide ? height * 5 / 3 : size;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int intrinsicW=Math.max(1,icon.getIntrinsicWidth()), intrinsicH=Math.max(1,icon.getIntrinsicHeight());
        float factor=Math.min((float)width/intrinsicW,(float)height/intrinsicH);
        int targetW=Math.max(1,Math.min(width,Math.round(intrinsicW*factor)));
        int targetH=Math.max(1,Math.min(height,Math.round(intrinsicH*factor)));
        int left=(width-targetW)/2, top=(height-targetH)/2;
        icon.setBounds(left,top,left+targetW,top+targetH);
        icon.draw(new Canvas(bitmap));
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        bitmap.recycle();
        if (wide) BannerFit.fill(pixels,width,height,left,top,targetW,targetH);
        return pixels;
    }

    public boolean openApp(String packageName, String activityName, String category) {
        if(VpnTilePolicy.KEY.equals(packageName))return false;
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .setClassName(packageName, activityName)
                .addCategory(category)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            ActivityOptions transition = ActivityOptions.makeCustomAnimation(
                    this, settings().motionValue(MotionPolicy.MODE)==1?R.anim.app_enter_fast:R.anim.app_enter,
                    settings().motionValue(MotionPolicy.MODE)==1?R.anim.launcher_hold_fast:R.anim.launcher_hold);
            getApplicationContext().startActivity(intent, transition.toBundle());
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    public String clockText() {
        return DateFormat.getTimeFormat(this).format(new Date());
    }

    public String network() {
        try {
            android.net.wifi.WifiManager wifi = getApplicationContext()
                    .getSystemService(android.net.wifi.WifiManager.class);
            if (wifi == null || !wifi.isWifiEnabled()) return "";
            String name = wifi.getConnectionInfo().getSSID();
            if (name == null || "<unknown ssid>".equals(name)) return "";
            return name.replace("\"", "");
        } catch (RuntimeException unavailable) { return ""; }
    }

    private final java.util.concurrent.atomic.AtomicBoolean entrance = new java.util.concurrent.atomic.AtomicBoolean(true);
    private final BroadcastReceiver sleepReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            entrance.set(true);
            phone.stop();
        }
    };

    @Override protected void onCreate(android.os.Bundle state) {
        // The launcher canvas has no editor. Text entry uses separate dialog windows.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        setup = new SetupAssistant(this);
        walls = new Wallpapers(this);
        desks = new DeskScenes(this);
        backup = new DeskBackup(this);
        desktop = new DesktopLayouts(this);
        desktop.initialize();
        super.onCreate(state);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_DREAMING_STARTED);
        registerReceiver(sleepReceiver, filter);
    }

    public boolean takeEntrance() {
        return getSystemService(android.os.PowerManager.class).isInteractive()
                && entrance.getAndSet(false);
    }

    public String dateText() {
        return new java.text.SimpleDateFormat("d MMMM", java.util.Locale.getDefault()).format(new Date());
    }

    public String connection() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = manager.getNetworkCapabilities(manager.getActiveNetwork());
        if (caps == null) return "Нет сети";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
        String ssid = network();
        return ssid.isEmpty() ? "В сети" : ssid;
    }

    public boolean hasParentalControls() {
        return new Intent("android.settings.PARENTAL_CONTROLS").resolveActivity(getPackageManager()) != null;
    }

    public boolean control(int index) {
        try {
            switch (index) {
                case 2: return settings().apply(DeviceSettings.W2 ? Settings.ACTION_SYNC_SETTINGS : "android.settings.USER_SETTINGS", 0);
                case 3:
                    if (!PowerMenuService.showMenu()) {
                        runOnUiThread(() -> new android.app.AlertDialog.Builder(this)
                                .setTitle("Меню питания")
                                .setMessage("Для системного меню включите «UNVRSL TV · Меню питания» в специальных возможностях Android. Также можно воспользоваться кнопкой питания на пульте.")
                                .setNegativeButton("Отмена", null)
                                .setPositiveButton("Открыть настройки", (dialog, button) ->
                                        settings().apply(Settings.ACTION_ACCESSIBILITY_SETTINGS, 0))
                                .show());
                    }
                    return true;
                case 4: return settings().apply(Settings.ACTION_WIFI_SETTINGS, 0);
                case 5: return quick.vpnApply("open");
                case 6: return settings().apply(Settings.ACTION_SOUND_SETTINGS, 0);
                case 8: return settings().apply(Settings.ACTION_BLUETOOTH_SETTINGS, 0);
                case 9: return settings().apply(Settings.ACTION_ACCESSIBILITY_SETTINGS, 0);
                case 10: return settings().apply(hasParentalControls() ?
                        "android.settings.PARENTAL_CONTROLS" : Settings.ACTION_SECURITY_SETTINGS, 0);
                case 11:
                    Intent search = new Intent(android.app.SearchManager.INTENT_ACTION_GLOBAL_SEARCH);
                    if (DeviceSettings.W2) {
                        Intent alternative = new Intent(search).setPackage("com.ugoos.suggestions");
                        if (alternative.resolveActivity(getPackageManager()) != null) search = alternative;
                    }
                    startActivity(search);
                    return true;
                default: return false;
            }
        } catch (RuntimeException unavailable) { return false; }
    }

    // Only the local "Me" photo, and only after explicit opt-in.
    public int[] profilePhoto() {
        int style=settings().motionValue(MotionPolicy.AVATAR);
        if(style==MotionPolicy.PHONE_AVATAR)return readPhoneAvatar();
        if(style!=0)return null;
        if (!getSharedPreferences("unvrsl_altvos_v040", MODE_PRIVATE).getBoolean("photo", false)
                || checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return null;
        try (java.io.InputStream stream = ContactsContract.Contacts.openContactPhotoInputStream(
                getContentResolver(), ContactsContract.Profile.CONTENT_URI)) {
            if (stream == null) return null;
            Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(stream);
            if (bitmap == null) return null;
            int[] pixels = new int[96 * 96];
            Bitmap.createScaledBitmap(bitmap, 96, 96, true).getPixels(pixels, 0, 96, 0, 0, 96, 96);
            return pixels;
        } catch (java.io.IOException | RuntimeException unavailable) { return null; }
    }

    private File phoneAvatar(){return new File(getFilesDir(),"phone-avatar.jpg");}
    boolean hasPhoneAvatar(){return phoneAvatar().isFile();}
    private int[] readPhoneAvatar(){
        Bitmap bitmap=null;
        try{
            bitmap=android.graphics.BitmapFactory.decodeFile(phoneAvatar().getPath());
            if(bitmap==null||bitmap.getWidth()!=96||bitmap.getHeight()!=96)return null;
            int[] pixels=new int[96*96];bitmap.getPixels(pixels,0,96,0,0,96,96);return pixels;
        }catch(RuntimeException unavailable){return null;}
        finally{if(bitmap!=null)bitmap.recycle();}
    }
    synchronized boolean importPhoneAvatar(File staged){
        if(appearancePreviewActive()||staged==null||!staged.isFile())return false;
        // Sanitized image is already in this private directory; rename replaces
        // only the avatar slot, never the existing wallpaper/photo album.
        if(!staged.renameTo(phoneAvatar()))return false;
        appearance().put(false,MotionPolicy.AVATAR,MotionPolicy.PHONE_AVATAR);
        walls.changed.set(true);return true;
    }
    synchronized boolean clearPhoneAvatar(){
        if(appearancePreviewActive())return false;
        File file=phoneAvatar();
        if(file.exists()&&!file.delete())return false;
        if(settings().motionValue(MotionPolicy.AVATAR)==MotionPolicy.PHONE_AVATAR)
            appearance().put(false,MotionPolicy.AVATAR,0);
        walls.changed.set(true);return true;
    }

    public void requestPhoto() {
        runOnUiThread(() -> requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS}, 71));
    }

    public String order() {
        return getSharedPreferences("unvrsl_altvos_v040", MODE_PRIVATE).getString("order", "");
    }

    // Distinguish an untouched code24 catalogue from a deliberately empty Dock.
    public String favoritePackages() {
        return getSharedPreferences("unvrsl_altvos_v040", MODE_PRIVATE).getString("favorites", "-");
    }

    public synchronized void initializeCatalogue(String order,String favorites) {
        if (!"-".equals(favoritePackages())) return;
        // A legacy saved order can contain apps not yet returned by PackageManager.
        CataloguePersistence.Change edit=CataloguePersistence.initialize(
                order(),order,favorites);
        writeCatalogue(edit.order,edit.favorites);
    }

    public synchronized void saveCatalogue(String order, String favorites) {
        // Explicit edits describe the current resolved catalogue, not all saved
        // packages. Keep absent entries (including hidden and favorite slots).
        CataloguePersistence.Change edit=CataloguePersistence.edit(
                order(),favoritePackages(),order,favorites);
        writeCatalogue(edit.order,edit.favorites);
    }

    private void writeCatalogue(String order,String favorites) {
        if (order().equals(order) && favoritePackages().equals(favorites)) return;
        // Order and favorite membership change together, never as separate writes.
        if (!getSharedPreferences("unvrsl_altvos_v040", MODE_PRIVATE).edit()
                .putString("order", order).putString("favorites", favorites).commit())
            throw new IllegalStateException("Could not save catalogue");
    }

    boolean vpnTileEnabled() {
        return getSharedPreferences("unvrsl_altvos_v040",MODE_PRIVATE).getBoolean("vpnTileEnabled",false);
    }

    String vpnTileLabel(){return VpnTilePolicy.label(vpnTileEnabled(),order(),favoritePackages());}

    // Settings is the only opt-in path. Membership, order and favorites are
    // committed in one edit, without changing selected VPN client or placement.
    synchronized boolean toggleVpnTile(){
        if(appearancePreviewActive())return false;
        VpnTilePolicy.Change edit=VpnTilePolicy.toggle(vpnTileEnabled(),order(),favoritePackages());
        return getSharedPreferences("unvrsl_altvos_v040",MODE_PRIVATE).edit()
                .putBoolean("vpnTileEnabled",edit.enabled)
                .putString("order",edit.order).putString("favorites",edit.favorites).commit();
    }

    private final Shelf shelf = new Shelf();

    static final String TV_LISTINGS = "android.permission.READ_TV_LISTINGS";
    private static final int REQUEST_LISTINGS = 42;

    // Called by the native event loop. Only show a prompt after an explicit Up press.
    public void prepareShelf(String packages) {
        if(appearancePreviewActive())return;
        if (checkSelfPermission(TV_LISTINGS) == PackageManager.PERMISSION_GRANTED)
            shelf.prepare(this, packages);
    }

    public synchronized boolean requestShelf(String pkg, long epoch, boolean haveModel, boolean force) {
        if(appearancePreviewActive())return false;
        shelfEpoch = epoch;
        boolean allowed = checkSelfPermission(TV_LISTINGS) == PackageManager.PERMISSION_GRANTED;
        shelf.request(getContentResolver(), allowed ? pkg : "", haveModel, force);
        return !allowed && !pkg.isEmpty()
                && !getSharedPreferences("unvrsl_altvos_v040", MODE_PRIVATE).getBoolean("listingsAsked", false);
    }

    public void enableShelf() {
        if(appearancePreviewActive())return;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            getSharedPreferences("unvrsl_altvos_v040", MODE_PRIVATE).edit().putBoolean("listingsAsked", true).apply();
            requestPermissions(new String[]{TV_LISTINGS}, REQUEST_LISTINGS);
        });
    }

    private long shelfEpoch;

    // An obsolete image job must never consume the next selection's pixel buffers.
    public synchronized Shelf.Card[] shelfCards(long epoch) {
        if (epoch != shelfEpoch) return null;
        if (checkSelfPermission(TV_LISTINGS) != PackageManager.PERMISSION_GRANTED) return new Shelf.Card[0];
        return shelf.cards();
    }

    public boolean openCard(String pkg, String link) {
        try {
            Intent intent = Shelf.cardIntent(link, pkg);
            if (intent == null) return false;
            startActivity(intent);
            return true;
        } catch (Exception unavailable) { return false; }
    }

    private final Preview preview = new Preview(this);
    public int previewFrame(int id, String path, boolean sound, boolean hold, float[] transform) {
        if(appearancePreviewActive())return 0;
        return preview.frame(id,path,sound,hold,transform);
    }
    public void stopPreview() { preview.stop(); }
    @Override protected void onPause() { if(dashboardWidgets!=null)dashboardWidgets.foreground(false); phone.foreground(false); walls.pause(true); updates.pause(); preview.pause(true); super.onPause(); }
    @Override protected void onResume() {
        walls.pause(false);
        super.onResume();
        phone.foreground(true);
        dashboard().foreground(true);
        preview.pause(false);
        if (setup.state == SetupFlow.CLOSED) updates.resume();
    }

    @Override protected void onStop() {
        appearance().cancel();
        shelf.background();
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) shelf.trim();
    }

    @Override protected void onDestroy() {
        appearance().cancel();
        phone.destroy();
        if (dashboardWidgets != null) dashboardWidgets.close();
        walls.close();
        updates.destroy();
        preview.destroy();
        unregisterReceiver(sleepReceiver);
        shelf.close();
        super.onDestroy();
    }
}
