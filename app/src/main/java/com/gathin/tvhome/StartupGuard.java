package com.gathin.tvhome;
import android.content.Context;
import android.content.SharedPreferences;

/** Counts real uncaught main-thread startup exceptions only, not process kills or ordinary recreation. */
final class StartupGuard implements Thread.UncaughtExceptionHandler {
    private static final String STORE="unvrsl_startup_guard";
    private final SharedPreferences p;
    private final Thread thread;
    private final Thread.UncaughtExceptionHandler previous;
    private StartupGuard(Context c){p=prefs(c);thread=Thread.currentThread();previous=thread.getUncaughtExceptionHandler();}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    static boolean active(Context c){return prefs(c).getBoolean("safe",false);}
    static int next(int count,long previous,long now){return now>=previous&&now-previous<=600000L?Math.min(3,count+1):1;}
    static StartupGuard begin(Context c){StartupGuard g=new StartupGuard(c);g.thread.setUncaughtExceptionHandler(g);return g;}
    @Override public void uncaughtException(Thread t,Throwable e){
        try{
            long now=System.currentTimeMillis();int count=next(p.getInt("crashes",0),p.getLong("last",0),now);
            p.edit().putInt("crashes",count).putLong("last",now).putBoolean("safe",p.getBoolean("safe",false)||count>=2).commit();
        }catch(Throwable ignored){}finally{
            if(previous!=null)previous.uncaughtException(t,e);
            else{android.os.Process.killProcess(android.os.Process.myPid());System.exit(10);}
        }
    }
    void finish(boolean drawn){
        if(thread.getUncaughtExceptionHandler()==this)thread.setUncaughtExceptionHandler(previous);
        if(drawn)p.edit().remove("crashes").remove("last").apply();
    }
    static void clear(Context c){
        prefs(c).edit().clear().commit();
        SharedPreferences p=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        p.edit().putLong(Config.SETTINGS_REVISION_KEY,p.getLong(Config.SETTINGS_REVISION_KEY,0)+1).apply();
    }
}