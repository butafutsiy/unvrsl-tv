package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** The same control grid is used on Home and in the translucent Settings activity. */
final class GlassDeck extends FrameLayout {
    private final Activity host;
    private final View home;
    private final Runnable close;
    private final LinearLayout body;
    private final int height;
    private final HubNetwork network;
    private final TextView vpn,ram,sound,connection;
    private final View first;
    private final Runnable refresh=new Runnable(){
        public void run(){
            if(!isAttachedToWindow())return;
            update();postDelayed(this,5000);
        }
    };
    GlassDeck(Activity a,View root,Runnable dismiss,Runnable inputs,Runnable phone,Runnable settings,Runnable apps){
        super(a);host=a;home=root;close=dismiss;network=new HubNetwork(a);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0x22060c18,0xb0131b2a}));
        setOnClickListener(v->close.run());
        body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);body.setClipToPadding(false);
        int h=getResources().getConfiguration().screenHeightDp;
        height=Math.min(75,(h-42)/5);
        LayoutParams params=new LayoutParams(dp(Math.min(404,getResources().getConfiguration().screenWidthDp-42)),-2,Gravity.END|Gravity.CENTER_VERTICAL);
        params.setMarginEnd(dp(22));addView(body,params);
        LinearLayout row=row();
        connection=tile(row,R.drawable.hub_wifi,"Сеть",()->system(Settings.ACTION_WIFI_SETTINGS));
        first=row.getChildAt(0);
        tile(row,R.drawable.hub_bluetooth,"Bluetooth",()->system(Settings.ACTION_BLUETOOTH_SETTINGS)).setText("Устройства");
        row=row();
        ram=tile(row,R.drawable.deck_memory,"Память",()->PerformanceMode.diagnostics(a));
        sound=tile(row,R.drawable.deck_sound,"Звук",()->system(Settings.ACTION_SOUND_SETTINGS));
        row=row();
        vpn=tile(row,R.drawable.hub_shield,"VPN",()->network.toggle(close,this::update));
        row.getChildAt(0).setOnLongClickListener(v->{network.open(close,this::update);return true;});
        tile(row,R.drawable.ic_picture,"Изображение",()->launch(SystemSettings.displayIntent(host))).setText("Параметры ТВ");
        row=row();
        tile(row,R.drawable.deck_moon,"Заставка",()->launch(new Intent(a,ClockActivity.class))).setText("Открыть часы");
        tile(row,R.drawable.hub_tv,"Телевизор",()->system(Settings.ACTION_SETTINGS)).setText("Настройки ТВ");
        row=row();
        square(row,R.drawable.ic_input,"Входы",inputs);
        if(phone!=null)square(row,R.drawable.hub_phone,"Телефон",phone);
        else square(row,R.drawable.ic_home_settings,"Главный экран",()->a.startActivity(new Intent(a,MainActivity.class)));
        square(row,R.drawable.hub_settings,"Настройки лаунчера",settings);
        square(row,R.drawable.ic_apps,"Приложения",apps);
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(host);r.setClipChildren(false);body.addView(r,new LinearLayout.LayoutParams(-1,dp(height)));return r;
    }
    private void update(){
        HubNetwork.State state=network.read();
        connection.setText(state.internet());
        vpn.setText(!state.known?"Нет данных":state.vpn?"Подключён":"Отключён");
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        ActivityManager manager=host.getSystemService(ActivityManager.class);
        if(manager!=null)manager.getMemoryInfo(info);
        ram.setText(info.totalMem>0?Math.round(100.0*(1-info.availMem/(double)info.totalMem))+"% занято":"Диагностика");
        AudioManager audio=host.getSystemService(AudioManager.class);
        int max=audio==null?0:audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        sound.setText(max<=0||audio.isVolumeFixed()?"Настройки":Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC)*100f/max)+"%");
    }
    private TextView label(int size){
        TextView t=new TextView(host);t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,size);t.setIncludeFontPadding(false);return t;
    }
    private TextView tile(LinearLayout row,int icon,String title,Runnable run){
        return control(row,icon,title,run,false);
    }
    private void square(LinearLayout row,int icon,String title,Runnable action){
        control(row,icon,title,()->{close.run();action.run();},true);
    }
    private TextView control(LinearLayout row,int icon,String title,Runnable run,boolean small){
        LinearLayout box=new LinearLayout(host);box.setGravity(small?Gravity.CENTER:Gravity.CENTER_VERTICAL);
        int pad=dp(small?0:14);box.setPadding(pad,0,pad,0);
        ImageView glyph=new ImageView(host);glyph.setImageResource(icon);
        box.addView(glyph,new LinearLayout.LayoutParams(dp(23),dp(23)));
        TextView main=label(16),detail=label(13);main.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));main.setText(title);
        if(!small){
            LinearLayout copy=new LinearLayout(host);copy.setOrientation(LinearLayout.VERTICAL);copy.setPadding(dp(11),0,0,0);
            copy.addView(main);copy.addView(detail);box.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        }else box.setContentDescription(title);
        int radius=dp(small?18:40);
        GradientDrawable shade=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xb94f6076,0xc5314056});
        shade.setCornerRadius(radius);shade.setStroke(dp(1),0x6affffff);
        android.graphics.drawable.Drawable surface=home==null?shade:new AdaptiveGlass.Surface(box,home,Math.max(55,new SceneSettings(host).glass()),radius);
        box.setFocusable(true);box.setOnClickListener(v->run.run());
        View.OnFocusChangeListener focus=(v,on)->{
            GradientDrawable white=new GradientDrawable();white.setColor(0xfff6f9ff);white.setCornerRadius(radius);
            v.setBackground(on?white:surface);
            glyph.setColorFilter(on?0xff152339:0xffe6f3ff);
            main.setTextColor(on?0xff101928:Color.WHITE);detail.setTextColor(on?0xff445266:0xffe1e9f4);
        };
        focus.onFocusChange(box,false);box.setOnFocusChangeListener(focus);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(dp(4),dp(4),dp(4),dp(4));row.addView(box,lp);
        return detail;
    }
    private void system(String action){launch(SystemSettings.intent(host,action));}
    private void launch(Intent i){
        close.run();
        try{host.startActivity(i);}catch(RuntimeException e){Toast.makeText(host,R.string.not_available,Toast.LENGTH_SHORT).show();}
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();post(refresh);first.requestFocus();}
    @Override protected void onDetachedFromWindow(){removeCallbacks(refresh);super.onDetachedFromWindow();}
}
