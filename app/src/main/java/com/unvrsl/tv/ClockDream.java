package com.unvrsl.tv;
import android.service.dreams.DreamService;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.graphics.Color;
import java.text.SimpleDateFormat;
import java.util.*;

public class ClockDream extends DreamService {
    private final Handler h=new Handler(Looper.getMainLooper());private TextView time;private FrameLayout frame;
    private final Runnable tick=new Runnable(){public void run(){if(time==null)return;Date now=new Date();time.setText(new SimpleDateFormat("HH:mm\nEEE, d MMMM",new Locale("ru","RU")).format(now));float dx=(float)Math.sin(System.currentTimeMillis()/90000.0)*frame.getWidth()*.16f,dy=(float)Math.cos(System.currentTimeMillis()/90000.0)*frame.getHeight()*.13f;time.setTranslationX(dx);time.setTranslationY(dy);h.postDelayed(this,15000);}};
    @Override public void onAttachedToWindow(){super.onAttachedToWindow();setInteractive(false);setFullscreen(true);setScreenBright(false);frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);time=new TextView(this);time.setTextColor(0xffaeb9c4);time.setTextSize(40);time.setGravity(Gravity.CENTER);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);frame.addView(time,lp);setContentView(frame);}
    @Override public void onDreamingStarted(){super.onDreamingStarted();h.removeCallbacks(tick);tick.run();}
    @Override public void onDreamingStopped(){h.removeCallbacks(tick);super.onDreamingStopped();}
    @Override public void onDetachedFromWindow(){h.removeCallbacks(tick);time=null;super.onDetachedFromWindow();}
}
