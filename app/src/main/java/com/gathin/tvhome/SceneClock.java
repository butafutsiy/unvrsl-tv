package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** Bounded, non-focusable information layout. The upstream app grid is never reparented. */
final class SceneClock {
    private final Activity activity;
    private final FrameLayout root;
    private final SceneSettings settings;
    private final HubData data;
    private final SharedPreferences preferences;
    private final LinearLayout layer,clockBox,mainRow,bottom;
    private final View oledBackground;
    private final TextClock clock,date;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->schedule();
    private final Runnable redraw=()->render();
    private int step;
    private String renderedLayout="";
    boolean scheduleChanged(){return !settings.layout().equals(renderedLayout);}
    private boolean running,timeValid=true;
    private final Runnable tick=new Runnable(){public void run(){
        if(!running)return;
        int[][] offsets={{0,0},{4,0},{4,4},{0,4},{-4,4},{-4,0},{-4,-4},{0,-4},{4,-4}};
        int[] p=offsets[++step%offsets.length];clockBox.setTranslationX(p[0]);clockBox.setTranslationY(p[1]);handler.postDelayed(this,90000);
    }};
    SceneClock(Activity a,FrameLayout root,String format){
        activity=a;this.root=root;settings=new SceneSettings(a);data=new HubData(a);
        preferences=a.getSharedPreferences("unvrsl_hub",Context.MODE_PRIVATE);
        oledBackground=new View(a);oledBackground.setBackgroundColor(Color.BLACK);
        oledBackground.setTag("unvrsl_fixed_wallpaper");oledBackground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        View scrim=root.findViewById(R.id.heroScrim);
        root.addView(oledBackground,Math.max(0,root.indexOfChild(scrim)+1),new FrameLayout.LayoutParams(-1,-1));
        layer=new LinearLayout(a);layer.setOrientation(LinearLayout.VERTICAL);layer.setGravity(Gravity.CENTER_HORIZONTAL);
        layer.setFocusable(false);layer.setClickable(false);
        mainRow=new LinearLayout(a);mainRow.setGravity(Gravity.CENTER_VERTICAL);mainRow.setOrientation(LinearLayout.HORIZONTAL);
        bottom=new LinearLayout(a);bottom.setGravity(Gravity.CENTER);bottom.setOrientation(LinearLayout.HORIZONTAL);
        clockBox=new LinearLayout(a);clockBox.setOrientation(LinearLayout.VERTICAL);clockBox.setGravity(Gravity.CENTER);
        clock=new DepthTextClock(a,root,settings);clock.setFormat12Hour("h:mm a");clock.setFormat24Hour("HH:mm");
        if("12".equals(format))clock.setFormat24Hour("h:mm a");
        if("24".equals(format))clock.setFormat12Hour("HH:mm");
        clock.setTypeface(LocalClockFont.face(activity,settings.font()));clock.setTextColor(Color.WHITE);
        clock.setIncludeFontPadding(false);clock.setSingleLine(true);clock.setGravity(Gravity.CENTER);
        clock.setShadowLayer(5,0,2,0x66000000);
        date=new TextClock(a);date.setFormat12Hour("EEEE, d MMMM");date.setFormat24Hour("EEEE, d MMMM");date.setTextColor(0xffe6edf2);date.setTextSize(18);date.setGravity(Gravity.CENTER);
        date.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));date.setLetterSpacing(.035f);date.setIncludeFontPadding(false);
        clock.setLetterSpacing(-.045f);
        date.setSingleLine(true);date.setEllipsize(android.text.TextUtils.TruncateAt.END);
        clockBox.addView(date,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams timeParams=new LinearLayout.LayoutParams(-1,-2);timeParams.topMargin=dp(3);clockBox.addView(clock,timeParams);
        LinearLayout.LayoutParams underParams=new LinearLayout.LayoutParams(-1,-2);underParams.topMargin=dp(8);clockBox.addView(bottom,underParams);
        float height=a.getResources().getConfiguration().screenHeightDp;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,dp((int)(height*.48f)),Gravity.TOP);
        lp.setMargins(dp(52),dp((int)Math.max(54,height*.14f)),dp(52),0);
        // Added after the native layout; no touch or focus target overlays the app grid.
        root.addView(layer,lp);
        layer.addView(mainRow,new LinearLayout.LayoutParams(-1,0,1));
        // Under-clock widgets stay inside the clock column, not in a separate full-width row.
        render();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private void schedule(){handler.removeCallbacks(redraw);handler.post(redraw);}
    private LinearLayout zone(){LinearLayout z=new LinearLayout(activity);z.setOrientation(LinearLayout.VERTICAL);z.setGravity(Gravity.CENTER_VERTICAL);return z;}
    private TextView widget(String key,int p,boolean bottomRow){
        TextView t=new TextView(activity);
        int i=SceneSettings.index(key,ScenePolicy.KEYS);
        t.setText(ScenePolicy.NAMES[i]+"\n"+data.summary(p,key));
        t.setTextColor(Color.WHITE);t.setTextSize((bottomRow?15:17)*data.sizeFactor(p,key));t.setIncludeFontPadding(false);
        t.setMaxLines(bottomRow?4:4);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(13),dp(8),dp(13),dp(8));t.setShadowLayer(3,0,1,0x77000000);
        String style=data.style(p,key);
        if("glass".equals(style))t.setBackground(new AdaptiveGlass.Surface(t,root,settings.glass(),dp(18)));
        else if("solid".equals(style)){
            GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(18));bg.setColor(0xff29292e);
            bg.setStroke(dp(1),0x38ffffff);t.setBackground(bg);
        }
        return t;
    }
    private void render(){
        mainRow.removeAllViews();bottom.removeAllViews();
        if(bottom.getParent()!=clockBox){
            if(bottom.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)bottom.getParent()).removeView(bottom);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(8);clockBox.addView(bottom,p);
        }
        if(clockBox.getParent() instanceof LinearLayout)((LinearLayout)clockBox.getParent()).removeView(clockBox);
        int p=data.profile();String layout=settings.layout();renderedLayout=layout;
        boolean oled="oled".equals(layout);
        oledBackground.setVisibility(oled?View.VISIBLE:View.GONE);root.setTag(R.id.unvrsl_oled_mode,oled);
        clock.setTextColor(oled?0xffb0b0b0:Color.WHITE);date.setTextColor(oled?0xff8a8a8a:0xffe6edf2);
        LinearLayout left=zone(),right=zone();
        for(String key:ScenePolicy.KEYS){
            String z=data.zone(p,key,layout);
            if(!ScenePolicy.home(z))continue;
            TextView t=widget(key,p,"bottom".equals(z));
            LinearLayout.LayoutParams lp="bottom".equals(z)?new LinearLayout.LayoutParams(0,-2,data.sizeFactor(p,key)):new LinearLayout.LayoutParams(-1,0,data.sizeFactor(p,key));
            lp.setMargins(dp(3),dp(3),dp(3),dp(3));
            ("left".equals(z)?left:"right".equals(z)?right:bottom).addView(t,lp);
        }
        boolean custom=replacesHeader(),hasLeft=left.getChildCount()>0,hasRight=right.getChildCount()>0;
        String anchor=ScenePolicy.anchor(layout,settings.position());
        if(custom){
            float screen=activity.getResources().getConfiguration().screenWidthDp,height=activity.getResources().getConfiguration().screenHeightDp;
            int nominal="ambient".equals(layout)?48:"compact".equals(layout)?88:"oled".equals(layout)?78:layout.startsWith("studio")?110:145;
            boolean balanced="center".equals(anchor)&&(hasLeft||hasRight);
            float widthShare=hasLeft&&hasRight||balanced?.40f:hasLeft||hasRight?.58f:1f;
            float size=Math.min(nominal*settings.size()/100f,Math.min(height*(bottom.getChildCount()>0?.19f:.31f),screen*widthShare*.20f));
            date.setTextSize(Math.max(14,Math.min(22,size*.17f)));
            bottom.setGravity(Gravity.CENTER);
            clock.setTextSize(size);clockBox.setVisibility(timeValid?View.VISIBLE:View.INVISIBLE);
            // Put clock on the requested side; the occupied widget columns stay distinct.
            if("left".equals(anchor))mainRow.addView(clockBox,new LinearLayout.LayoutParams(0,-1,hasLeft||hasRight?1.5f:1));
            if(hasLeft)mainRow.addView(left,new LinearLayout.LayoutParams(0,-1,1));
            else if(balanced)mainRow.addView(new View(activity),new LinearLayout.LayoutParams(0,-1,1));
            if("center".equals(anchor))mainRow.addView(clockBox,new LinearLayout.LayoutParams(0,-1,1.5f));
            if(hasRight)mainRow.addView(right,new LinearLayout.LayoutParams(0,-1,1));
            else if(balanced)mainRow.addView(new View(activity),new LinearLayout.LayoutParams(0,-1,1));
            if("right".equals(anchor))mainRow.addView(clockBox,new LinearLayout.LayoutParams(0,-1,hasLeft||hasRight?1.5f:1));
            int align="left".equals(anchor)?Gravity.LEFT:"right".equals(anchor)?Gravity.RIGHT:Gravity.CENTER_HORIZONTAL;
            clockBox.setGravity(align|Gravity.CENTER_VERTICAL);
            clock.setGravity(align);date.setGravity(align);
            // The under-clock strip uses the same horizontal anchor as the clock.
            if(!hasLeft&&!hasRight){
                int maxWidth=dp((int)(screen*.68f));
                LinearLayout.LayoutParams strip=(LinearLayout.LayoutParams)bottom.getLayoutParams();
                strip.width=Math.max(dp(80),Math.min(maxWidth,dp((int)(screen-104))));strip.gravity=align;bottom.setLayoutParams(strip);
            }else{
                LinearLayout.LayoutParams strip=(LinearLayout.LayoutParams)bottom.getLayoutParams();strip.width=-1;strip.gravity=align;bottom.setLayoutParams(strip);
            }
        }else{
            if(hasLeft)mainRow.addView(left,new LinearLayout.LayoutParams(0,-1,1));
            // Native header is separate; keep its widget strip centered rather than left aligned.
            if(bottom.getChildCount()>0){
                clockBox.removeView(bottom);
                mainRow.addView(bottom,new LinearLayout.LayoutParams(0,-2,1.5f));
            }else mainRow.addView(new View(activity),new LinearLayout.LayoutParams(0,-1,1));
            if(hasRight)mainRow.addView(right,new LinearLayout.LayoutParams(0,-1,1));
        }
        bottom.setVisibility(bottom.getChildCount()>0?View.VISIBLE:View.GONE);
        layer.setVisibility(custom||hasLeft||hasRight||bottom.getChildCount()>0?View.VISIBLE:View.GONE);
    }
    void refreshAppearance(){
        String format=activity.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE).getString(Config.CLOCK_FORMAT_KEY,"system");
        clock.setFormat12Hour("24".equals(format)?"HH:mm":"h:mm a");
        clock.setFormat24Hour("12".equals(format)?"h:mm a":"HH:mm");
        clock.setTypeface(LocalClockFont.face(activity,settings.font()));
        handler.removeCallbacks(tick);clockBox.setTranslationX(0);clockBox.setTranslationY(0);
        render();
        if(running&&"oled".equals(settings.layout()))handler.postDelayed(tick,90000);
    }
    boolean replacesHeader(){return !"native".equals(settings.layout());}
    void setTimeValid(boolean v){timeValid=v;clockBox.setVisibility(v?View.VISIBLE:View.INVISIBLE);}
    void start(){
        if(running)return;running=true;preferences.registerOnSharedPreferenceChangeListener(listener);render();
        if("oled".equals(settings.layout()))handler.postDelayed(tick,90000);
    }
    void stop(){running=false;preferences.unregisterOnSharedPreferenceChangeListener(listener);handler.removeCallbacks(tick);handler.removeCallbacks(redraw);clockBox.setTranslationX(0);clockBox.setTranslationY(0);}
}
