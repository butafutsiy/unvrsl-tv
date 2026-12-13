package com.gathin.tvhome;

import android.content.Context;
import android.media.AudioManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Foreground launcher volume HUD. Never overlays third-party apps or claims to control fixed HDMI volume. */
final class VolumeHud {
    private final FrameLayout root;
    private final AudioManager audio;
    private final Context context;
    private LinearLayout panel;
    private TextView label;
    private ProgressBar bar;
    private final Runnable hide=this::remove;
    private final Runnable refresh=this::show;
    private void remove(){if(panel!=null){root.removeView(panel);panel=null;label=null;bar=null;}}
    VolumeHud(Context c,FrameLayout root){context=c;this.root=root;audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);}
    private int dp(int v){return Math.round(v*context.getResources().getDisplayMetrics().density);}
    boolean adjust(int direction){
        if(audio==null||audio.isVolumeFixed())return false;
        try{audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,direction,0);}
        catch(RuntimeException e){return false;}
        root.removeCallbacks(refresh);root.postDelayed(refresh,100);return true;
    }
    private void show(){
        if(audio==null||!root.isAttachedToWindow())return;
        int maximum,current;boolean muted;
        try{maximum=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);current=audio.getStreamVolume(AudioManager.STREAM_MUSIC);muted=audio.isStreamMute(AudioManager.STREAM_MUSIC);}
        catch(RuntimeException e){return;}
        if(maximum<=0)return;
        if(panel==null){
            panel=new LinearLayout(context);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(20),dp(13),dp(20),dp(13));
            panel.setFocusable(false);panel.setClickable(false);
            panel.setBackground(new AdaptiveGlass.Surface(panel,root,Math.max(75,new SceneSettings(context).glass()),dp(22)));
            label=new TextView(context);label.setTextColor(0xfff7f7fa);label.setTextSize(15);label.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
            panel.addView(label,new LinearLayout.LayoutParams(-1,-2));
            bar=new ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xfff7f7fa));bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff64646c));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(9));p.topMargin=dp(8);panel.addView(bar,p);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(220),-2,Gravity.TOP|Gravity.RIGHT);lp.setMargins(0,dp(22),dp(28),0);
            root.addView(panel,lp);
        }
        panel.bringToFront();label.setText(muted||current==0?"Звук выключен":"Громкость  "+Math.round(current*100f/maximum)+"%");
        bar.setMax(maximum);bar.setProgress(muted?0:current);root.removeCallbacks(hide);root.postDelayed(hide,1800);
    }
    void close(){root.removeCallbacks(refresh);root.removeCallbacks(hide);hide.run();}
}