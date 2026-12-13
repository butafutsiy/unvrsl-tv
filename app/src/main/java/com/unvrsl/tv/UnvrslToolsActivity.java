package com.unvrsl.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class UnvrslToolsActivity extends Activity {
    public static final String PAGE = "com.unvrsl.tv.PAGE";
    public static final String PACKAGE = "com.unvrsl.tv.PACKAGE";
    public static final String VPN = "vpn";
    public static final String VPN_TOGGLE = "vpnToggle";
    public static final String SCENES = "scenes";
    public static final String TV_SETTINGS = "tvSettings";
    public static final String WIFI = "wifi";
    public static final String BLUETOOTH = "bluetooth";
    public static final String WIDGETS = "widgets";
    public static final String REMOTE = "remote";
    public static final String BACKUP = "backup";
    public static final String PHONE = "phone";
    public static final String APPS = "apps";
    public static final String FILES = "files";
    public static final String SETTINGS = "settings";
    public static final String DIAGNOSTICS = "diagnostics";
    public static final String DASHBOARD = "dashboard";
    private boolean routedLaunch, dashboard, quick;
    private boolean dialogSeen;

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!quick) return;
        if (!focused) dialogSeen = true;
        if (focused && (dialogSeen || getIntent().getStringExtra(PAGE)==null)) handler.postDelayed(() -> {
            if (resumed && hasWindowFocus() && !vpnPending && !isFinishing()) finish();
        }, 120);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        if (getIntent() == null) return;
        String target = getIntent().getStringExtra(PACKAGE);
        String page = getIntent().getStringExtra(PAGE);
        getIntent().removeExtra(PACKAGE);
        getIntent().removeExtra(PAGE);
        if (target != null) {
            ComponentName component = protectedComponent(this, target);
            if (component == null) {
                finish();
                return;
            }
            try {
                ActivityInfo info = getPackageManager().getActivityInfo(component, 0);
                routedLaunch = true;
                smartLaunch(new App(component.flattenToString(),
                        info.loadLabel(getPackageManager()).toString(), 0, null));
            } catch (PackageManager.NameNotFoundException e) {
                toast("Приложение недоступно");
                finish();
            }
            return;
        }
        if (page == null) { finish(); return; }
        switch (page) {
            case DASHBOARD: break;
            case VPN: vpnMenu(); break;
            case VPN_TOGGLE: vpnClick(); break;
            case SCENES: sceneMenu(); break;
            case TV_SETTINGS: openTvSettings(); finish(); break;
            case WIFI: openSettings(Settings.ACTION_WIFI_SETTINGS); finish(); break;
            case BLUETOOTH: openSettings(Settings.ACTION_BLUETOOTH_SETTINGS); finish(); break;
            case WIDGETS: widgets(); break;
            case REMOTE: remoteOptions(); break;
            case BACKUP: backupMenu(); break;
            case PHONE: phoneNotes(); break;
            case APPS: manageApps(); break;
            case FILES: fileMenu(); break;
            case SETTINGS: showSettings(); break;
            case DIAGNOSTICS: diagnostics(); break;
            default: break;
        }
    }

    public static ComponentName protectedComponent(Context context, String packageName) {
        SharedPreferences settings = context.getSharedPreferences("unvrsl_tv", Context.MODE_PRIVATE);
        for (String key : settings.getStringSet("smartVpnApps", Collections.emptySet())) {
            ComponentName component = ComponentName.unflattenFromString(key);
            if (component != null && component.getPackageName().equals(packageName)) {
                PackageManager manager = context.getPackageManager();
                Intent launch = manager.getLeanbackLaunchIntentForPackage(packageName);
                if (launch == null) launch = manager.getLaunchIntentForPackage(packageName);
                return launch == null || launch.getComponent() == null ? component : launch.getComponent();
            }
        }
        return null;
    }

    public static void recordAppLaunch(Context context, String component) {
        SharedPreferences settings = context.getSharedPreferences("unvrsl_tv", Context.MODE_PRIVATE);
        List<String> recent = new ArrayList<>(Arrays.asList(settings.getString("recent", "").split("\n")));
        recent.remove("");
        recent.remove(component);
        recent.add(0, component);
        List<String> trimmed = recent.subList(0, Math.min(6, recent.size()));
        String key = "use:" + component;
        settings.edit().putString("recent", android.text.TextUtils.join("\n", trimmed))
                .putInt(key, Math.min(1000000, settings.getInt(key, 0) + 1)).apply();
    }

    public static boolean changeSmartVpnRule(Context context, String packageName) {
        SharedPreferences settings = context.getSharedPreferences("unvrsl_tv", Context.MODE_PRIVATE);
        Set<String> rules = new HashSet<>(settings.getStringSet("smartVpnApps", Collections.emptySet()));
        boolean removed = rules.removeIf(key -> {
            ComponentName component = ComponentName.unflattenFromString(key);
            return component != null && component.getPackageName().equals(packageName);
        });
        if (!removed) {
            PackageManager manager = context.getPackageManager();
            Intent launch = manager.getLeanbackLaunchIntentForPackage(packageName);
            if (launch == null) launch = manager.getLaunchIntentForPackage(packageName);
            if (launch == null || launch.getComponent() == null) return false;
            rules.add(launch.getComponent().flattenToString());
        }
        settings.edit().putStringSet("smartVpnApps", rules).apply();
        return true;
    }

    public static boolean handleTvSettingsKey(Context context, int keyCode) {
        if (keyCode != KeyEvent.KEYCODE_SETTINGS && keyCode != KeyEvent.KEYCODE_NOTIFICATION) return false;
        SharedPreferences settings = context.getSharedPreferences("unvrsl_tv", Context.MODE_PRIVATE);
        if (!TvSettings.isSettingsKey(keyCode, settings.getBoolean("map83", TvSettings.isTcl()))) return false;
        if (!TvSettings.open(context)) return false;
        settings.edit().putInt("gearCode", keyCode).putString("gearResult", "открыты настройки ТВ").apply();
        return true;
    }
    private static final int WALLPAPER = 10;
    private android.content.SharedPreferences prefs;
    private FrameLayout root;
    private LinearLayout content;
    private TextView weatherText, fxText;
    private final java.util.concurrent.ExecutorService network=java.util.concurrent.Executors.newFixedThreadPool(2);
    private final Set<String> inFlight=new HashSet<>();
    private final Map<String,Long> lastAttempt=new HashMap<>();
    private final Runnable widgetTick=new Runnable(){public void run(){updateScene();if(dashboard)refreshWidgets();handler.postDelayed(this,60_000);}};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<App> apps = new ArrayList<>();
    private boolean ready, external;
    private NoteServer noteServer;
    private AlertDialog phoneDialog;
    private int capturedGear=-1; private volatile int phoneGeneration;
    private boolean resumed;
    private boolean safeMode; private int activeScene; private AlertDialog remoteInputDialog,controlDialog; private EditText remoteInput; private long rssAttempt; private boolean rssBusy; private static final int PICK_APK=81,PICK_TREE=82;
    private App smartPendingApp; private VpnControl vpn; private TextView vpnTile; private boolean vpnPending,vpnBefore; private String vpnPendingClient=""; private static String vpnSessionClient=""; private static Set<android.net.Network> vpnSessionNetworks=Collections.emptySet(); private long vpnDeadline;
    private final Runnable vpnPoll=new Runnable(){public void run(){refreshVpn();if(vpnPending&&resumed)handler.postDelayed(this,450);}};
    private void refreshVpn(){if(vpn==null||!resumed)return;VpnControl.State state=vpn.state();String client=vpn.selected(prefs);if(!state.known||!state.networks.equals(vpnSessionNetworks)){vpnSessionClient="";vpnSessionNetworks=Collections.emptySet();}
        if(vpnPending&&state.known&&VpnPolicy.reached(vpnBefore,state.active())){vpnPending=false;if(quick && smartPendingApp==null && !routedLaunch)handler.post(this::finish);if(!vpnBefore&&state.active()){vpnSessionClient=vpnPendingClient;vpnSessionNetworks=new HashSet<>(state.networks);}else{vpnSessionClient="";vpnSessionNetworks=Collections.emptySet();}}
        if(vpnPending&&SystemClock.elapsedRealtime()>=vpnDeadline){vpnPending=false;smartPendingApp=null;toast("VPN не подтвердил изменение. Откройте клиент долгим OK.");}
        if(smartPendingApp!=null&&!vpnPending){App target=smartPendingApp;smartPendingApp=null;if(state.known&&state.active()&&client.equals(vpnSessionClient)&&state.networks.equals(vpnSessionNetworks)&&hasWindowFocus()){handler.post(()->{if(resumed&&hasWindowFocus()){VpnControl.State current=vpn.state();if(current.known&&current.active()&&vpn.selected(prefs).equals(vpnSessionClient)&&current.networks.equals(vpnSessionNetworks))launchDirect(target);}});}}
        if(vpnTile!=null){String title=vpnPending?"VPN · …":!state.known?"VPN · ?":state.active()?"VPN ● ВКЛ":"VPN ○ ВЫКЛ";vpnTile.setText(title);vpnTile.setTextColor(vpnPending||!state.known?0xffffbf80:state.active()?0xffa8f09b:Color.WHITE);vpnTile.setContentDescription(title+". "+(client.isEmpty()?"Выбрать клиент":VpnPolicy.label(client))+". Долгое OK: настройки VPN");}}
    private void vpnClick(){if(vpnPending)return;String client=vpn.selected(prefs);if(client.isEmpty()){vpnMenu();return;}VpnControl.State state=vpn.state();if(!state.known||!VpnPolicy.direct(client)){openVpnClient(client);return;}
        if(state.active()&&(!client.equals(vpnSessionClient)||!state.networks.equals(vpnSessionNetworks))){new AlertDialog.Builder(this).setTitle("VPN уже активен").setMessage("Android не подтвердил, что активный VPN принадлежит "+VpnPolicy.label(client)+". Откройте клиент, чтобы не переключить другой туннель случайно.").setPositiveButton("Открыть клиент",(d,n)->openVpnClient(client)).setNegativeButton("Отмена",null).show();return;}sendVpn(client,state.active());}
    private void sendVpn(String client,boolean before){
        String profile=prefs.getString(VpnPolicy.profileKey(client),"");
        if(VpnPolicy.requiresProfile(client)&&!VpnPolicy.validProfile(profile)){editVpnProfile(client);return;}
        if(VpnPolicy.WG.equals(client)&&checkSelfPermission(VpnPolicy.WG_PERMISSION)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("Управление WireGuard").setMessage("В WireGuard включите Allow remote control apps. Разрешите управление туннелями в Android, затем нажмите VPN ещё раз.").setPositiveButton("Разрешить",(d,n)->requestPermissions(new String[]{VpnPolicy.WG_PERMISSION},71)).setNeutralButton("Открыть WireGuard",(d,n)->openVpnClient(client)).setNegativeButton("Отмена",null).show();return;
        }
        // Clear pending state if dispatch fails. A broadcast being delivered is not proof of connectivity.
        vpnPending=true;vpnBefore=before;vpnPendingClient=client;vpnDeadline=SystemClock.elapsedRealtime()+15_000;
        if(!vpn.toggle(client,before,profile)){vpnPending=false;toast("Прямое управление недоступно в этой версии");openVpnClient(client);return;}
        handler.removeCallbacks(vpnPoll);vpnPoll.run();
    }
    private void editVpnProfile(String client){
        EditText e=new EditText(this);e.setSingleLine(true);e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});e.setText(prefs.getString(VpnPolicy.profileKey(client),""));
        String hint=VpnPolicy.WG.equals(client)?"Введите точное имя туннеля WireGuard. В настройках WireGuard разрешите внешнее управление.":VpnPolicy.CONNECT.equals(client)?"Введите Profile ID из окна редактирования профиля OpenVPN Connect.":"Введите точное имя импортированного профиля OpenVPN for Android.";
        new AlertDialog.Builder(this).setTitle(VpnPolicy.label(client)+" · профиль").setMessage(hint).setView(e).setPositiveButton("Сохранить",(d,n)->{String name=e.getText().toString().trim();if(VpnPolicy.validProfile(name)){prefs.edit().putString(VpnPolicy.profileKey(client),name).apply();vpnSessionClient="";vpnSessionNetworks=Collections.emptySet();toast("Профиль сохранён. Нажмите VPN.");}else toast("Введите корректное имя или ID");}).setNegativeButton("Отмена",null).show();
    }
    private void openVpnClient(String pkg){if(!vpn.open(pkg))openSettings(Settings.ACTION_VPN_SETTINGS);}
    private void vpnMenu(){List<String> clients=vpn.clients();String selected=vpn.selected(prefs);List<String> rows=new ArrayList<>();for(String p:clients)rows.add((p.equals(selected)?"✓ ":"")+VpnPolicy.label(p)+(VpnPolicy.direct(p)?" · управление":" · открытие"));rows.add("Настроить профиль / туннель");rows.add("Открыть выбранный клиент");rows.add("Системные настройки VPN");rows.add(prefs.getBoolean("vpnVisible",true)?"Скрыть тумблер":"Показать тумблер");new AlertDialog.Builder(this).setTitle("VPN · быстрый доступ").setItems(rows.toArray(new String[0]),(d,n)->{if(n<clients.size()){prefs.edit().putString("vpnClient",clients.get(n)).apply();refreshVpn();if(VpnPolicy.requiresProfile(clients.get(n))&&!VpnPolicy.validProfile(prefs.getString(VpnPolicy.profileKey(clients.get(n)),"")))editVpnProfile(clients.get(n));}else if(n==clients.size()){if(VpnPolicy.requiresProfile(selected))editVpnProfile(selected);else toast("Для этого клиента профиль выбирается в самом VPN");}else if(n==clients.size()+1){if(selected.isEmpty())toast("Установите VPN-клиент");else openVpnClient(selected);}else if(n==clients.size()+2)openSettings(Settings.ACTION_VPN_SETTINGS);else{prefs.edit().putBoolean("vpnVisible",!prefs.getBoolean("vpnVisible",true)).apply();render();}}).setNegativeButton("Закрыть",null).show();}

    private final java.util.concurrent.ExecutorService disk=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService catalogWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final long launchStart=SystemClock.uptimeMillis();
    private long firstDrawMs,scanMs; private boolean scanning,packageDirty=true,registered; private int catalogGeneration;
    private LinearLayout widgetArea; private final Map<String,TextView> widgetBodies=new HashMap<>();
    private final BroadcastReceiver packageChanges=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){packageDirty=true;catalogGeneration++;if(resumed)scanApps();}};
    private boolean adaptiveSlow;private int frames,slowFrames,windowFrames,windowSlow;private long frameSum;
    private final Window.OnFrameMetricsAvailableListener frameListener=(w,m,dropped)->{if(!resumed||isDestroyed())return;long ns=m.getMetric(FrameMetrics.TOTAL_DURATION);if(ns<=0)return;frames++;frameSum+=ns;if(ns>50_000_000L)slowFrames++;if(prefs.getInt("performance",3)==3&&!adaptiveSlow&&performance()==1){windowFrames++;if(ns>50_000_000L)windowSlow++;if(windowFrames>=24){boolean slow=windowSlow>=8;windowFrames=windowSlow=0;if(slow){adaptiveSlow=true;handler.post(()->{if(resumed&&!isDestroyed()&&prefs.getInt("performance",3)==3)render();});}}}};
    private int performance(){android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);if(safeMode||activeScene==3)return 0;return RuntimePolicy.profile(prefs.getInt("performance",3),am.isLowRamDevice(),am.getMemoryClass(),adaptiveSlow);}

    private boolean turbo(){return performance()==0;}
    private boolean widgetsOff(){return turbo()||SmartPolicy.minimal(activeScene)||prefs.getInt("mode",0)==1;}
    private boolean isInside(View v,View group){while(v!=null){if(v==group)return true;android.view.ViewParent p=v.getParent();v=p instanceof View?(View)p:null;}return false;}
    private void refreshWidgetArea(){if(widgetArea==null)return;View focus=root.findFocus();String tag=focus!=null&&focus.getTag() instanceof String?(String)focus.getTag():"";boolean restore=focus!=null&&isInside(focus,widgetArea);widgetArea.removeAllViews();LinearLayout old=content;content=widgetArea;addWidgets();content=old;if(restore){View v=root.findViewWithTag(tag);if(v!=null)v.requestFocus();}refreshWidgets();}
    private String folderOf(App a){return prefs.getString("folder:"+a.key,"");}
    private void sortApps(){List<String> order=order("appOrder");int sort=prefs.getInt("sortApps",0);apps.sort((a,b)->{int cmp=0;if(sort==0){int x=order.indexOf(a.key),y=order.indexOf(b.key);cmp=Integer.compare(x<0?Integer.MAX_VALUE:x,y<0?Integer.MAX_VALUE:y);}else if(sort==2)cmp=Integer.compare(prefs.getInt("use:"+b.key,0),prefs.getInt("use:"+a.key,0));return cmp!=0?cmp:a.label.compareToIgnoreCase(b.label);});}
    private void assignFolder(App a){EditText e=new EditText(this);e.setSingleLine(true);e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});e.setText(folderOf(a));new AlertDialog.Builder(this).setTitle("Папка · "+a.label).setMessage("Введите имя папки. Пустое имя убирает приложение из папки.").setView(e).setPositiveButton("Сохранить",(d,n)->{prefs.edit().putString("folder:"+a.key,e.getText().toString().trim()).apply();}).setNegativeButton("Отмена",null).show();}

    private int accent, cardColor;
    private static class App {
        final String key,label; final long stamp; final ResolveInfo info;
        App(String key,String label,long stamp,ResolveInfo info){this.key=key;this.label=label;this.stamp=stamp;this.info=info;}
        ComponentName component(){return ComponentName.unflattenFromString(key);}

    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs=getSharedPreferences("unvrsl_tv",MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        int failures=prefs.getInt("startupPending",0);safeMode=prefs.getBoolean("safeMode",false)||failures>=2;prefs.edit().putBoolean("safeMode",safeMode).putInt("startupPending",Math.min(3,failures+1)).apply();activeScene=sceneNow();
        String route = getIntent().getStringExtra(PAGE);
        dashboard = DASHBOARD.equals(route);
        quick = VPN.equals(route) || VPN_TOGGLE.equals(route) || getIntent().hasExtra(PACKAGE)
                || WIFI.equals(route) || BLUETOOTH.equals(route) || TV_SETTINGS.equals(route);
        vpn=new VpnControl(this,handler,this::refreshVpn);
        boolean needsCatalog = APPS.equals(route) || PHONE.equals(route) || DIAGNOSTICS.equals(route);
        if (needsCatalog) restoreCatalog();
        render();
        ready=true;
        if (!needsCatalog) { packageDirty=false; return; }
        IntentFilter f=new IntentFilter();for(String action:new String[]{Intent.ACTION_PACKAGE_ADDED,Intent.ACTION_PACKAGE_REMOVED,Intent.ACTION_PACKAGE_CHANGED,Intent.ACTION_PACKAGE_REPLACED})f.addAction(action);f.addDataScheme("package");if(Build.VERSION.SDK_INT>=33)registerReceiver(packageChanges,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(packageChanges,f);registered=true;getWindow().addOnFrameMetricsAvailableListener(frameListener,handler);root.getViewTreeObserver().addOnDrawListener(new ViewTreeObserver.OnDrawListener(){public void onDraw(){if(firstDrawMs==0){firstDrawMs=SystemClock.uptimeMillis()-launchStart;handler.postDelayed(()->{if(!isDestroyed())prefs.edit().putInt("startupPending",0).apply();},5000);}}});scanApps();
    }
    @Override protected void onResume() { super.onResume(); resumed=true; vpn.start();handler.removeCallbacks(vpnPoll);vpnPoll.run();   handler.removeCallbacks(widgetTick);if(dashboard)widgetTick.run(); if(ready && external){external=false;sortApps();}if(packageDirty)scanApps(); }
    @Override protected void onPause() { resumed=false; smartPendingApp=null; prefs.edit().putInt("startupPending",0).apply(); vpn.stop();handler.removeCallbacks(vpnPoll); handler.removeCallbacks(widgetTick); stopPhone(); super.onPause(); }
    @Override protected void onDestroy() { handler.removeCallbacks(widgetTick);handler.removeCallbacks(vpnPoll);vpn.stop();if(registered)getWindow().removeOnFrameMetricsAvailableListener(frameListener);network.shutdownNow();disk.shutdownNow();catalogWorker.shutdownNow();if(registered)unregisterReceiver(packageChanges); stopPhone(); super.onDestroy(); }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private Set<String> getSet(String key){return new HashSet<>(prefs.getStringSet(key,Collections.emptySet()));}
    private void toggle(String key,String value){Set<String> s=getSet(key); if(!s.add(value))s.remove(value);prefs.edit().putStringSet(key,s).apply();}
    private void restoreCatalog(){try{org.json.JSONArray ar=new org.json.JSONArray(prefs.getString("catalog","[]"));for(int i=0;i<ar.length();i++){org.json.JSONObject j=ar.getJSONObject(i);String k=j.getString("key");if(ComponentName.unflattenFromString(k)!=null)apps.add(new App(k,j.getString("label"),j.optLong("stamp"),null));}sortApps();}catch(Exception ignored){apps.clear();}}
    private void scanApps(){if(scanning||catalogWorker.isShutdown())return;scanning=true;int generation=catalogGeneration;catalogWorker.execute(()->{long start=SystemClock.uptimeMillis();PackageManager pm=getPackageManager();LinkedHashMap<String,App> found=new LinkedHashMap<>();try{for(String cat:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER})for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat),0)){if(r.activityInfo==null||r.activityInfo.packageName.equals(getPackageName())||found.containsKey(r.activityInfo.packageName))continue;long stamp=0;try{stamp=pm.getPackageInfo(r.activityInfo.packageName,0).lastUpdateTime;}catch(Exception ignored){}App a=new App(r.activityInfo.packageName+"/"+r.activityInfo.name,r.loadLabel(pm).toString(),stamp,r);found.put(r.activityInfo.packageName,a);}org.json.JSONArray ar=new org.json.JSONArray();for(App a:found.values())ar.put(new org.json.JSONObject().put("key",a.key).put("label",a.label).put("stamp",a.stamp));String raw=ar.toString();handler.post(()->{if(isDestroyed())return;scanning=false;scanMs=SystemClock.uptimeMillis()-start;apps.clear();apps.addAll(found.values());sortApps();prefs.edit().putString("catalog",raw).apply();packageDirty=generation!=catalogGeneration;if(packageDirty&&resumed)scanApps();});}catch(Exception e){handler.post(()->{scanning=false;packageDirty=true;});}});}
    private GradientDrawable rounded(int c, int radius){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(radius));return d;}
    private StateListDrawable focusBg(int color){
        GradientDrawable yes=rounded(color,13);yes.setStroke(dp(3),accent);
        StateListDrawable d=new StateListDrawable();d.addState(new int[]{android.R.attr.state_focused},yes);d.addState(new int[]{},rounded(color,13));return d;
    }
    private TextView text(String value, int sp, int color, boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void addSpace(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(l.getOrientation()==LinearLayout.HORIZONTAL?dp(n):1,l.getOrientation()==LinearLayout.VERTICAL?dp(n):1));}
    private TextView button(String title,Runnable run){TextView b=text(title,15,Color.WHITE,true);b.setGravity(Gravity.CENTER);b.setPadding(dp(16),dp(10),dp(16),dp(10));b.setBackground(focusBg(cardColor));b.setFocusable(true);b.setClickable(true);b.setOnClickListener(v->run.run());return b;}
    private List<String> order(String key){String raw=prefs.getString(key,"");return raw.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(raw.split("\n")));}
    private void saveOrder(String key,List<String> items){prefs.edit().putString(key,android.text.TextUtils.join("\n",items)).apply();}
    private void moveApp(App a,int shift){ArrayList<String> keys=new ArrayList<>();for(App b:apps)keys.add(b.key);int i=keys.indexOf(a.key),j=i+shift;if(i>=0&&j>=0&&j<keys.size()){Collections.swap(keys,i,j);saveOrder("appOrder",keys);prefs.edit().putInt("sortApps",0).apply();sortApps();}else toast("Уже на краю списка");}
    private void render(){
        accent=0xffd5ecff;
        cardColor=0x6637475a;
        root=new FrameLayout(this);
        root.setBackgroundColor(0x43030a14);
        ScrollView scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundResource(com.glasshome.tv.R.drawable.panel);
        FrameLayout.LayoutParams frame=new FrameLayout.LayoutParams(
                Math.min(dp(dashboard?670:340),getResources().getDisplayMetrics().widthPixels-dp(64)),
                -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        frame.setMargins(0,dp(28),0,dp(28));
        root.addView(scroll,frame);
        content=vertical();
        content.setPadding(dp(22),dp(18),dp(22),dp(18));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        content.addView(text(dashboard?"Виджеты":"UNVRSL TV",20,Color.WHITE,true));
        addSpace(content,12);
        if(dashboard){
            widgetArea=vertical();
            content.addView(widgetArea);
            LinearLayout parent=content;
            content=widgetArea;
            addWidgets();
            content=parent;
            content.addView(button("Настроить виджеты",this::layoutMenu));
        } else {
            vpnTile=button("VPN",this::vpnClick);
            vpnTile.setOnLongClickListener(v->{vpnMenu();return true;});
            content.addView(vpnTile);
            if(!quick){
                addSpace(content,6);
                content.addView(button("Центр управления",this::controlCenter));
                addSpace(content,6);
                content.addView(button("Настройки ТВ",this::openTvSettings));
            }
        }
        addSpace(content,6);
        TextView back=button("На главный экран",this::finish);
        content.addView(back);
        setContentView(root);
        back.requestFocus();
        if(resumed){if(dashboard)refreshWidgets();refreshVpn();}
    }
    private void launch(App a){if(getSet("smartVpnApps").contains(a.key)){smartLaunch(a);return;}launchDirect(a);}
    private void launchDirect(App a){try{external=true;Intent i=new Intent(Intent.ACTION_MAIN);i.setComponent(a.component());i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);recordAppLaunch(this,a.key);if(routedLaunch)finish();}catch(Exception e){external=false;toast("Не удалось открыть приложение");}}
    private void appMenu(App a){String[] choices={getSet("favorites").contains(a.key)?"Убрать из избранного":"В избранное",getSet("hidden").contains(a.key)?"Показать":"Скрыть", "Открыть", "Сведения о приложении", "Переместить левее", "Переместить правее", "Назначить папку",getSet("smartVpnApps").contains(a.key)?"Убрать Smart VPN":"Требовать VPN перед запуском"};new AlertDialog.Builder(this).setTitle(a.label).setItems(choices,(d,n)->{switch(n){case 0:toggle("favorites",a.key);break;case 1:toggle("hidden",a.key);break;case 2:launch(a);break;case 3:try{external=true;startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.component().getPackageName())));}catch(Exception e){external=false;toast("Недоступно");}break;case 4:moveApp(a,-1);break;case 5:moveApp(a,1);break;case 6:assignFolder(a);break;case 7:toggle("smartVpnApps",a.key);toast("Правило Smart VPN сохранено");break;}}).show();}
    private void manageApps(){String[] names=new String[apps.size()];Set<String> hidden=getSet("hidden"), fav=getSet("favorites");for(int i=0;i<apps.size();i++){App a=apps.get(i);names[i]=(hidden.contains(a.key)?"[скрыто] ":fav.contains(a.key)?"★ ":"")+a.label;}new AlertDialog.Builder(this).setTitle("Управление приложениями").setItems(names,(d,n)->appMenu(apps.get(n))).setNegativeButton("Закрыть",null).show();}
    private void showSettings(){
        String[] names={"Главный экран Android","Заставка","Кнопки пульта","Сеть","RSS",
                "Календарь и задачи","Обновления","Безопасный режим","Штатный лаунчер"};
        Runnable[] actions={()->openSettings(Settings.ACTION_HOME_SETTINGS),
                ()->openSettings(Settings.ACTION_DREAM_SETTINGS),this::remoteOptions,
                this::networkMenu,this::rssMenu,this::localMenu,this::updateMenu,this::safeMenu,this::stockHome};
        new AlertDialog.Builder(this).setTitle("Система · UNVRSL TV")
                .setItems(names,(dialog,index)->actions[index].run()).setNegativeButton("Закрыть",null).show();
    }
    private void widgets(){String[] labels={"Часы и дата","Заметка","Недавние приложения","Погода","Курсы валют","Календарь","Список дел","Обратный отсчёт","Мировые часы","RSS","Сеть","Система"};String[] keys={"clockVisible","notesVisible","recentVisible","weatherVisible","fxVisible","calendarVisible","tasksVisible","countdownVisible","worldVisible","rssVisible","networkVisible","systemVisible"};boolean[] checked=new boolean[keys.length];for(int i=0;i<keys.length;i++)checked[i]=prefs.getBoolean(keys[i],i<3||i==4);new AlertDialog.Builder(this).setTitle("Виджеты").setMultiChoiceItems(labels,checked,(d,n,on)->checked[n]=on).setPositiveButton("Сохранить",(d,n)->{SharedPreferences.Editor e=prefs.edit();for(int i=0;i<keys.length;i++)e.putBoolean(keys[i],checked[i]);e.apply();render();}).setNegativeButton("Отмена",null).show();}
    private Map<String,String> dashboardState(){Map<String,String> m=new LinkedHashMap<>();for(Map.Entry<String,?> e:prefs.getAll().entrySet()){Object v=e.getValue();if(v instanceof Boolean)m.put(e.getKey(),(Boolean)v?"1":"0");else if(v instanceof String||v instanceof Integer)m.put(e.getKey(),String.valueOf(v));}m.put("order",prefs.getString("dash_order",""));if(!prefs.contains("note0")){String old=prefs.getString("note","");for(int i=0;i<4;i++){int start=Math.min(i*500,old.length()),end=Math.min(start+500,old.length());m.put("note"+i,old.substring(start,end));}}if(!prefs.contains("task0")){String[] old=prefs.getString("tasks","").split("\\n");for(int i=0;i<Math.min(8,old.length);i++)m.put("task"+i,old[i].substring(0,Math.min(160,old[i].length())));}return m;}
    private void saveDashboard(Map<String,String> m){boolean structure=!prefs.contains("dash_order");Map<String,String> previous=dashboardState();for(String k:m.keySet())if(k.matches("theme|accent|dim|tile|mode|performance|iconStyle|widgetsFirst|clockVisible|recentVisible")&&!Objects.equals(m.get(k),previous.get(k)))structure=true;final boolean rebuild=structure;SharedPreferences.Editor e=prefs.edit();for(Map.Entry<String,String> x:m.entrySet()){String k=x.getKey(),v=x.getValue();if(k.equals("order"))e.putString("dash_order",v);else if(k.endsWith("Visible")||k.endsWith("Wide")||k.startsWith("done")||k.equals("widgetsFirst"))e.putBoolean(k,v.equals("1"));else if(k.matches("color[0-3]|theme|accent|dim|tile|mode|performance|iconStyle"))e.putInt(k,Integer.parseInt(v));else e.putString(k,v);}if(!Objects.equals(m.get("rssUrl"),previous.get("rssUrl"))&&m.containsKey("rssUrl"))e.remove("rssData").remove("rssTime").remove("rssError");if(!e.commit())throw new IllegalStateException("Save failed");handler.post(()->{if(resumed&&!isDestroyed()){if(m.containsKey("rssUrl")&&!Objects.equals(m.get("rssUrl"),previous.get("rssUrl")))rssAttempt=0;if(rebuild){sortApps();render();}else refreshWidgetArea();}});}
    private void addWidgets(){weatherText=null;fxText=null;widgetBodies.clear();if(widgetsOff())return;Map<String,String> m=dashboardState();LinearLayout original=content;LinearLayout pair=null;boolean structured=prefs.contains("dash_order");for(String k:Dashboard.order(m)){if(!prefs.getBoolean(k+"Visible",k.equals("notes")||k.equals("fx")))continue;boolean wide=!structured||prefs.getBoolean(k+"Wide",false);if(wide){pair=null;content=original;}else{if(pair==null){pair=horizontal();pair.setGravity(Gravity.TOP);original.addView(pair,new LinearLayout.LayoutParams(-1,-2));}LinearLayout slot=vertical();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),0,dp(3),0);pair.addView(slot,lp);content=slot;if(pair.getChildCount()==2)pair=null;}
        switch(k){case "notes":{StringBuilder v=new StringBuilder();for(int i=0;i<4;i++){String n=Dashboard.value(m,"note"+i,"");if(!n.isEmpty())v.append(n).append("\n");}widgetCard("ЗАМЕТКИ",v.length()==0?"Добавить с телефона":v.toString().trim(),this::phoneNotes);break;}case "weather":weatherText=widgetCard("ПОГОДА · "+WidgetData.city(prefs),WidgetData.cached(prefs,"weather"),this::chooseCity);break;case "fx":fxText=widgetCard("КУРСЫ ВАЛЮТ · справочные",WidgetData.cached(prefs,"fx"),this::choosePairs);break;case "calendar":{StringBuilder v=new StringBuilder(new SimpleDateFormat("EEEE, d MMMM yyyy",new Locale("ru","RU")).format(new Date()));TreeMap<String,List<String>> events=new TreeMap<>();for(int i=0;i<6;i++){String date=Dashboard.value(m,"date"+i,""),event=Dashboard.value(m,"event"+i,"");if(!date.isEmpty()&&!event.isEmpty())events.computeIfAbsent(date,x->new ArrayList<>()).add(event);}for(Map.Entry<String,List<String>> event:events.entrySet())for(String title:event.getValue())v.append("\n").append(event.getKey()).append(" · ").append(title);if(events.isEmpty())v.append("\n").append(prefs.getString("events","Добавить события"));widgetCard("КАЛЕНДАРЬ",v.toString(),this::phoneNotes);break;}case "tasks":{StringBuilder v=new StringBuilder();for(int i=0;i<8;i++){String t=Dashboard.value(m,"task"+i,"");if(!t.isEmpty())v.append(Dashboard.on(m,"done"+i,false)?"✓ ":"○ ").append(t).append("\n");}widgetCard("СПИСОК ДЕЛ",v.length()==0?"Добавить дела":v.toString().trim(),this::taskMenu);break;}case "countdown":{String d=Dashboard.value(m,"countDate",""),v="Выберите дату с телефона";try{long n=java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(),java.time.LocalDate.parse(d));v=Dashboard.value(m,"countTitle","")+"\n"+(n<0?"Дата прошла":n+" дн.");}catch(Exception ignored){}widgetCard("ОБРАТНЫЙ ОТСЧЁТ",v,this::phoneNotes);break;}case "rss":widgetCard("RSS · НОВОСТИ",WidgetData.cached(prefs,"rss"),this::rssMenu);break;case "network":widgetCard("СЕТЬ",SmartData.network(this),this::networkMenu);break;case "system":widgetCard("СИСТЕМА",SmartData.system(this),this::diagnostics);break;case "world":{StringBuilder v=new StringBuilder();for(int i=0;i<3;i++){String zone=Dashboard.value(m,"zone"+i,"");if(!zone.isEmpty())try{v.append(zone).append("  ").append(java.time.ZonedDateTime.now(java.time.ZoneId.of(zone)).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))).append("\n");}catch(Exception ignored){}}widgetCard("МИРОВЫЕ ЧАСЫ",v.length()==0?"Выберите часовые пояса":v.toString().trim(),this::phoneNotes);break;}}
    }content=original;}
    private void taskMenu(){Map<String,String> m=dashboardState();ArrayList<String> labels=new ArrayList<>();ArrayList<Integer> ids=new ArrayList<>();for(int i=0;i<8;i++){String t=Dashboard.value(m,"task"+i,"");if(!t.isEmpty()){labels.add(t);ids.add(i);}}if(ids.isEmpty()){phoneNotes();return;}boolean[] checked=new boolean[ids.size()];for(int i=0;i<ids.size();i++)checked[i]=Dashboard.on(m,"done"+ids.get(i),false);new AlertDialog.Builder(this).setTitle("Список дел").setMultiChoiceItems(labels.toArray(new String[0]),checked,(d,n,c)->checked[n]=c).setPositiveButton("Сохранить",(d,n)->{SharedPreferences.Editor e=prefs.edit();for(int i=0;i<ids.size();i++)e.putBoolean("done"+ids.get(i),checked[i]);e.apply();refreshWidgetArea();}).setNeutralButton("С телефона",(d,n)->phoneNotes()).setNegativeButton("Отмена",null).show();}
    private TextView widgetCard(String title,String value,Runnable open){addSpace(content,12);LinearLayout card=vertical();card.setPadding(dp(16),dp(10),dp(16),dp(10));card.setBackground(focusBg(cardColor));card.setFocusable(true);card.setClickable(true);card.setOnClickListener(v->open.run());card.setTag(title);card.addView(text(title,14,accent,true));TextView t=text(value,16,Color.WHITE,false);widgetBodies.put(title,t);t.setMaxLines(10);card.addView(t);content.addView(card,new LinearLayout.LayoutParams(-1,-2));return t;}
    private void refreshWidgets(){if(!resumed||network.isShutdown()||widgetsOff())return;if(prefs.getBoolean("weatherVisible",false))refresh("weather",WidgetData.WEATHER_TTL);if(prefs.getBoolean("fxVisible",true))refresh("fx",WidgetData.FX_TTL);if(prefs.getBoolean("rssVisible",false))refreshRss(false);TextView net=widgetBodies.get("СЕТЬ"),sys=widgetBodies.get("СИСТЕМА");if(net!=null)net.setText(SmartData.network(this));if(sys!=null)sys.setText(SmartData.system(this));}
    private void refresh(String key,long ttl){long now=System.currentTimeMillis();if(inFlight.contains(key)||now-prefs.getLong(key+"Time",0)<ttl||now-lastAttempt.getOrDefault(key,0L)<5*60_000L)return;
        final boolean weather=key.equals("weather");final String config=weather?WidgetData.city(prefs)+"/"+prefs.getString("lat","52.2864")+"/"+prefs.getString("lon","104.2807"):WidgetData.pairs(prefs);final String lat=prefs.getString("lat","52.2864"),lon=prefs.getString("lon","104.2807");inFlight.add(key);lastAttempt.put(key,now);
        network.execute(()->{String data=null;try{data=weather?WidgetData.weather(Double.parseDouble(lat),Double.parseDouble(lon)):WidgetData.fx(config);}catch(Exception ignored){}final String value=data;handler.post(()->{inFlight.remove(key);if(isDestroyed())return;String current=weather?WidgetData.city(prefs)+"/"+prefs.getString("lat","52.2864")+"/"+prefs.getString("lon","104.2807"):WidgetData.pairs(prefs);if(!config.equals(current)){lastAttempt.remove(key);refreshWidgets();return;}SharedPreferences.Editor e=prefs.edit();if(value!=null)e.putString(key+"Data",value).putLong(key+"Time",System.currentTimeMillis()).remove(key+"Error");else e.putString(key+"Error","Нет сети или данных");e.apply();TextView t=weather?weatherText:fxText;if(t!=null)t.setText(WidgetData.cached(prefs,key));});});
    }
    private void clearCache(String key,SharedPreferences.Editor e){e.remove(key+"Data").remove(key+"Time").remove(key+"Error");lastAttempt.remove(key);}
    private void chooseCity(){EditText input=new EditText(this);input.setSingleLine(true);input.setText(WidgetData.city(prefs));new AlertDialog.Builder(this).setTitle("Город для погоды").setView(input).setNegativeButton("Отмена",null).setPositiveButton("Найти",(d,n)->{String q=input.getText().toString().trim();if(q.length()<2||q.length()>100){toast("Введите название города");return;}toast("Поиск города");network.execute(()->{try{org.json.JSONArray a=WidgetData.cities(q);if(a==null||a.length()==0)throw new IOException();String[] labels=new String[a.length()];for(int i=0;i<a.length();i++){org.json.JSONObject j=a.getJSONObject(i);labels[i]=j.getString("name")+", "+j.optString("admin1")+", "+j.optString("country");}handler.post(()->{if(!resumed||isDestroyed())return;new AlertDialog.Builder(this).setTitle("Выберите город").setItems(labels,(x,y)->{try{org.json.JSONObject j=a.getJSONObject(y);SharedPreferences.Editor e=prefs.edit().putString("weatherCity",labels[y]).putString("lat",String.valueOf(j.getDouble("latitude"))).putString("lon",String.valueOf(j.getDouble("longitude"))).putBoolean("weatherVisible",true);clearCache("weather",e);e.apply();render();}catch(Exception ex){toast("Ошибка города");}}).setNegativeButton("Отмена",null).show();});}catch(Exception ex){handler.post(()->{if(resumed)toast("Город не найден или нет сети");});}});}).show();}
    private void choosePairs(){EditText input=new EditText(this);input.setText(WidgetData.pairs(prefs));new AlertDialog.Builder(this).setTitle("До 6 валютных пар через запятую").setView(input).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,n)->{try{String pairs=WidgetData.normalizePairs(input.getText().toString());SharedPreferences.Editor e=prefs.edit().putString("fxPairs",pairs).putBoolean("fxVisible",true);clearCache("fx",e);e.apply();render();}catch(IllegalArgumentException ex){toast("Пример: USD/RUB, EUR/RUB, CNY/RUB");}}).show();}
    private void localMenu(){new AlertDialog.Builder(this).setTitle("Локальные данные").setItems(new String[]{"События","Список дел","Редактировать с телефона"},(d,n)->{if(n==0)editLocal("events","События");else if(n==1)editLocal("tasks","Список дел");else phoneNotes();}).show();}
    private void editLocal(String key,String title){EditText input=new EditText(this);input.setText(prefs.getString(key,""));input.setMinLines(3);input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});new AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,n)->{prefs.edit().putString(key,input.getText().toString()).putBoolean(key.equals("events")?"calendarVisible":"tasksVisible",true).apply();render();}).show();}
    private void quickSettings(){String[] labels={"Все настройки ТВ","Изображение и экран","Звук","Wi-Fi","Bluetooth","Приложения","Специальные возможности"};String[] actions={Settings.ACTION_SETTINGS,Settings.ACTION_DISPLAY_SETTINGS,Settings.ACTION_SOUND_SETTINGS,Settings.ACTION_WIFI_SETTINGS,Settings.ACTION_BLUETOOTH_SETTINGS,Settings.ACTION_APPLICATION_SETTINGS,Settings.ACTION_ACCESSIBILITY_SETTINGS};new AlertDialog.Builder(this).setTitle("Системные настройки").setItems(labels,(d,n)->{if(n==0)openTvSettings();else openSettings(actions[n]);}).setNegativeButton("Закрыть",null).show();}
    private boolean tryTvSettings(){external=true;boolean opened=TvSettings.open(this);prefs.edit().putString("gearResult",opened?"Android принял запрос открытия":"Не удалось открыть").apply();if(!opened)external=false;return opened;}
    private void openTvSettings(){if(!tryTvSettings())toast("Штатные настройки недоступны на этой прошивке");}
    private void stockHome(){String[] packages={"com.google.android.apps.tv.launcherx","com.google.android.tvlauncher","com.tcl.tvlauncher"};for(String pkg:packages){if(TvSettings.start(this,new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(pkg)))return;Intent i=getPackageManager().getLeanbackLaunchIntentForPackage(pkg);if(i!=null&&TvSettings.start(this,i))return;}openSettings(Settings.ACTION_HOME_SETTINGS);}
    private void remoteOptions(){String[] labels={"Обрабатывать код 83 (TCL)","Перехват шестерёнки в других приложениях"};boolean[] checked={prefs.getBoolean("map83",TvSettings.isTcl()),prefs.getBoolean("globalGear",false)};new AlertDialog.Builder(this).setTitle("Кнопка настроек пульта").setMultiChoiceItems(labels,checked,(d,n,on)->checked[n]=on).setNeutralButton("Проверить код",(d,n)->keyTest()).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,n)->{prefs.edit().putBoolean("map83",checked[0]).putBoolean("globalGear",checked[1]).apply();if(checked[1])new AlertDialog.Builder(this).setTitle("Разрешение Android").setMessage("Включите UNVRSL TV – кнопка настроек в специальных возможностях. Сервис обрабатывает только два выбранных кода; не читает экран и не сохраняет нажатия. Если системная кнопка работает, разрешение не требуется.").setPositiveButton("Открыть",(a,b)->openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)).setNegativeButton("Позже",null).show();}).show();}
    private void keyTest(){TextView t=text("Нажмите шестерёнку на пульте. Если ОС забирает событие, код может не отобразиться.",18,Color.WHITE,false);t.setPadding(dp(20),dp(15),dp(20),dp(15));AlertDialog d=new AlertDialog.Builder(this).setTitle("Диагностика пульта").setView(t).setPositiveButton("Закрыть",null).create();d.setOnKeyListener((dialog,key,event)->{if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT)return false;if(event.getAction()==KeyEvent.ACTION_DOWN){prefs.edit().putInt("gearCode",key).apply();t.setText("Код: "+key+" · "+KeyEvent.keyCodeToString(key)+"\nScan: "+event.getScanCode());}return true;});d.show();}
    @Override public boolean dispatchKeyEvent(KeyEvent event){int key=event.getKeyCode();if(event.getAction()==KeyEvent.ACTION_UP&&capturedGear==key){capturedGear=-1;return true;}if(event.getAction()==KeyEvent.ACTION_DOWN&&TvSettings.isSettingsKey(key,prefs.getBoolean("map83",TvSettings.isTcl()))){if(event.getRepeatCount()==0){prefs.edit().putInt("gearCode",key).apply();if(!tryTvSettings())return super.dispatchKeyEvent(event);capturedGear=key;}return capturedGear==key||super.dispatchKeyEvent(event);}return super.dispatchKeyEvent(event);}
    private void stopPhone(){phoneGeneration++;if(noteServer!=null){noteServer.close();noteServer=null;}if(phoneDialog!=null){AlertDialog d=phoneDialog;phoneDialog=null;d.dismiss();}}
    private void phoneNotes(){if(noteServer!=null){new AlertDialog.Builder(this).setTitle("Телефон подключён / ожидает PIN").setMessage("Сессия действует до 15 минут. Можно отключить её или создать новую.").setPositiveButton("Отключить",(d,n)->stopPhone()).setNeutralButton("Новая сессия",(d,n)->{stopPhone();startPhone();}).setNegativeButton("Закрыть",null).show();return;}startPhone();}
    private void startPhone(){if(safeMode){toast("Выйдите из безопасного режима для подключения телефона");return;}stopPhone();int generation=phoneGeneration;new Thread(()->{try{java.net.InetAddress ip=NoteServer.lanAddress();if(ip==null)throw new IOException("No LAN");NoteServer session=new NoteServer(ip,this::dashboardState,this::saveDashboard,this::savePhoneWallpaper,(cmd,value)->handler.post(()->{if(generation==phoneGeneration&&resumed)remoteCommand(cmd,value);}),apkStaging(),file->{if(generation!=phoneGeneration)throw new IllegalStateException();receivePhoneApk(file);});runOnUiThread(()->{if(generation!=phoneGeneration||!resumed||isFinishing()||isDestroyed()){session.close();return;}noteServer=session;AlertDialog dialog=new AlertDialog.Builder(this).setTitle("UNVRSL TV Remote").setView(pairingView(session.url(),session.pin())).setPositiveButton("Продолжить на ТВ",(d,n)->{phoneDialog=null;}).setNegativeButton("Отключить",(d,n)->stopPhone()).create();phoneDialog=dialog;dialog.setOnDismissListener(d->{if(phoneDialog==dialog)stopPhone();});dialog.show();handler.postDelayed(()->{if(noteServer==session)stopPhone();},15*60*1000L);});}catch(Exception e){runOnUiThread(()->{if(generation==phoneGeneration&&resumed)toast("Не удалось открыть панель. Проверьте сеть.");});}},"dashboard-start").start();}
    private View pairingView(String url,String pin){LinearLayout panel=vertical();panel.setGravity(Gravity.CENTER_HORIZONTAL);panel.setPadding(dp(20),dp(10),dp(20),dp(12));try{com.google.zxing.common.BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(url,com.google.zxing.BarcodeFormat.QR_CODE,320,320);int[] pixels=new int[320*320];for(int y=0;y<320;y++)for(int x=0;x<320;x++)pixels[y*320+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;ImageView image=new ImageView(this);image.setImageBitmap(Bitmap.createBitmap(pixels,320,320,Bitmap.Config.ARGB_8888));image.setScaleType(ImageView.ScaleType.FIT_CENTER);panel.addView(image,new LinearLayout.LayoutParams(dp(190),dp(190)));}catch(Exception ignored){}TextView t=text("Отсканируйте камерой телефона или откройте ссылку:\n"+url+"\nPIN: "+pin+"\n15 минут · одна домашняя сеть · HTTP без шифрования",14,Color.WHITE,false);t.setGravity(Gravity.CENTER);panel.addView(t);return panel;}
    private void savePhoneWallpaper(byte[] data){try{BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,o);if(o.outWidth<=0||o.outHeight<=0||o.outWidth>20000||o.outHeight>20000)throw new IOException();int sample=1;while(o.outWidth/sample>1920||o.outHeight/sample>1080)sample*=2;o.inSampleSize=sample;o.inJustDecodeBounds=false;Bitmap b=BitmapFactory.decodeByteArray(data,0,data.length,o);if(b==null)throw new IOException();synchronized(this){File temp=File.createTempFile("wallpaper-",".jpg",getFilesDir());try{try(FileOutputStream out=new FileOutputStream(temp)){if(!b.compress(Bitmap.CompressFormat.JPEG,88,out))throw new IOException();}if(!temp.renameTo(new File(getFilesDir(),"wallpaper.jpg")))throw new IOException();if(!prefs.edit().putInt("theme",4).commit())throw new IOException();}finally{temp.delete();}}handler.post(()->{if(!isDestroyed()){b.recycle();if(resumed)render();}});}catch(Exception e){throw new IllegalArgumentException("Invalid wallpaper",e);}}
    private void choose(String title,String[] names,String key,int fallback){new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names,prefs.getInt(key,fallback),(d,n)->{prefs.edit().putInt(key,n).apply();d.dismiss();if(key.equals("performance")){adaptiveSlow=false;windowFrames=windowSlow=0;}if(key.equals("sortApps")){sortApps();}else render();}).setNegativeButton("Отмена",null).show();}
    private void chooseDim(){String[] labels={"0%","20%","40%","60%","80%"};int[] values={0,51,102,153,204};new AlertDialog.Builder(this).setTitle("Затемнение").setSingleChoiceItems(labels,Math.min(4,Math.round(prefs.getInt("dim",0)/51f)),(d,n)->{prefs.edit().putInt("dim",values[n]).apply();d.dismiss();render();}).setNegativeButton("Отмена",null).show();}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==PICK_APK&&result==RESULT_OK&&data!=null&&data.getData()!=null){importApk(data.getData());return;}if(request==PICK_TREE&&result==RESULT_OK&&data!=null&&data.getData()!=null){browseTree(data.getData(),android.provider.DocumentsContract.getTreeDocumentId(data.getData()));return;}if((request==EXPORT_BACKUP||request==IMPORT_BACKUP)&&result==RESULT_OK&&data!=null&&data.getData()!=null){backupResult(request,data.getData());return;}}
    private void openSettings(String action){external=true;if(!TvSettings.openPage(this,action)){external=false;if(!action.equals(Settings.ACTION_SETTINGS)){toast("Раздел недоступен, открываю общие настройки");openTvSettings();}else toast("Эта настройка недоступна на прошивке ТВ");}}
    private boolean updateBusy; private long updateAttempt; private Updates.Release offered;
    private void updateMenu(){String repo=prefs.getString("updateRepo","butafutsiy/unvrsl-tv");new AlertDialog.Builder(this).setTitle("Обновления · 0.6.0").setItems(new String[]{"Проверить сейчас","Репозиторий: "+(repo.isEmpty()?"не настроен":repo),"Автопроверка: "+(prefs.getBoolean("updateAuto",true)?"включена":"выключена"),"Установить скачанный APK"},(d,n)->{if(n==0)checkUpdate(true);else if(n==1){EditText e=new EditText(this);e.setSingleLine(true);e.setText(repo);new AlertDialog.Builder(this).setTitle("Публичный GitHub owner/repository").setView(e).setPositiveButton("Сохранить",(a,b)->{String r=e.getText().toString().trim();if(!r.isEmpty()&&!Updates.validRepo(r)){toast("Пример: owner/UNVRSL-TV");return;}prefs.edit().putString("updateRepo",r).apply();updateAttempt=0;offered=null;new File(getCacheDir(),"update.apk").delete();}).setNegativeButton("Отмена",null).show();}else if(n==2){prefs.edit().putBoolean("updateAuto",!prefs.getBoolean("updateAuto",true)).apply();updateMenu();}else installUpdate();}).setNegativeButton("Закрыть",null).show();}
    private void checkUpdate(boolean manual){String repo=prefs.getString("updateRepo","butafutsiy/unvrsl-tv");if(repo.isEmpty()){if(manual)toast("Сначала укажите репозиторий");return;}if(updateBusy||network.isShutdown())return;long now=android.os.SystemClock.elapsedRealtime();if(!manual&&(!prefs.getBoolean("updateAuto",true)||(updateAttempt!=0&&now-updateAttempt<6*60*60_000L)))return;updateAttempt=now;updateBusy=true;network.execute(()->{try{Updates.Release r=Updates.check(repo,Updates.version(getPackageManager().getPackageInfo(getPackageName(),0)));handler.post(()->{updateBusy=false;if(!resumed||isDestroyed()||!repo.equals(prefs.getString("updateRepo","butafutsiy/unvrsl-tv")))return;if(r==null){if(manual)toast("Нет более новой совместимой версии");return;}if(!manual&&offered!=null&&offered.code==r.code)return;offered=r;new AlertDialog.Builder(this).setTitle("Доступно обновление "+r.tag).setMessage("Скачать проверенный APK? Настройки сохранятся при установке поверх текущей версии.").setPositiveButton("Скачать",(d,n)->downloadUpdate(r)).setNegativeButton("Позже",null).show();});}catch(Exception e){handler.post(()->{updateBusy=false;if(manual&&resumed)toast("Проверка не удалась: "+e.getMessage());});}});}
    private void downloadUpdate(Updates.Release r){if(updateBusy||network.isShutdown())return;updateBusy=true;toast("Скачивание обновления");network.execute(()->{try{Updates.download(this,r);handler.post(()->{updateBusy=false;if(resumed&&!isDestroyed())installUpdate();});}catch(Exception e){handler.post(()->{updateBusy=false;if(resumed)toast("Ошибка обновления: "+e.getMessage());});}});}
    private void installUpdate(){if(updateBusy)return;if(!new File(getCacheDir(),"update.apk").isFile()){toast("Сначала скачайте обновление");return;}try{if(!getPackageManager().canRequestPackageInstalls()){startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));toast("Разрешите установку, затем снова выберите скачанный APK");return;}Uri u=Uri.parse("content://" + getPackageName() + ".unvrsl-update/update.apk");Intent i=new Intent(Intent.ACTION_INSTALL_PACKAGE).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);}catch(Exception e){toast("Установщик недоступен на этой прошивке");}}
    private static final int EXPORT_BACKUP=21,IMPORT_BACKUP=22;
    private long liveAttempt;private boolean liveBusy;
    private void diagnostics(){android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);android.app.ActivityManager.MemoryInfo mem=new android.app.ActivityManager.MemoryInfo();am.getMemoryInfo(mem);Runtime rt=Runtime.getRuntime();String[] modes={"Turbo","Balanced","Ultra","Adaptive"};String msg=Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE+"\nРежим: "+modes[Math.max(0,Math.min(3,prefs.getInt("performance",3)))]+" → "+modes[performance()]+"\nПервый кадр Activity: "+firstDrawMs+" мс (не запуск системы)\nСканирование каталога: "+scanMs+" мс\nПриложений: "+apps.size()+"\nRAM свободно: "+mem.availMem/1048576+" МБ\nJava heap: "+(rt.totalMemory()-rt.freeMemory())/1048576+" МБ\nПоследняя шестерёнка: "+prefs.getString("gearResult","не проверена")+"\nПоследний код: "+prefs.getInt("gearCode",-1);new AlertDialog.Builder(this).setTitle("Диагностика").setMessage(msg).setNeutralButton("Проверить пульт",(d,n)->keyTest()).setPositiveButton("Настройки ТВ",(d,n)->openTvSettings()).setNegativeButton("Закрыть",null).show();}
    private void backupMenu(){new AlertDialog.Builder(this).setTitle("Резервная копия").setMessage("JSON содержит заметки, виджеты, оформление, папки и обои. Храните файл в безопасном месте. Не содержит ключи подписи и разрешения Android.").setPositiveButton("Экспорт",(d,n)->backupPicker(true)).setNeutralButton("Импорт",(d,n)->new AlertDialog.Builder(this).setTitle("Заменить текущие настройки?").setMessage("Локальные данные будут заменены содержимым файла.").setPositiveButton("Выбрать файл",(a,b)->backupPicker(false)).setNegativeButton("Отмена",null).show()).setNegativeButton("Закрыть",null).show();}
    private void backupPicker(boolean export){Intent i=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");if(export)i.putExtra(Intent.EXTRA_TITLE,"UNVRSL-TV-backup.json");try{startActivityForResult(i,export?EXPORT_BACKUP:IMPORT_BACKUP);}catch(Exception e){toast("На ТВ нет системного выбора файлов");}}
    private void backupResult(int request,Uri uri){disk.execute(()->{try{File wall=new File(getFilesDir(),"wallpaper.jpg");if(request==EXPORT_BACKUP){org.json.JSONObject json=Backup.exportData(prefs,wall);try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();out.write(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}}else{org.json.JSONObject json=new org.json.JSONObject(new String(Backup.read(getContentResolver().openInputStream(uri),12*1024*1024),java.nio.charset.StandardCharsets.UTF_8));Map<String,Object> data=Backup.parse(json);String image=json.optString("wallpaper","");if(!image.isEmpty())savePhoneWallpaper(android.util.Base64.decode(image,android.util.Base64.DEFAULT));else if(Integer.valueOf(4).equals(data.get("theme")))data.put("theme",0);Backup.apply(prefs,data);if(image.isEmpty())wall.delete();}handler.post(()->{if(isDestroyed())return;toast(request==EXPORT_BACKUP?"Копия сохранена":"Настройки восстановлены");if(request==IMPORT_BACKUP){lastAttempt.clear();sortApps();render();}});}catch(Exception e){handler.post(()->{if(!isDestroyed())toast("Ошибка резервной копии: "+e.getClass().getSimpleName());});}});}
    private void liveMenu(){new AlertDialog.Builder(this).setTitle("Live Config").setItems(new String[]{"Обновить каталог тем","Выбрать загруженную тему","Автопроверка: "+(prefs.getBoolean("liveAuto",true)?"включена":"выключена")},(d,n)->{if(n==0)refreshLive(true);else if(n==1)showPresets();else{prefs.edit().putBoolean("liveAuto",!prefs.getBoolean("liveAuto",true)).apply();liveMenu();}}).setNegativeButton("Закрыть",null).show();}
    private void refreshLive(boolean manual){String repo=prefs.getString("updateRepo","butafutsiy/unvrsl-tv");if(repo.isEmpty()){if(manual)toast("Укажите репозиторий в разделе Обновления");return;}long now=SystemClock.elapsedRealtime();if(liveBusy||network.isShutdown()||(!manual&&(!prefs.getBoolean("liveAuto",true)||liveAttempt!=0&&now-liveAttempt<6*60*60_000L)))return;liveAttempt=now;liveBusy=true;network.execute(()->{try{String raw=LiveConfig.fetch(repo);handler.post(()->{liveBusy=false;if(isDestroyed()||!repo.equals(prefs.getString("updateRepo","butafutsiy/unvrsl-tv")))return;prefs.edit().putString("liveCatalog",raw).apply();if(manual&&resumed)showPresets();});}catch(Exception e){handler.post(()->{liveBusy=false;if(manual&&resumed)toast("Каталог недоступен. Сохранённые темы не удалены.");});}});}
    private void showPresets(){try{List<LiveConfig.Preset> presets=LiveConfig.parse(prefs.getString("liveCatalog","{\"schema\":1,\"presets\":[]}"));if(presets.isEmpty()){toast("Сначала загрузите каталог");return;}String[] labels=new String[presets.size()];for(int i=0;i<labels.length;i++)labels[i]=presets.get(i).name;new AlertDialog.Builder(this).setTitle("Темы Live Config").setItems(labels,(d,n)->{LiveConfig.Preset p=presets.get(n);SharedPreferences.Editor editor=prefs.edit().putInt("theme",p.theme).putInt("accent",p.accent).putInt("dim",p.dim).putInt("tile",p.tile);if(p.iconStyle>=0)editor.putInt("iconStyle",p.iconStyle);editor.apply();render();}).setNegativeButton("Закрыть",null).show();}catch(Exception e){toast("Некорректный каталог");}}
        private int sceneNow(){return safeMode?0:SmartPolicy.scene(prefs.getInt("scene",0),prefs.getBoolean("autoScenes",false),Calendar.getInstance().get(Calendar.HOUR_OF_DAY));}
    private void updateScene(){int next=sceneNow();if(next!=activeScene){activeScene=next;render();}}
    private void sceneMenu(){String[] names={"Обычный","Cinema · тёмный экран","Morning · виджеты сверху","Night · Turbo","Gaming · минимум виджетов","Авторасписание: "+(prefs.getBoolean("autoScenes",false)?"ВКЛ":"ВЫКЛ")};new AlertDialog.Builder(this).setTitle("Сценарии").setItems(names,(d,n)->{if(n==5){boolean auto=!prefs.getBoolean("autoScenes",false);new AlertDialog.Builder(this).setTitle("Авторасписание").setMessage("06–10 Morning, 16–19 Gaming, 19–22 Cinema, 22–06 Night. 10–16 обычный выбранный режим. Настройки не удаляются.").setPositiveButton(auto?"Включить":"Выключить",(x,y)->{prefs.edit().putBoolean("autoScenes",auto).apply();updateScene();}).setNegativeButton("Отмена",null).show();}else{prefs.edit().putInt("scene",n).putBoolean("autoScenes",false).apply();updateScene();}}).setNegativeButton("Закрыть",null).show();}
    private void controlCenter(){if(controlDialog!=null&&controlDialog.isShowing())return;LinearLayout panel=vertical();panel.setPadding(dp(18),dp(10),dp(18),dp(10));ScrollView scroll=new ScrollView(this);scroll.addView(panel);String[] names={"VPN","Wi-Fi","Bluetooth","Настройки ТВ","Сценарии","Производительность","Конструктор","Сеть","Телефон","Файлы","Таймер сна · настройки ТВ","Экран ТВ"};Runnable[] actions={this::vpnClick,()->openSettings(Settings.ACTION_WIFI_SETTINGS),()->openSettings(Settings.ACTION_BLUETOOTH_SETTINGS),this::openTvSettings,this::sceneMenu,()->choose("Производительность",new String[]{"Turbo","Balanced","Ultra","Adaptive"},"performance",3),this::layoutMenu,this::networkMenu,this::phoneNotes,this::fileMenu,this::openTvSettings,()->openSettings(Settings.ACTION_DISPLAY_SETTINGS)};for(int i=0;i<names.length;i+=3){LinearLayout row=horizontal();for(int j=i;j<Math.min(i+3,names.length);j++){final int index=j;TextView b=button(names[j],()->{if(controlDialog!=null)controlDialog.dismiss();actions[index].run();});row.addView(b,new LinearLayout.LayoutParams(0,-2,1));addSpace(row,4);}panel.addView(row);addSpace(panel,5);}android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);panel.addView(text("Громкость",15,Color.WHITE,true));SeekBar volume=new SeekBar(this);volume.setMax(audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));volume.setProgress(audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC));volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean user){if(user)try{audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,p,0);}catch(Exception ignored){}}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});panel.addView(volume);panel.addView(text("Затемнение оболочки (не яркость матрицы)",14,Color.WHITE,false));SeekBar dim=new SeekBar(this);dim.setMax(204);dim.setProgress(prefs.getInt("dim",0));dim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean user){if(user)prefs.edit().putInt("dim",p).apply();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});panel.addView(dim);controlDialog=new AlertDialog.Builder(this).setTitle("UNVRSL CONTROL").setView(scroll).setPositiveButton("Готово",null).create();controlDialog.setOnDismissListener(d->{controlDialog=null;if(resumed)render();});controlDialog.show();}
    private void layoutMenu(){
        Runnable[] actions={this::widgets,this::widgetLayout,this::phoneNotes};
        new AlertDialog.Builder(this).setTitle("Виджеты")
                .setItems(new String[]{"Показать или скрыть","Порядок и ширина","Изменить с телефона"},
                        (d,n)->actions[n].run()).setNegativeButton("Готово",null).show();
    }
    private void widgetLayout(){List<String> order=Dashboard.order(dashboardState());String[] labels=new String[order.size()];for(int i=0;i<order.size();i++)labels[i]=(i+1)+". "+Dashboard.LABELS[Arrays.asList(Dashboard.WIDGETS).indexOf(order.get(i))];new AlertDialog.Builder(this).setTitle("Порядок виджетов").setItems(labels,(d,n)->{String k=order.get(n);new AlertDialog.Builder(this).setTitle(labels[n]).setItems(new String[]{"Выше","Ниже","Переключить ширину"},(x,y)->{if(y==2)prefs.edit().putBoolean(k+"Wide",!prefs.getBoolean(k+"Wide",false)).apply();else if(n+(y==0?-1:1)>=0&&n+(y==0?-1:1)<order.size())Collections.swap(order,n,n+(y==0?-1:1));SharedPreferences.Editor editor=prefs.edit();if(!prefs.contains("note0")){Map<String,String> prior=dashboardState();for(int i=0;i<4;i++)editor.putString("note"+i,prior.getOrDefault("note"+i,""));}editor.putString("dash_order",String.join(",",order)).apply();render();widgetLayout();}).show();}).setNegativeButton("Закрыть",null).show();}
    private void networkMenu(){VpnControl.State state=vpn.state();new AlertDialog.Builder(this).setTitle("Диагностика сети").setMessage(SmartData.network(this)+"\nVPN: "+(!state.known?"неизвестно":state.active()?"виден Android":"не обнаружен")+"\nЭто не проверка утечек или скорости.").setPositiveButton("Обновить",(d,n)->networkMenu()).setNeutralButton("VPN",(d,n)->vpnMenu()).setNegativeButton("Закрыть",null).show();}
    private void smartLaunch(App a){VpnControl.State st=vpn.state();String client=vpn.selected(prefs);if(st.known&&st.active()&&client.equals(vpnSessionClient)&&st.networks.equals(vpnSessionNetworks)){launchDirect(a);return;}if(vpnPending){toast("Дождитесь подключения VPN");return;}if(st.known&&!st.active()&&!client.isEmpty()&&VpnPolicy.direct(client)&&!safeMode){smartPendingApp=a;sendVpn(client,false);if(!vpnPending)smartPendingApp=null;return;}new AlertDialog.Builder(this).setTitle("Smart VPN · "+a.label).setMessage("Подключение выбранного VPN не подтверждено этой сессией. Запустите VPN, затем снова выберите приложение. Это не системный kill switch.").setPositiveButton("Подключить / открыть VPN",(d,n)->{if(st.known&&!st.active()&&!client.isEmpty()&&VpnPolicy.direct(client))sendVpn(client,false);else if(client.isEmpty())vpnMenu();else openVpnClient(client);}).setNeutralButton("Открыть без проверки",(d,n)->new AlertDialog.Builder(this).setMessage("Продолжить без подтверждённого VPN?").setPositiveButton("Продолжить",(x,y)->launchDirect(a)).setNegativeButton("Отмена",null).show()).setNegativeButton("Отмена",null).show();}
    private void rssMenu(){EditText input=new EditText(this);input.setSingleLine(true);input.setText(prefs.getString("rssUrl",""));input.setHint("https://example.org/rss.xml");new AlertDialog.Builder(this).setTitle("RSS · новостная лента").setMessage("Публичная HTTPS-лента, до 5 заголовков. Без перехода по ссылкам автоматически.").setView(input).setPositiveButton("Сохранить",(d,n)->{String u=input.getText().toString().trim();if(!u.isEmpty()&&!SmartPolicy.feed(u)){toast("Нужен корректный HTTPS-адрес");return;}prefs.edit().putString("rssUrl",u).putBoolean("rssVisible",!u.isEmpty()).remove("rssData").remove("rssTime").remove("rssError").apply();rssAttempt=0;refreshWidgetArea();refreshRss(true);}).setNeutralButton("Обновить",(d,n)->refreshRss(true)).setNegativeButton("Закрыть",null).show();}
    private void refreshRss(boolean manual){String url=prefs.getString("rssUrl","");if(url.isEmpty()||rssBusy||safeMode||!resumed||network.isShutdown()||(!manual&&(System.currentTimeMillis()-prefs.getLong("rssTime",0)<1800000||SystemClock.elapsedRealtime()-rssAttempt<300000&&rssAttempt!=0)))return;rssBusy=true;rssAttempt=SystemClock.elapsedRealtime();network.execute(()->{String value=null;try{value=SmartData.rss(url);}catch(Exception ignored){}String result=value;handler.post(()->{rssBusy=false;if(isDestroyed()||!url.equals(prefs.getString("rssUrl","")))return;SharedPreferences.Editor e=prefs.edit();if(result==null)e.putString("rssError","Лента недоступна");else e.putString("rssData",result).putLong("rssTime",System.currentTimeMillis()).remove("rssError");e.apply();TextView t=widgetBodies.get("RSS · НОВОСТИ");if(t!=null)t.setText(WidgetData.cached(prefs,"rss"));if(manual)toast(result==null?"Лента недоступна":"RSS обновлён");});});}
    private void remoteCommand(String key,String value){if(!resumed||safeMode||phoneDialog!=null)return;if(key.equals("clipboard")){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("UNVRSL Remote",value));toast("Текст в буфере обмена ТВ");return;}if(key.equals("text")){if(remoteInput!=null&&remoteInputDialog!=null&&remoteInputDialog.isShowing()){remoteInput.setText(value);remoteInput.setSelection(value.length());}else{remoteInput=new EditText(this);remoteInput.setText(value);remoteInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});remoteInputDialog=new AlertDialog.Builder(this).setTitle("Текст с телефона").setView(remoteInput).setPositiveButton("В заметку",(d,n)->{prefs.edit().putString("note0",remoteInput.getText().toString().substring(0,Math.min(500,remoteInput.length()))).putBoolean("notesVisible",true).putString("dash_order",String.join(",",Dashboard.WIDGETS)).apply();render();}).setNegativeButton("Закрыть",null).create();remoteInputDialog.setOnDismissListener(d->{remoteInput=null;remoteInputDialog=null;});remoteInputDialog.show();}return;}if(key.startsWith("vol")||key.equals("mute")){android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);try{audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,key.equals("volup")?android.media.AudioManager.ADJUST_RAISE:key.equals("voldown")?android.media.AudioManager.ADJUST_LOWER:android.media.AudioManager.ADJUST_TOGGLE_MUTE,android.media.AudioManager.FLAG_SHOW_UI);}catch(Exception ignored){}return;}if(key.equals("control")){controlCenter();return;}if(key.equals("vpn")){vpnClick();return;}if(key.equals("home")){if(controlDialog!=null)controlDialog.dismiss();if(remoteInputDialog!=null)remoteInputDialog.dismiss();if(hasWindowFocus()){finish();}return;}int code=key.equals("up")?KeyEvent.KEYCODE_DPAD_UP:key.equals("down")?KeyEvent.KEYCODE_DPAD_DOWN:key.equals("left")?KeyEvent.KEYCODE_DPAD_LEFT:key.equals("right")?KeyEvent.KEYCODE_DPAD_RIGHT:key.equals("ok")?KeyEvent.KEYCODE_DPAD_CENTER:KeyEvent.KEYCODE_BACK;AlertDialog dialog=remoteInputDialog!=null?remoteInputDialog:controlDialog;if(dialog!=null&&dialog.isShowing()){dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));return;}if(!hasWindowFocus())return;if(key.equals("back")){finish();return;}dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));}
    private File inbox(){return new File(getFilesDir(),"inbox");}
    private File apkStaging(){return new File(getCacheDir(),"apk-staging");}
    private synchronized File receivePhoneApk(File f){File dir=inbox();if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalArgumentException("Inbox unavailable");File[] files=dir.listFiles();long size=f.length();if(files!=null)for(File x:files)size+=x.length();if(files==null||files.length>=5||size>256L*1024*1024||getPackageManager().getPackageArchiveInfo(f.getPath(),0)==null)throw new IllegalArgumentException("APK rejected");File done=new File(dir,f.getName());if(done.exists()||!f.renameTo(done))throw new IllegalArgumentException("Cannot move APK");handler.post(()->{if(resumed)toast("APK получен. Откройте Файлы для установки.");});return done;}
    private void fileMenu(){File[] files=inbox().listFiles((dir,name)->name.matches("incoming-[0-9]+\\.apk"));if(files==null)files=new File[0];final File[] list=files;String[] rows=new String[list.length+2];rows[0]="Выбрать APK на ТВ / USB";rows[1]="Открыть папку ТВ / USB";for(int i=0;i<list.length;i++){rows[i+2]="APK "+(i+1)+" · "+list[i].length()/1048576+" МБ · "+new SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(list[i].lastModified()));}new AlertDialog.Builder(this).setTitle("Файлы · входящие APK").setItems(rows,(d,n)->{if(n==0)try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),PICK_APK);}catch(Exception e){toast("Выбор файлов недоступен");}else if(n==1)try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),PICK_TREE);}catch(Exception e){toast("Выбор папки недоступен");}else apkMenu(list[n-2]);}).setNegativeButton("Закрыть",null).show();}
    private void importApk(Uri uri){disk.execute(()->{File f=null;try{apkStaging().mkdirs();f=File.createTempFile("incoming-",".apk",apkStaging());try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(f)){if(in==null)throw new IOException();byte[] b=new byte[32768];long total=0;for(int n;(n=in.read(b))!=-1;){total+=n;if(total>128L*1024*1024)throw new IOException();out.write(b,0,n);}}File done=receivePhoneApk(f);handler.post(()->{if(resumed)apkMenu(done);});}catch(Exception e){if(f!=null)f.delete();handler.post(()->toast("Не удалось импортировать APK"));}});}
    private void apkMenu(File f){PackageInfo pi=getPackageManager().getPackageArchiveInfo(f.getPath(),0);if(pi==null){toast("Некорректный APK");return;}new AlertDialog.Builder(this).setTitle(pi.packageName).setMessage("Версия "+pi.versionName+"\nУстанавливайте только APK из доверенных источников. Android проверит пакет и запросит подтверждение.").setPositiveButton("Установить",(d,n)->{if(!getPackageManager().canRequestPackageInstalls()){try{startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(Exception e){toast("Разрешение недоступно");}return;}try{Uri u=Uri.parse("content://" + getPackageName() + ".unvrsl-update/inbox/" + f.getName());startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){toast("Установщик недоступен");}}).setNeutralButton("Удалить",(d,n)->new AlertDialog.Builder(this).setMessage("Удалить входящий файл?").setPositiveButton("Удалить",(x,y)->{f.delete();fileMenu();}).setNegativeButton("Отмена",null).show()).setNegativeButton("Отмена",null).show();}
    private void browseTree(Uri tree,String id){disk.execute(()->{try{Uri uri=android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);String[] cols={android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE};List<String> ids=new ArrayList<>(),labels=new ArrayList<>(),types=new ArrayList<>();try(android.database.Cursor c=getContentResolver().query(uri,cols,null,null,null)){if(c!=null)while(c.moveToNext()&&ids.size()<200){ids.add(c.getString(0));labels.add(c.getString(1));types.add(c.getString(2));}}handler.post(()->{if(!resumed)return;new AlertDialog.Builder(this).setTitle("Файлы · до 200 элементов").setItems(labels.toArray(new String[0]),(d,n)->{if(android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(types.get(n)))browseTree(tree,ids.get(n));else{Uri doc=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,ids.get(n));if(labels.get(n).toLowerCase(Locale.ROOT).endsWith(".apk"))importApk(doc);else try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(doc,types.get(n)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){toast("Нет приложения для файла");}}}).setNegativeButton("Закрыть",null).show();});}catch(Exception e){handler.post(()->toast("Папка недоступна"));}});}
    private void safeMenu(){new AlertDialog.Builder(this).setTitle("Безопасный режим").setMessage("Минимальный экран, без сетевых виджетов, OTA и мобильного доступа. Настройки и заметки сохраняются. После двух незавершённых запусков включается автоматически.").setPositiveButton(safeMode?"Выйти":"Включить",(d,n)->{safeMode=!safeMode;prefs.edit().putBoolean("safeMode",safeMode).putInt("startupPending",0).apply();if(safeMode)stopPhone();activeScene=sceneNow();render();}).setNeutralButton("Штатный лаунчер",(d,n)->stockHome()).setNegativeButton("Закрыть",null).show();}

    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
}
