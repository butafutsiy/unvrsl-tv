package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** Independent clock presentation; app-grid layout and focus are untouched. */
final class SceneClock {
    private final SceneSettings settings;
    private final LinearLayout layer;
    private final TextClock clock;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private int step;
    private boolean running;
    private final Runnable tick=new Runnable(){public void run(){
        if(!running)return;
        int[][] offsets={{0,0},{4,0},{4,4},{0,4},{-4,4},{-4,0},{-4,-4},{0,-4},{4,-4}};
        int[] p=offsets[++step%offsets.length];layer.setTranslationX(p[0]);layer.setTranslationY(p[1]);handler.postDelayed(this,90000);
    }};
    SceneClock(Activity a,FrameLayout root,String format){
        settings=new SceneSettings(a);
        layer=new LinearLayout(a);layer.setOrientation(LinearLayout.VERTICAL);layer.setGravity(Gravity.CENTER);
        layer.setFocusable(false);layer.setClickable(false);
        clock=new TextClock(a);clock.setFormat12Hour("h:mm");clock.setFormat24Hour("HH:mm");
        if("12".equals(format))clock.setFormat24Hour("h:mm a");
        if("24".equals(format))clock.setFormat12Hour("HH:mm");
        clock.setTypeface(Typeface.create(settings.font(),Typeface.NORMAL));clock.setTextColor(Color.WHITE);
        clock.setIncludeFontPadding(false);clock.setSingleLine(true);clock.setGravity(Gravity.CENTER);
        clock.setShadowLayer(5,0,2,0x66000000);
        TextClock date=new TextClock(a);date.setFormat12Hour("EEEE, d MMMM");date.setFormat24Hour("EEEE, d MMMM");date.setTextColor(0xffe6edf2);date.setTextSize(15);date.setGravity(Gravity.CENTER);
        String scene=settings.layout(),pos=settings.position();
        int anchor="studio_left".equals(scene)?Gravity.RIGHT:"studio_right".equals(scene)?Gravity.LEFT:"ambient".equals(scene)?Gravity.RIGHT:Gravity.CENTER_HORIZONTAL;
        if(!"auto".equals(pos))anchor="left".equals(pos)?Gravity.LEFT:"right".equals(pos)?Gravity.RIGHT:Gravity.CENTER_HORIZONTAL;
        float screen=a.getResources().getConfiguration().screenWidthDp;
        float height=a.getResources().getConfiguration().screenHeightDp;
        int nominal="ambient".equals(scene)?48:"compact".equals(scene)?88:"oled".equals(scene)?78:("studio_left".equals(scene)||"studio_right".equals(scene))?110:145;
        float size=Math.min(nominal*settings.size()/100f,Math.min(height*.30f,screen*.21f));
        clock.setTextSize(size);layer.addView(date);layer.addView(clock);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,anchor|Gravity.TOP);
        float density=a.getResources().getDisplayMetrics().density;
        lp.setMargins((int)(48*density),(int)(Math.max(45,height*.16f)*density),(int)(48*density),0);
        // Keep above background but behind the focusable native home controls.
        root.addView(layer,Math.min(4,root.getChildCount()),lp);
        layer.setVisibility(replacesHeader()?View.VISIBLE:View.GONE);
    }
    boolean replacesHeader(){return !"native".equals(settings.layout());}
    void setTimeValid(boolean v){layer.setVisibility(v&&replacesHeader()?View.VISIBLE:View.GONE);}
    void start(){if(!"oled".equals(settings.layout())||running)return;running=true;handler.postDelayed(tick,90000);}
    void stop(){running=false;handler.removeCallbacks(tick);layer.setTranslationX(0);layer.setTranslationY(0);}
}
