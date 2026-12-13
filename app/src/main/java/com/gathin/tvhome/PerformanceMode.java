package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Debug;
import android.os.Build;
import android.os.SystemClock;
import java.util.Locale;

final class PerformanceMode {
    static final String KEY="unvrsl_performance_mode";
    private static volatile long firstFrame=-1;
    private PerformanceMode(){}
    static String mode(Context c){String v=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE).getString(KEY,"normal");return "light".equals(v)||"auto".equals(v)?v:"normal";}
    static boolean low(Context c){
        if(StartupGuard.active(c))return true;
        String mode=mode(c);if("light".equals(mode))return true;if(!"auto".equals(mode))return false;
        ActivityManager m=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);return m!=null&&m.isLowRamDevice();
    }
    static int[] limit(int w,int h,boolean low){
        if(!low||w<=0||h<=0)return new int[]{w,h};
        double scale=Math.min(1.0,Math.min(1920.0/w,1080.0/h));
        return new int[]{Math.max(1,(int)Math.round(w*scale)),Math.max(1,(int)Math.round(h*scale))};
    }
    static void frame(long start){firstFrame=Math.max(0,SystemClock.elapsedRealtime()-start);}
    static void open(Activity a,Runnable changed){
        String[] keys={"normal","auto","light"},names={"Стандартный","Авто (по классу памяти Android)","Облегчённый"};
        new AlertDialog.Builder(a).setTitle("Режим производительности")
            .setSingleChoiceItems(names,SceneSettings.index(mode(a),keys),(d,i)->{
                a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE).edit().putString(KEY,keys[i]).apply();
                d.dismiss();changed.run();
            }).setNegativeButton("Отмена",null).show();
    }
    static void diagnostics(Activity a){
        AlertDialog loading=new AlertDialog.Builder(a).setTitle("Диагностика UNVRSL TV").setMessage("Считываю память…").setNegativeButton("Закрыть",null).create();loading.show();
        new Thread(()->{
            ActivityManager m=(ActivityManager)a.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();if(m!=null)m.getMemoryInfo(info);
            Debug.MemoryInfo own=new Debug.MemoryInfo();Debug.getMemoryInfo(own);
            String frame=firstFrame<0?"Ещё не измерено":firstFrame+" мс";
            String message="Версия Android: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")"
                +"\nРежим: "+(low(a)?"Облегчённый": "Стандартный")
                +"\nПамять приложения (PSS): "+String.format(Locale.ROOT,"%.1f МБ",own.getTotalPss()/1024.0)
                +"\nДоступная RAM: "+info.availMem/1048576+" / "+info.totalMem/1048576+" МБ"
                +"\nОт onCreate до первого draw: "+frame
                +"\n\nЭто текущий снимок, не тест холодного запуска и не измерение FPS.";
            a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed()&&loading.isShowing())loading.setMessage(message);});
        },"unvrsl-diagnostics").start();
    }
}