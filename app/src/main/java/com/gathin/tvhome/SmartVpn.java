package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Opt-in launcher app-start rules, not a system-wide kill switch or per-app traffic enforcement. */
final class SmartVpn {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("unvrsl_smart_vpn",Context.MODE_PRIVATE);}
    private static Set<String> selected(Context c){return new HashSet<>(prefs(c).getStringSet("apps",Collections.emptySet()));}
    private static boolean route(Context c){
        try{
            ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n=cm==null?null:cm.getActiveNetwork();NetworkCapabilities caps=n==null?null:cm.getNetworkCapabilities(n);
            return caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }catch(Exception e){return false;}
    }
    static void before(Context c,String pkg,Runnable launch){before(c,pkg,()->true,launch);}
    static void before(Context c,String pkg,BooleanSupplier permit,Runnable launch){
        if(!permit.getAsBoolean())return;
        if(!selected(c).contains(pkg)){launch.run();return;}
        if(!(c instanceof Activity))return;
        Activity a=(Activity)c;
        if(a.isFinishing()||a.isDestroyed())return;
        if(route(c)){launch.run();return;}
        HubNetwork net=new HubNetwork(a);
        if(!net.requestUp()){
            fallback(a,permit,launch,"Не удалось отправить команду VPN или проверить состояние сети.");return;
        }
        AlertDialog loading=new AlertDialog.Builder(a).setTitle("Smart VPN")
            .setMessage("Проверяю подключение перед запуском. Приложение ещё не открыто.")
            .setNegativeButton("Отмена",null).create();loading.show();
        Handler handler=new Handler(Looper.getMainLooper());long deadline=SystemClock.elapsedRealtime()+10000;
        handler.postDelayed(new Runnable(){public void run(){
            if(!loading.isShowing())return;
            if(a.isFinishing()||a.isDestroyed()||!permit.getAsBoolean()){loading.dismiss();return;}
            if(route(c)){loading.dismiss();launch.run();return;}
            if(SystemClock.elapsedRealtime()>=deadline){loading.dismiss();fallback(a,permit,launch,"Android не подтвердил VPN-маршрут UNVRSL TV.");return;}
            handler.postDelayed(this,450);
        }},450);
    }
    private static void fallback(Activity a,BooleanSupplier permit,Runnable launch,String message){
        if(a.isFinishing()||a.isDestroyed()||!permit.getAsBoolean())return;
        new AlertDialog.Builder(a).setTitle("VPN не подтверждён")
            .setMessage(message+"\nОткрыть без проверки или отменить? Маршрут другого приложения зависит от настроек VPN-клиента.")
            .setPositiveButton("Открыть без проверки",(d,n)->{if(permit.getAsBoolean()&&!a.isFinishing()&&!a.isDestroyed())launch.run();})
            .setNegativeButton("Отмена",null).show();
    }
    static void open(Activity a){
        HubNetwork net=new HubNetwork(a);String client=net.selected();
        if(client.isEmpty()){new AlertDialog.Builder(a).setTitle("Smart VPN").setMessage("Сначала выберите VPN-клиент в разделе VPN и сеть.").setPositiveButton("Закрыть",null).show();return;}
        PackageManager pm=a.getPackageManager();Map<String,String> labels=new TreeMap<>();Set<String> blocked=new HashSet<>();blocked.add(a.getPackageName());blocked.add(client);
        for(ResolveInfo ri:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0))if(ri.activityInfo!=null)blocked.add(ri.activityInfo.packageName);
        for(String category:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER}){
            for(ResolveInfo ri:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category),0))
                if(ri.activityInfo!=null&&ri.activityInfo.exported&&!blocked.contains(ri.activityInfo.packageName))
                    labels.putIfAbsent(ri.activityInfo.packageName,ri.loadLabel(pm).toString());
        }
        List<Map.Entry<String,String>> rows=new ArrayList<>(labels.entrySet());rows.sort((x,y)->x.getValue().compareToIgnoreCase(y.getValue()));
        if(rows.size()>150)rows=new ArrayList<>(rows.subList(0,150));
        final List<Map.Entry<String,String>> options=rows;Set<String> next=selected(a);
        String[] names=new String[rows.size()];boolean[] checked=new boolean[rows.size()];
        for(int i=0;i<rows.size();i++){names[i]=rows.get(i).getValue();checked[i]=next.contains(rows.get(i).getKey());}
        new AlertDialog.Builder(a).setTitle("Smart VPN · перед запуском")
            .setMultiChoiceItems(names,checked,(d,i,on)->{String pkg=options.get(i).getKey();if(on)next.add(pkg);else next.remove(pkg);})
            .setPositiveButton("Сохранить",(d,n)->{next.retainAll(labels.keySet());prefs(a).edit().putStringSet("apps",next).apply();})
            .setNeutralButton("Сбросить",(d,n)->prefs(a).edit().remove("apps").apply()).setNegativeButton("Отмена",null).show();
    }
}