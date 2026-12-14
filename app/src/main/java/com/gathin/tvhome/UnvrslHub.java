package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.provider.Settings;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** A second viewport, not a popup over Home. No webview and no eager network activity. */
final class UnvrslHub {
    private final Activity activity;
    private final FrameLayout root;
    private final Runnable restore, launcherSettings, library, phone;
    private final HubData data;
    private final HubNetwork network;
    private TextView vpnButton, internetButton;
    private String vpnLabel(HubNetwork.State s){
        return "VPN\n"+(network.selected().isEmpty()?"Выбрать клиент":!s.known?"Нет данных":s.vpn?"Включён":"Выключен");
    }
    private String internetLabel(HubNetwork.State s){
        return (s.ethernet?"Ethernet":"Wi-Fi")+"\n"+(!s.known?"Нет данных":s.online?"В сети":s.wifi||s.ethernet?"Нет интернета":"Не подключено");
    }
    private void updateVpn(){
        if(page==null)return;
        HubNetwork.State s=network.read();
        if(vpnButton!=null){vpnButton.setText(vpnLabel(s));vpnButton.setActivated(s.known&&s.vpn);}
        if(internetButton!=null){internetButton.setText(internetLabel(s));internetButton.setActivated(s.known&&s.online);}
    }
    private View previousFocus;
    private final java.util.Set<String> pending=new java.util.HashSet<>();
    private final java.util.Map<String,TextView> visibleDetails=new java.util.HashMap<>();
    private final java.util.Map<String,Long> attempted=new java.util.HashMap<>();
    private final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean active;
    private final Runnable periodic=new Runnable(){public void run(){
        if(!active)return;
        refreshVisible();updateVpn();timer.postDelayed(this,60_000L);
    }};
    void start(){if(active)return;active=true;timer.postDelayed(periodic,2_000L);}
    void stop(){closeWeather();active=false;timer.removeCallbacks(periodic);}
    private void refreshVisible(){
        int p=data.profile();String layout=new SceneSettings(activity).layout();
        for(String key:KEYS){
            if("notes".equals(key))continue;
            String zone=data.zone(p,key,layout);
            if(ScenePolicy.home(zone)||"hub".equals(zone)&&(page!=null||"horizon".equals(layout)&&"weather".equals(key)))refresh(p,key,generation,visibleDetails.get(key));
        }
    }
    private final List<Layer> layers=new ArrayList<>();
    private final List<View> top=new ArrayList<>();
    private FrameLayout page;
    private int generation;
    private boolean moving, motion;
    private boolean consumeUp;
    private static final String[] PROFILES={"Основной","Семейный","Личный"};
    private static final String[] KEYS={"weather","notes","fx"};
    private static final String[] NAMES={"Погода","Заметки","Курсы валют"};
    private static final java.util.concurrent.ExecutorService IO=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final class Layer {
        final View view; final float y; final boolean focusable; final int focus;
        Layer(View v){view=v;y=v.getTranslationY();focusable=v.isFocusable();focus=v instanceof ViewGroup?((ViewGroup)v).getDescendantFocusability():0;}
        void block(){view.setFocusable(false);if(view instanceof ViewGroup)((ViewGroup)view).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);}
        void restore(){view.animate().cancel();view.setTranslationY(y);view.setFocusable(focusable);if(view instanceof ViewGroup)((ViewGroup)view).setDescendantFocusability(focus);}
    }
    UnvrslHub(Activity a, FrameLayout r, Runnable restore, Runnable launcherSettings, Runnable library,Runnable phone){
        activity=a;root=r;this.restore=restore;this.launcherSettings=launcherSettings;this.library=library;this.phone=phone;data=new HubData(a);network=new HubNetwork(a);
    }
    boolean isOpen(){return page!=null;}
    private int dp(int v){return Math.round(v*activity.getResources().getDisplayMetrics().density);}
    private static GradientDrawable bg(int color,int stroke,int radius,int px){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);if(stroke!=0)d.setStroke(px,stroke);return d;
    }
    private void ink(TextView t){
        t.setTextColor(activity.getColorStateList(R.color.deck_ink));
        t.setCompoundDrawableTintList(activity.getColorStateList(R.color.deck_ink));
    }
    private StateListDrawable card(View target){
        StateListDrawable d=new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed},bg(0xffccccd4,0,dp(22),dp(1)));
        d.addState(new int[]{android.R.attr.state_focused},bg(0xfff5f5fa,0,dp(22),dp(1)));
        d.addState(new int[]{android.R.attr.state_activated},bg(0xc73a3a40,0x8093c5ff,dp(22),dp(1)));
        d.addState(new int[]{},new AdaptiveGlass.Surface(target,root,new SceneSettings(activity).glass(),dp(22)));return d;
    }
    private TextView text(String s,int size,int color){
        TextView t=new TextView(activity);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);t.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));return t;
    }
    private GradientDrawable pageBackground(int strength){
        int top=Math.max(105,Math.min(185,105+strength/2)),bottom=Math.max(160,Math.min(225,160+strength/2));
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{(top<<24)|0x242426,(bottom<<24)|0x101012});
    }
    private void section(LinearLayout body,String title){
        TextView t=text(title,13,0xffc4c4cc);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setPadding(dp(6),dp(12),0,dp(6));body.addView(t);
    }
    private LinearLayout row(){LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);return r;}
    private void icon(TextView t,int res){
        if(res==0)return;
        android.graphics.drawable.Drawable drawable=activity.getDrawable(res);
        if(drawable==null)return;
        drawable=drawable.mutate();drawable.setBounds(0,0,dp(23),dp(23));
        t.setCompoundDrawablesRelative(drawable,null,null,null);t.setCompoundDrawablePadding(dp(9));
    }
    private TextView button(LinearLayout row,String id,String label,int glyph,boolean quick,Runnable action){
        TextView t=text(label,quick?15:16,Color.WHITE);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setFocusable(true);t.setClickable(true);t.setBackground(card(t));
        t.setPadding(dp(14),dp(8),dp(12),dp(8));icon(t,glyph);ink(t);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(quick?70:54),1);
        p.setMargins(dp(5),dp(5),dp(5),dp(5));row.addView(t,p);
        t.setTag("action:"+id);t.setOnClickListener(v->action.run());return t;
    }
    private void more(){
        String[] items={"Продолжить просмотр","Недавние приложения","Новости RSS","Полученные обои и APK","Виджеты","Профиль: "+PROFILES[data.profile()],"Все приложения","Состояние и уведомления","Spotify"};
        new AlertDialog.Builder(activity).setTitle("Дополнительно").setItems(items,(d,i)->{
            switch(i){
                case 0:WatchContinue.show(activity,()->close(false));break;
                case 1:RecentHistory.show(activity,()->close(false));break;
                case 2:NewsFeed.open(activity);break;
                case 3:PhoneTransfer.show(activity);break;
                case 4:WidgetSettings.open(activity,this::render);break;
                case 5:chooseProfile(activity,this::render);break;
                case 6:close(false);library.run();break;
                case 7:statusCenter();break;
                case 8:
                    SpotifyWidget music=new SpotifyWidget(activity,true,160);music.setPadding(dp(20),dp(16),dp(20),dp(12));
                    new AlertDialog.Builder(activity).setTitle("Сейчас играет").setView(music).setNegativeButton("Закрыть",null).show();break;
            }
        }).setNegativeButton("Назад",null).show();
    }
    private void statusCenter(){
        HubNetwork.State state=network.read();String update=OtaUpdate.available(activity);
        String message=state.internet()+"\n"+state.vpnText()+"\n"+(update.isEmpty()?"Нет подтверждённых новых обновлений":"Доступно обновление "+update)
            +"\n"+(StartupGuard.active(activity)?"Безопасный режим активен":"Обычный режим")
            +"\n\nПоказываются только события UNVRSL TV, не уведомления других приложений.";
        new AlertDialog.Builder(activity).setTitle("Состояние и уведомления").setMessage(message)
            .setPositiveButton("Обновления",(d,n)->OtaUpdate.menu(activity))
            .setNeutralButton("Диагностика сети",(d,n)->NetworkHealth.open(activity))
            .setNegativeButton("Закрыть",null).show();
    }
    void open(boolean animate){
        if(page!=null)return;
        previousFocus=activity.getCurrentFocus();
        motion=animate;generation++;moving=animate;
        for(int i=0;i<root.getChildCount();i++){
            View v=root.getChildAt(i);int id=v.getId();
            if("unvrsl_fixed_wallpaper".equals(v.getTag())||id==R.id.sky||id==R.id.ambient||id==R.id.heroArt||id==R.id.heroScrim)continue;
            Layer l=new Layer(v);layers.add(l);l.block();
        }
        page=new FrameLayout(activity);
        int strength=new SceneSettings(activity).glass();
        page.setBackground(pageBackground(strength));
        root.addView(page,new FrameLayout.LayoutParams(-1,-1));
        render();
        float h=Math.max(1,root.getHeight());page.setTranslationY(animate?h:0);
        for(Layer l:layers){if(animate)l.view.animate().translationY(l.y-h).setDuration(220).start();else l.view.setTranslationY(l.y-h);}
        if(animate){FrameLayout opened=page;page.animate().translationY(0).setDuration(220).withEndAction(()->{if(page==opened)moving=false;}).start();}
    }
    void close(boolean animate){
        if(page==null||moving&&animate)return;
        generation++;
        final FrameLayout old=page;
        if(animate&&motion){
            moving=true;float h=Math.max(1,root.getHeight());
            for(Layer l:layers){l.view.animate().cancel();l.view.animate().translationY(l.y).setDuration(220).start();}
            old.animate().cancel();old.animate().translationY(h).setDuration(220).withEndAction(()->{if(page==old)finishClose();}).start();
        }else finishClose();
    }
    private void finishClose(){
        if(page==null)return;page.animate().cancel();root.removeView(page);page=null;moving=false;top.clear();visibleDetails.clear();vpnButton=null;internetButton=null;consumeUp=false;
        for(Layer l:layers)l.restore();layers.clear();
        View previous=previousFocus;previousFocus=null;
        if(previous==null||!previous.isAttachedToWindow()||!previous.isShown()||!previous.requestFocus())restore.run();
    }
    boolean handleKey(KeyEvent e){
        int code=e.getKeyCode();boolean down=e.getAction()==KeyEvent.ACTION_DOWN;
        if(moving)return true;
        if(code==KeyEvent.KEYCODE_BACK||code==KeyEvent.KEYCODE_ESCAPE){if(!down)close(true);return true;}
        if(code==KeyEvent.KEYCODE_DPAD_UP){
            if(consumeUp){if(!down){consumeUp=false;close(true);}return true;}
            if(down&&top.contains(activity.getCurrentFocus())){consumeUp=true;return true;}
        }
        return false;
    }
    void refreshAppearance(){
        if(sheet!=null&&(sheet.profile!=data.profile()||!sheet.cityName.equals(data.get(sheet.profile,"city"))))closeWeather();
        if(active&&page==null)refreshVisible();
        if(page==null||moving)return;
        int strength=new SceneSettings(activity).glass();
        page.setBackground(pageBackground(strength));
        render();
    }
    private void render(){
        if(page==null)return;
        Object prior=activity.getCurrentFocus()==null?null:activity.getCurrentFocus().getTag();
        page.removeAllViews();top.clear();visibleDetails.clear();final int profile=data.profile();final int ticket=++generation;
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(30),dp(18),dp(30),dp(14));
        scroll.addView(body,new FrameLayout.LayoutParams(-1,-2));page.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout header=row();header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=text("Центр управления",26,Color.WHITE);heading.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        TextView profileLabel=text(PROFILES[profile]+"  ·  ↑ Домой",13,0xffc4c4cc);
        header.addView(profileLabel,new LinearLayout.LayoutParams(-2,-2));
        body.addView(header);
        LinearLayout quick=row();
        HubNetwork.State state=network.read();
        vpnButton=button(quick,"vpn",vpnLabel(state),R.drawable.hub_shield,true,()->network.toggle(()->close(false),()->updateVpn()));
        vpnButton.setOnLongClickListener(v->{network.open(()->close(false),()->updateVpn());return true;});
        internetButton=button(quick,"internet",internetLabel(state),R.drawable.hub_wifi,true,()->system(Settings.ACTION_WIFI_SETTINGS));
        internetButton.setOnLongClickListener(v->{NetworkHealth.open(activity);return true;});
        button(quick,"bluetooth","Bluetooth\nНастройки",R.drawable.hub_bluetooth,true,()->system(Settings.ACTION_BLUETOOTH_SETTINGS));
        button(quick,"phone","Телефон\nПульт и дизайн",R.drawable.hub_phone,true,phone);
        body.addView(quick);for(int i=0;i<quick.getChildCount();i++)top.add(quick.getChildAt(i));
        updateVpn();
        LinearLayout widgets=row();boolean any=false;
        for(int i=0;i<KEYS.length;i++){
            final String key=KEYS[i];String zone=data.zone(profile,key,new SceneSettings(activity).layout());
            if(!"hub".equals(zone)){if(ScenePolicy.home(zone)&&!"notes".equals(key))refresh(profile,key,ticket,null);continue;}any=true;
            LinearLayout tile=new LinearLayout(activity);tile.setOrientation(LinearLayout.VERTICAL);tile.setFocusable(true);tile.setClickable(true);tile.setBackground(card(tile));tile.setPadding(dp(17),dp(13),dp(17),dp(12));
            String style=data.style(profile,key);
            if(!"glass".equals(style)){
                StateListDrawable surface=new StateListDrawable();
                surface.addState(new int[]{android.R.attr.state_focused},activity.getDrawable(R.drawable.editor_focus));
                surface.addState(new int[]{},bg("solid".equals(style)?0xff29292e:0x0018181b,0,dp(18),dp(1)));
                tile.setBackground(surface);
            }
            TextView title=text(NAMES[i],14,0xffc4c4cc);
            icon(title,key.equals("weather")?R.drawable.hub_weather:key.equals("notes")?R.drawable.hub_note:R.drawable.hub_rates);
            title.setDuplicateParentStateEnabled(true);ink(title);tile.addView(title);
            String saved=data.get(profile,key);
            String value=key.equals("notes")?TodoLists.summary(data,profile):
                key.equals("weather")?(data.get(profile,"city").isEmpty()?"Выбрать город":saved.isEmpty()?"Нет данных":data.summary(profile,key)):
                RateOptions.display(data,profile,false);
            TextView detail=text(value,Math.round((key.equals("weather")?22:key.equals("fx")?15:17)*data.sizeFactor(profile,key)),Color.WHITE);detail.setPadding(0,dp(8),0,0);detail.setMaxLines(5);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);detail.setAutoSizeTextTypeUniformWithConfiguration(12,Math.max(13,Math.round((key.equals("weather")?23:key.equals("fx")?16:18)*data.sizeFactor(profile,key))),1,android.util.TypedValue.COMPLEX_UNIT_DIP);
            if("fx".equals(key))detail.setText(RateOptions.styled(activity,value,15));
            detail.setDuplicateParentStateEnabled(true);ink(detail);tile.addView(detail,new LinearLayout.LayoutParams(-1,0,1));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(158),(key.equals("fx")?1.35f:1f)*data.sizeFactor(profile,key));p.setMargins(dp(5),dp(5),dp(5),dp(5));widgets.addView(tile,p);
            tile.setTag("widget:"+key);visibleDetails.put(key,detail);
            tile.setOnClickListener(v->{
                if(key.equals("notes")) TodoLists.open(activity,data,profile,this::render);
                else if(key.equals("weather")) showForecast(profile);
                else RateOptions.open(activity,data,profile,()->{attempted.remove(profile+":fx_fiat");attempted.remove(profile+":fx_crypto");render();});
            });
            if(!key.equals("notes"))refresh(profile,key,ticket,detail);
        }
        boolean spotifyVisible="hub".equals(data.zone(profile,"spotify",new SceneSettings(activity).layout()));
        if(any||spotifyVisible)section(body,"Виджеты");
        if(any)body.addView(widgets);
        if(spotifyVisible){
            SpotifyWidget music=new SpotifyWidget(activity,true,158);
            music.setTag("widget:spotify");music.setPadding(dp(16),dp(10),dp(16),dp(10));
            String style=data.style(profile,"spotify");
            if("glass".equals(style))music.setBackground(new AdaptiveGlass.Surface(music,root,new SceneSettings(activity).glass(),dp(22),0x42bd81));
            else if("solid".equals(style))music.setBackground(bg(0xff29292e,0x24ffffff,dp(22),dp(1)));
            LinearLayout.LayoutParams musicParams=new LinearLayout.LayoutParams(-1,dp(Math.max(144,Math.round(158*data.sizeFactor(profile,"spotify")))));musicParams.setMargins(dp(5),dp(5),dp(5),dp(5));body.addView(music,musicParams);
        }
        section(body,"Настройки");
        LinearLayout controls=row();
        button(controls,"screen","Экран",R.drawable.hub_settings,false,()->{close(false);if(activity instanceof MainActivity)((MainActivity)activity).openLiveEditor();});
        button(controls,"shell","UNVRSL TV",R.drawable.hub_settings,false,()->{close(false);launcherSettings.run();});
        button(controls,"android","Настройки ТВ",R.drawable.hub_tv,false,()->system(Settings.ACTION_SETTINGS));
        button(controls,"more","Дополнительно",R.drawable.hub_more,false,this::more);
        body.addView(controls);
        TextView hint=text("Удерживайте OK на VPN или сети, чтобы открыть параметры",12,0xffc4c4cc);
        hint.setPadding(dp(6),dp(5),0,0);body.addView(hint);
        View previous=prior==null?null:page.findViewWithTag(prior);
        if(previous==null||!previous.requestFocus())vpnButton.requestFocus();
    }
    private void refresh(int p,String key,int ticket,TextView detail){
        if("fx".equals(key)){refreshRates(p,false);refreshRates(p,true);return;}
        String city=data.get(p,"city");
        if(key.equals("weather")&&city.isEmpty()||key.equals("fx")&&data.get(p,"fx_optin").isEmpty())return;
        if(data.fresh(p,key,key.equals("weather")?1800000L:21600000L))return;
        final String requestKey=p+":"+key+":"+("weather".equals(key)?city:"");
        long now=android.os.SystemClock.elapsedRealtime();
        Long last=attempted.get(requestKey);
        if(last!=null&&now-last<60_000L)return;
        if(!pending.add(requestKey))return;
        if(attempted.size()>48)attempted.clear();
        attempted.put(requestKey,now);
        IO.execute(()->{
            String result=null;
            HubData.Forecast forecast=null;
            try{forecast=HubData.weather(city);result=forecast.current;}catch(Exception ignored){}
            final String value=result;
            final HubData.Forecast weather=forecast;
            activity.runOnUiThread(()->{
                pending.remove(requestKey);
                if(key.equals("weather")&&!city.equals(data.get(p,"city"))||key.equals("fx")&&data.get(p,"fx_optin").isEmpty())return;
                if(weather!=null)data.cacheWeather(p,weather);
                if(sheet!=null&&sheet.profile==p)sheet.render(false);
                if(page==null||data.profile()!=p)return;
                TextView current=visibleDetails.get(key);
                if(current==null)return;
                String old=data.get(p,key);
                current.setText(value!=null?value:old.isEmpty()?"Нет данных · нажмите для настройки":old+"\nКэш · нет сети");
            });
        });
    }
    private void refreshRates(int p,boolean crypto){
        if(data.get(p,"fx_optin").isEmpty()||!RateOptions.wants(data,p,crypto))return;
        String key=crypto?"fx_crypto":"fx_fiat",request=p+":"+key;
        if(data.fresh(p,key,crypto?RateOptions.CRYPTO_TTL:RateOptions.FIAT_TTL))return;
        long now=android.os.SystemClock.elapsedRealtime();Long last=attempted.get(request);
        if(last!=null&&now-last<60_000L||!pending.add(request))return;
        attempted.put(request,now);
        IO.execute(()->{
            String result=null;try{result=crypto?HubData.cryptoRates():HubData.fiatRates();}catch(Exception ignored){}
            final String value=result;activity.runOnUiThread(()->{
                pending.remove(request);
                if(data.get(p,"fx_optin").isEmpty())return;
                if(value!=null)data.cache(p,key,value);
                if(page!=null&&data.profile()==p){TextView v=visibleDetails.get("fx");if(v!=null)v.setText(RateOptions.styled(activity,RateOptions.display(data,p,false),15));}
            });
        });
    }
    private ForecastSheet sheet;
    private View returnFocus;
    private int priorDescendants;
    boolean weatherOpen(){return sheet!=null;}
    void closeWeather(){
        if(sheet==null)return;
        ((android.view.ViewGroup)sheet.getParent()).removeView(sheet);
        sheet=null;root.setDescendantFocusability(priorDescendants);
        if(returnFocus==null||!returnFocus.requestFocus())restore.run();
        returnFocus=null;
        if(activity instanceof MainActivity)((MainActivity)activity).restartIdleClock();
    }
    void openWeather(){showForecast(data.profile());}
    private void selectCity(int p){
        edit(activity,"Город",data.get(p,"city"),100,s->{
            if(data.profile()!=p)return;
            data.city(p,s);if(page!=null)render();
            if(!s.isEmpty())showForecast(p);
        });
    }
    private void showForecast(int p){
        if(sheet!=null||!(root.getParent() instanceof FrameLayout))return;
        if(data.get(p,"city").isEmpty()){selectCity(p);return;}
        returnFocus=activity.getCurrentFocus();priorDescendants=root.getDescendantFocusability();
        root.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        sheet=new ForecastSheet(activity,root,p,data,this::closeWeather,()->selectCity(p),()->loadSheet(p,true));
        ((FrameLayout)root.getParent()).addView(sheet,new FrameLayout.LayoutParams(-1,-1));
        if(activity instanceof MainActivity)((MainActivity)activity).restartIdleClock();
        loadSheet(p,false);
    }
    private void loadSheet(int p,boolean force){
        String request=p+":weather:"+data.get(p,"city");
        if(force||data.get(p,"report").isEmpty()){
            attempted.remove(request);data.invalidate(p,"weather");
        }
        refresh(p,"weather",generation,null);sheet.render(pending.contains(request));
    }
    private void system(String action){close(false);try{activity.startActivity(new Intent(action));}catch(Exception e){Toast.makeText(activity,"Недоступно на этом ТВ",Toast.LENGTH_SHORT).show();}}
    static void chooseProfile(Activity a,Runnable changed){
        HubData data=new HubData(a);
        new AlertDialog.Builder(a).setTitle("Профиль нижнего экрана").setSingleChoiceItems(PROFILES,data.profile(),(d,i)->{data.profile(i);d.dismiss();changed.run();}).setNegativeButton("Назад",null).show();
    }
    static void configure(Activity a,Runnable changed){WidgetSettings.open(a,changed);}
    private static void edit(Activity a,String label,String value,int max,java.util.function.Consumer<String> save){
        EditText input=new EditText(a);input.setText(value);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});input.setSingleLine(max<=100);if(max>100)input.setMinLines(3);
        new AlertDialog.Builder(a).setTitle(label).setView(input).setPositiveButton("Сохранить",(d,n)->save.accept(input.getText().toString().trim())).setNegativeButton("Отмена",null).show();
    }
}
