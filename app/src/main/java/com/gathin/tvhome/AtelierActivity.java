package com.gathin.tvhome;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import static com.gathin.tvhome.AtelierState.Screen;

/** New visual surface hosted by the original Alpha HOME. No second stack, data sandbox or background service. */
public abstract class AtelierActivity extends Activity {
    private static final int PAPER=0xfff3f5f4, INK=0xff141e28, MUTED=0xffc7d0d6, SURFACE=0xd7283442, PANEL=0xb51b2530, LINE=0x65a0aeb9;
    private static final int M=-1,W=-2;
    private AtelierDesk desk;
    android.content.SharedPreferences prefs(){return pref;} AtelierState state(){return state;} void background(Runnable r){io.execute(r);} void rememberFocus(){restore=focused();}
    private FrameLayout canvas; private LinearLayout page,detailCol;
    private android.content.SharedPreferences pref; private AtelierState state;
    private float scale; private boolean ru,ready; private int tone; private boolean still;
    private final Map<String,View> targets=new HashMap<>();
    private String restore="home", lastHome="primary"; private boolean discovery, choosingPin;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayList<App> apps=new ArrayList<>();
    private static final class App {final String label;final ComponentName id; final Drawable icon;App(String s,ResolveInfo i,Drawable d){label=s;id=new ComponentName(i.activityInfo.packageName,i.activityInfo.name);icon=d;}}
    private FrameLayout legacy, parent;
    abstract void atelierInputs();
    abstract void atelierAdvanced();
    abstract void atelierClassic(boolean persist);
    static boolean wanted(Context c){return !StartupGuard.active(c)&&c.getSharedPreferences("atelier",MODE_PRIVATE).getBoolean("enabled",true);}
    static void enable(Context c,boolean value){c.getSharedPreferences("atelier",MODE_PRIVATE).edit().putBoolean("enabled",value).apply();}
    boolean atelierVisible(){return canvas!=null&&canvas.getVisibility()==View.VISIBLE;}
    void hideAtelier(){if(canvas!=null){canvas.setVisibility(View.GONE);legacy.setVisibility(View.VISIBLE);}}
    void showAtelier(FrameLayout original,Bundle b){
        if(!wanted(this))return;
        if(canvas!=null){legacy.setVisibility(View.INVISIBLE);canvas.setVisibility(View.VISIBLE);render();return;}
        legacy=original;parent=findViewById(android.R.id.content);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN);
        pref=getSharedPreferences("atelier",MODE_PRIVATE);desk=new AtelierDesk(this);if(b!=null)desk.which=AtelierState.limit(b.getInt("tool"),0,3);
        ru="ru".equals(Locale.getDefault().getLanguage()); still=pref.getBoolean("still",Config.load(this).reducedMotion);
        tone=AtelierState.limit(pref.getInt("tone",0),0,2); state=new AtelierState(pref.getBoolean("started",false));
        restore=state.screen==Screen.WELCOME?"enter":"primary";
        if(b!=null){try{state.screen=Screen.valueOf(b.getString("screen","HOME"));}catch(IllegalArgumentException ignored){}
            state.group=AtelierState.limit(b.getInt("group"),0,2);state.detail=b.getBoolean("detail");choosingPin=b.getBoolean("pin",false);restore=b.getString("focus",restore);lastHome=b.getString("lastHome","primary");}
        canvas=new FrameLayout(this);parent.addView(canvas,new FrameLayout.LayoutParams(-1,-1));legacy.setVisibility(View.INVISIBLE);
        canvas.addOnLayoutChangeListener((v,l,t,r,bt,ol,ot,or,ob)->{if(r-l!=or-ol||bt-t!=ob-ot)canvas.post(this::render);});
        scanApps();
    }
    @Override public void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(state==null)return;b.putString("screen",state.screen.name());b.putInt("tool",desk.which);b.putInt("group",state.group);b.putBoolean("detail",state.detail);b.putString("focus",focused());b.putString("lastHome",lastHome);b.putBoolean("pin",choosingPin);}
    @Override protected void onRestart(){super.onRestart();if(atelierVisible()){restore=focused();render();scanApps();}}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    String s(String en,String russian){return ru?russian:en;}
    int u(float n){return Math.round(n*scale);}
    String focused(){View v=getCurrentFocus();return v!=null && v.getTag() instanceof String?(String)v.getTag():restore;}
    void refocus(String key){View v=targets.get(key);if(v!=null)v.post(v::requestFocus);}
    void scanApps(){if(discovery)return;discovery=true;
        io.execute(()->{ArrayList<App> found=new ArrayList<>(); PackageManager pm=getPackageManager();Set<String> seen=new HashSet<>();
            try{for(ResolveInfo ri:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),0)){
                if(ri.activityInfo==null||!ri.activityInfo.enabled||!ri.activityInfo.exported||getPackageName().equals(ri.activityInfo.packageName)||!seen.add(ri.activityInfo.packageName))continue;
                try{found.add(new App(String.valueOf(ri.loadLabel(pm)),ri,ri.loadIcon(pm)));}catch(RuntimeException ignored){}
            }}catch(RuntimeException ignored){}
            found.sort((a,b)->java.text.Collator.getInstance().compare(a.label,b.label));
            runOnUiThread(()->{if(isDestroyed()||isFinishing())return;discovery=false;ready=true;apps.clear();apps.addAll(found);orderPins();if(state.screen==Screen.APPS||state.screen==Screen.HOME){restore=focused();render();}});
        });
    }
    private Set<String> alphaPins=Collections.emptySet();
    boolean pinned(App a){return alphaPins.contains(a.id.getPackageName());}
    void orderPins(){alphaPins=FavoriteApps.selected(this);apps.sort((a,b)->{int fav=Boolean.compare(pinned(b),pinned(a));return fav!=0?fav:java.text.Collator.getInstance().compare(a.label,b.label);});}
    void pin(App a){if(!LibraryApps.save(this,a.id.getPackageName(),!pinned(a)))return;orderPins();restore="app"+apps.indexOf(a);render();}
    void route(Screen next,String key){if(state.screen==Screen.HOME)lastHome=focused();state.open(next);choosingPin=false;restore=key;render();}
    void render(){
        if(!atelierVisible()||isFinishing()||isDestroyed()||canvas.getWidth()<1||canvas.getHeight()<1)return;
        scale=Math.min(canvas.getWidth()/960f,canvas.getHeight()/540f);
        targets.clear();canvas.removeAllViews();canvas.addView(new Atmosphere(this,tone,state.screen==Screen.SETTINGS||state.screen==Screen.APPS||state.screen==Screen.DESK));
        page=col();page.setPadding(u(42),u(22),u(42),u(23));canvas.addView(page,new FrameLayout.LayoutParams(M,M));
        header(); if(state.screen==Screen.WELCOME)welcome();else if(state.screen==Screen.HOME)home();else if(state.screen==Screen.APPS)library();else if(state.screen==Screen.DESK)desk.screen(page);else settings();
        View focus=targets.get(restore);if(focus==null){String def=state.screen==Screen.WELCOME?"enter":state.screen==Screen.HOME?"primary":state.screen==Screen.APPS?"tabApps":state.screen==Screen.DESK?"deskMain":"cat"+state.group;focus=targets.get(def);}
        if(focus!=null)focus.requestFocus();
    }
    LinearLayout col(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);v.setClipChildren(false);v.setClipToPadding(false);return v;}
    LinearLayout row(){LinearLayout v=col();v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w<0?w:u(w),h<0?h:u(h));}
    void space(LinearLayout v,int n){v.addView(new Space(this),v.getOrientation()==LinearLayout.HORIZONTAL?lp(n,1):lp(1,n));}
    void flex(LinearLayout v){v.addView(new Space(this),new LinearLayout.LayoutParams(v.getOrientation()==LinearLayout.HORIZONTAL?0:1,v.getOrientation()==LinearLayout.HORIZONTAL?1:0,1));}
    TextView txt(String str,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(str);v.setTextColor(color);v.setTextSize(TypedValue.COMPLEX_UNIT_PX,u(size));v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    GradientDrawable bg(int color,int r,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(u(r));if(stroke!=0)d.setStroke(Math.max(1,u(1.3f)),stroke);return d;}
    void focusStyle(View v,TextView label,boolean on,boolean selected){
        boolean tab=v.getTag() instanceof String && ((String)v.getTag()).startsWith("tab");
        int fill=on?PAPER:selected?(tab?0x6d52697b:0xff425463):tab?0x00182028:SURFACE;
        int line=on?0xffffffff:selected?(tab?0:0x99a3b8c5):tab?0:LINE;
        v.setBackground(bg(fill,tab?18:11,line));label.setTextColor(on?INK:tab&&!selected?MUTED:PAPER);
        v.animate().cancel();float z=on?1.022f:1f; if(still || !v.isLaidOut()){v.setScaleX(z);v.setScaleY(z);}else{v.animate().scaleX(z).scaleY(z).setDuration(125).start();}
    }
    void control(View v,String id,TextView label,boolean selected,Runnable run){
        v.setFocusable(true);v.setClickable(true);v.setTag(id);v.setId(View.generateViewId());targets.put(id,v);focusStyle(v,label,false,selected);
        v.setOnFocusChangeListener((a,on)->focusStyle(v,label,on,selected));v.setOnClickListener(a->run.run());
        v.setContentDescription(label.getText());
    }
    TextView button(LinearLayout p,String id,String name,int width,int height,boolean selected,Runnable run){
        TextView t=txt(name,17,PAPER,true);t.setGravity(Gravity.CENTER);t.setPadding(u(10),0,u(10),0);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        control(t,id,t,selected,run);p.addView(t,lp(width,height));return t;
    }
    void header(){LinearLayout bar=row();page.addView(bar,lp(M,40));TextView brand=txt("UNVRSL",21,PAPER,true);brand.setLetterSpacing(.025f);bar.addView(brand);
        space(bar,9);TextView tv=txt("TV",12,MUTED,true);bar.addView(tv);space(bar,40);
        if(state.screen!=Screen.WELCOME){button(bar,"tabHome",s("Home","Главная"),102,33,state.screen==Screen.HOME,()->route(Screen.HOME,"primary"));space(bar,8);
            button(bar,"tabApps",s("Apps","Приложения"),130,33,state.screen==Screen.APPS,()->route(Screen.APPS,apps.isEmpty()?"tabApps":"app0"));space(bar,8);
            button(bar,"tabSettings",s("Settings","Настройки"),120,33,state.screen==Screen.SETTINGS,()->route(Screen.SETTINGS,"cat"+state.group));}
        flex(bar); TextClock clock=new TextClock(this);clock.setFormat24Hour("HH:mm");clock.setFormat12Hour("h:mm a");clock.setTextSize(TypedValue.COMPLEX_UNIT_PX,u(15));clock.setTextColor(PAPER);if(pref.getBoolean("clock",true))bar.addView(clock);
    }
    TextView kicker(LinearLayout c,String str){TextView t=txt(str,12,MUTED,true);t.setLetterSpacing(.14f);c.addView(t);return t;}
    void heading(LinearLayout c,String str,int n){TextView t=txt(str,n,PAPER,true);t.setLetterSpacing(-.045f);c.addView(t);}
    void welcome(){flex(page);kicker(page,s("WELCOME","ДОБРО ПОЖАЛОВАТЬ"));space(page,11);
        heading(page,s("Make yourself\nat home.","Как дома."),55);space(page,12);
        page.addView(txt(s("Your TV apps together. Move with the arrows\nand press OK to choose.","Все приложения телевизора в одном месте.\nСтрелки для выбора, OK для запуска."),19,MUTED,false));space(page,26);
        LinearLayout actions=row();page.addView(actions);button(actions,"enter",s("Get started","Начать"),172,46,true,()->{pref.edit().putBoolean("started",true).apply();route(Screen.HOME,"primary");});
        flex(page);page.addView(txt(s("Your profiles and settings are already here.","Ваши профили и настройки уже здесь."),13,MUTED,false));
    }
    App recent(){App result=null;long latest=0;for(App a:apps){long t=LastOpened.get(this,a.id.getPackageName());if(t>latest){result=a;latest=t;}}return result;}
    void launch(App a){SmartVpn.before(this,a.id.getPackageName(),this::atelierVisible,()->{try{startActivity(Intent.makeMainActivity(a.id));RecentHistory.record(this,a.id.getPackageName());LastOpened.record(this,a.id.getPackageName());}catch(RuntimeException e){Toast.makeText(this,s("App unavailable","Не удалось открыть приложение"),Toast.LENGTH_SHORT).show();scanApps();}});}
    void home(){flex(page); App a=recent();kicker(page,a==null?s("YOUR SPACE","ВАШ ЭКРАН"):s("LAST OPENED","НЕДАВНО ОТКРЫТО"));space(page,10);
        TextView hero=txt(a==null?s("Home cinema","Домашний экран"):a.label,46,PAPER,true);hero.setSingleLine();hero.setEllipsize(TextUtils.TruncateAt.END);hero.setLetterSpacing(-.04f);page.addView(hero,lp(560,W));
        space(page,8);page.addView(txt(a==null?s("Choose an app to get started.","Выберите приложение, чтобы начать."):s("Return to the app you used last.","Откройте приложение, которым пользовались последним."),17,MUTED,false));space(page,17);
        LinearLayout go=row();page.addView(go);button(go,"primary",a==null?s("Browse apps","К приложениям"):s("Open app","Открыть"),162,42,true,()->{if(a!=null)launch(a);else route(Screen.APPS,apps.isEmpty()?"tabApps":"app0");});flex(page);
        heading(page,s("Quick access","Быстрый доступ"),22);space(page,11);LinearLayout dock=row();page.addView(dock,lp(M,69));
        int count=Math.min(4,apps.size());for(int i=0;i<count;i++){appCard(dock,apps.get(i),"dock"+i);space(dock,10);}
        button(dock,"all",s("All apps","Все приложения"),143,61,false,()->route(Screen.APPS,apps.isEmpty()?"tabApps":"app0"));desk.strip(page);
    }
    void appCard(LinearLayout p,App a,String id){LinearLayout item=row();item.setPadding(u(10),0,u(9),0);ImageView icon=new ImageView(this);icon.setImageDrawable(a.icon);item.addView(icon,lp(32,32));space(item,9);
        TextView label=txt(a.label,15,PAPER,true);label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);item.addView(label,new LinearLayout.LayoutParams(0,W,1));boolean picking=state.screen==Screen.APPS && choosingPin;
        if(picking && pinned(a))label.setText("✓ "+a.label);
        control(item,id,label,picking&&pinned(a),()->{if(picking)pin(a);else launch(a);});p.addView(item,lp(167,61));}
    void library(){space(page,27);heading(page,choosingPin?s("Quick access","Быстрый доступ"):s("Applications","Приложения"),36);space(page,7);
        page.addView(txt(choosingPin?s("Press OK to pin or unpin. Pinned apps appear first on Home.","Нажмите OK, чтобы закрепить или убрать. Закреплённые будут первыми на главной."):s("Installed on this TV","Установлены на этом телевизоре"),16,MUTED,false));space(page,20);
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);LinearLayout list=col();list.setPadding(u(4),u(4),u(4),u(6));scroll.addView(list);page.addView(scroll,new LinearLayout.LayoutParams(M,0,1));
        if(apps.isEmpty()){list.addView(txt(!ready?s("Loading apps…","Ищем приложения…"):s("No TV apps found yet.","Пока нет приложений для ТВ."),19,PAPER,true));space(list,14);
            button(list,"deviceApps",s("Device settings","Настройки ТВ"),224,43,false,()->system(Settings.ACTION_SETTINGS));return;}
        LinearLayout r=null;for(int i=0;i<apps.size();i++){if(i%4==0){if(i>0)space(list,12);r=row();list.addView(r,lp(M,65));}else space(r,14);appCard(r,apps.get(i),"app"+i);}
    }
    String[] cats(){return ru?new String[]{"Оформление","Приложения","Система"}:new String[]{"Appearance","Applications","System"};}
    String[] tones(){return ru?new String[]{"Сланец","Янтарь","Сумерки"}:new String[]{"Slate","Amber","Dusk"};}
    void settings(){space(page,19);heading(page,s("Settings","Настройки"),34);space(page,12);
        LinearLayout panel=row();panel.setGravity(Gravity.TOP);panel.setBackground(bg(PANEL,18,LINE));panel.setPadding(u(14),u(14),u(18),u(14));page.addView(panel,new LinearLayout.LayoutParams(M,0,1));
        LinearLayout sidebar=col();sidebar.setPadding(0,u(4),u(12),0);panel.addView(sidebar,lp(203,M));
        for(int i=0;i<3;i++){final int k=i;TextView t=button(sidebar,"cat"+i,cats()[i],M,47,state.group==i,()->showGroup(k,true));t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);t.setPadding(u(14),0,0,0);
            t.setOnKeyListener((v,key,e)->{if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&e.getAction()==KeyEvent.ACTION_DOWN){showGroup(k,true);return true;}return false;});
            t.setOnFocusChangeListener((v,on)->{focusStyle(t,t,on,state.group==k);if(on&&state.group!=k){state.group=k;state.detail=false;setDetail(); syncRail();}});space(sidebar,6);}
        View divider=new View(this);divider.setBackgroundColor(LINE);panel.addView(divider,lp(1,M));space(panel,20);
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);detailCol=col();detailCol.setPadding(u(5),u(4),u(5),u(5));scroll.addView(detailCol);panel.addView(scroll,new LinearLayout.LayoutParams(0,M,1));setDetail();syncRail();
    }
    void syncRail(){for(int i=0;i<3;i++){View v=targets.get("cat"+i);if(v!=null){v.setSelected(state.group==i);focusStyle(v,(TextView)v,v.hasFocus(),state.group==i);}}}
    void showGroup(int k,boolean enter){state.group=k;state.detail=enter;setDetail();View v=targets.get(enter?"opt0":"cat"+k);if(v!=null)v.requestFocus();syncRail();}
    void setDetail(){if(detailCol==null)return;for(int i=0;i<7;i++)targets.remove("opt"+i);detailCol.removeAllViews();heading(detailCol,cats()[state.group],24);space(detailCol,13);
        switch(state.group){
        case 0:
            action(0,s("Palette","Палитра"),tones()[tone],()->{tone=(tone+1)%3;pref.edit().putInt("tone",tone).apply();restore="opt0";render();});
            action(1,s("Focus motion","Анимация фокуса"),still?s("Reduced","Снижена"):s("Standard","Обычная"),()->{still=!still;pref.edit().putBoolean("still",still).apply();restore="opt1";render();});
            action(2,s("Clock","Часы на экране"),pref.getBoolean("clock",true)?s("Visible","Видно"):s("Hidden","Скрыто"),()->{pref.edit().putBoolean("clock",!pref.getBoolean("clock",true)).apply();restore="opt2";render();});break;
        case 1:
            action(0,s("Installed apps","Установленные приложения"),s("Open","Открыть"),()->route(Screen.APPS,apps.isEmpty()?"tabApps":"app0"));
            action(1,s("Pin apps to Home","Закрепить на главной"),s("Choose","Выбрать"),()->{state.open(Screen.APPS);choosingPin=true;restore=apps.isEmpty()?"tabApps":"app0";render();});
            action(2,s("Manage apps","Управление приложениями"),s("Android TV","Android TV"),()->system(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));break;
        default:
            action(0,"VPN",desk.net.read().vpnText(),()->desk.net.open(()->{},this::render));
            action(1,s("Inputs and controls","Входы и управление"),s("Open","Открыть"),this::atelierInputs);
            action(2,s("Launcher settings","Все настройки лаунчера"),s("Open","Открыть"),this::atelierAdvanced);
            action(3,s("Classic interface","Классический интерфейс"),s("Open","Открыть"),()->atelierClassic(true));
            action(5,s("Profile","Профиль"),String.valueOf(desk.hub.profile()+1),()->UnvrslHub.chooseProfile(this,()->{restore="opt5";render();}));
            action(4,s("Device settings","Настройки телевизора"),"Android TV",()->system(Settings.ACTION_SETTINGS));}
    }
    void action(int n,String name,String value,Runnable run){LinearLayout box=row();box.setPadding(u(14),0,u(14),0);TextView title=txt(name,16,PAPER,true);box.addView(title,new LinearLayout.LayoutParams(0,W,1));TextView val=txt(value,14,MUTED,false);box.addView(val);
        String id="opt"+n;control(box,id,title,false,run);box.setContentDescription(name+", "+value);
        box.setOnFocusChangeListener((v,on)->{focusStyle(box,title,on,false);val.setTextColor(on?INK:MUTED);if(on)state.detail=true;});
        box.setOnKeyListener((v,key,e)->{if(key==KeyEvent.KEYCODE_DPAD_LEFT && e.getAction()==KeyEvent.ACTION_DOWN){state.detail=false;targets.get("cat"+state.group).requestFocus();return true;}return false;});
        detailCol.addView(box,lp(M,43));space(detailCol,7);
    }
    void system(String key){try{startActivity(new Intent(key));}catch(RuntimeException e){Toast.makeText(this,s("Not available on this TV","Недоступно на этом ТВ"),Toast.LENGTH_SHORT).show();}}
    /** TV rows are semantic. Never let geometric FocusFinder wrap from a header edge into a widget. */
    boolean atelierDispatch(KeyEvent e){
        int k=e.getKeyCode();
        if(k!=KeyEvent.KEYCODE_DPAD_LEFT&&k!=KeyEvent.KEYCODE_DPAD_RIGHT&&k!=KeyEvent.KEYCODE_DPAD_UP&&k!=KeyEvent.KEYCODE_DPAD_DOWN)return super.dispatchKeyEvent(e);
        View here=getCurrentFocus();if(here==null || !(here.getTag() instanceof String))return super.dispatchKeyEvent(e);
        String id=(String)here.getTag(),next=null;boolean left=k==KeyEvent.KEYCODE_DPAD_LEFT,right=k==KeyEvent.KEYCODE_DPAD_RIGHT,up=k==KeyEvent.KEYCODE_DPAD_UP;
        String[] tabs={"tabHome","tabApps","tabSettings"};
        if(id.startsWith("tab")){
            int n=Arrays.asList(tabs).indexOf(id);
            if(n>=0 && (left||right))next=tabs[AtelierState.limit(n+(right?1:-1),0,2)];
            else if(up)next=id;
            else if(state.screen==Screen.HOME)next="primary";
            else if(state.screen==Screen.SETTINGS)next="cat"+state.group;
            else if(state.screen==Screen.DESK)next="deskMain";
            else if(state.screen==Screen.APPS)next=apps.isEmpty()?"deviceApps":"app0";
        } else if(state.screen==Screen.HOME){
            ArrayList<String> dock=new ArrayList<>();for(int n=0;n<4;n++)if(targets.containsKey("dock"+n))dock.add("dock"+n);dock.add("all");
            int n=dock.indexOf(id);
            if(id.equals("primary"))next=up?"tabHome":(left||right)?id:dock.get(0);
            else if(n>=0)next=up?"primary":(left||right)?dock.get(AtelierState.limit(n+(right?1:-1),0,dock.size()-1)):"tool"+Math.min(n,3);
            else if(id.startsWith("tool")){
                int t=id.charAt(4)-'0';next=up?dock.get(Math.min(t,dock.size()-1)):(left||right)?"tool"+AtelierState.limit(t+(right?1:-1),0,3):id;
            }
        }
        if(next!=null&&targets.containsKey(next)){if(e.getAction()==KeyEvent.ACTION_DOWN&&!id.equals(next))targets.get(next).requestFocus();return true;}
        return super.dispatchKeyEvent(e);
    }
    void atelierBack(){if(choosingPin && state.screen==Screen.APPS){choosingPin=false;state.open(Screen.SETTINGS);state.group=1;state.detail=true;restore="opt1";render();return;}if(state.back()){restore=state.screen==Screen.SETTINGS?"cat"+state.group:lastHome;render();}else if(state.screen==Screen.WELCOME){atelierClassic(false);}}
}
