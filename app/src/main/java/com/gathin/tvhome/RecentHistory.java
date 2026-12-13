package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.widget.Toast;
import java.util.*;

final class RecentHistory {
    private RecentHistory(){}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("unvrsl_recent",Context.MODE_PRIVATE);}
    static List<String> reorder(List<String> previous,String pkg){
        List<String> out=new ArrayList<>();
        if(pkg!=null&&!pkg.isEmpty())out.add(pkg);
        for(String old:previous)if(old!=null&&!old.isEmpty()&&!out.contains(old)&&out.size()<20)out.add(old);
        return out;
    }
    private static List<String> read(Context c){return Arrays.asList(prefs(c).getString("apps","").split("\n"));}
    static void record(Context c,String pkg){
        if(!prefs(c).getBoolean("enabled",false)||pkg==null||pkg.isEmpty()||pkg.equals(c.getPackageName()))return;
        prefs(c).edit().putString("apps",String.join("\n",reorder(read(c),pkg))).apply();
    }
    static void show(Activity a,Runnable leave){
        if(!prefs(a).getBoolean("enabled",false)){
            new AlertDialog.Builder(a).setTitle("Недавние приложения")
                .setMessage("Сохранять до 20 приложений, открытых через UNVRSL TV? История остаётся на телевизоре.")
                .setPositiveButton("Включить",(d,n)->{prefs(a).edit().putBoolean("enabled",true).apply();show(a,leave);})
                .setNegativeButton("Отмена",null).show();return;
        }
        PackageManager pm=a.getPackageManager();
        Set<String> homes=new HashSet<>();
        for(ResolveInfo info:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0))
            if(info.activityInfo!=null)homes.add(info.activityInfo.packageName);
        List<String> labels=new ArrayList<>(),packages=new ArrayList<>();
        for(String pkg:read(a)){
            if(pkg.isEmpty()||pkg.equals(a.getPackageName())||homes.contains(pkg)||packages.contains(pkg))continue;
            Intent i=pm.getLeanbackLaunchIntentForPackage(pkg);if(i==null)i=pm.getLaunchIntentForPackage(pkg);if(i==null)continue;
            try{labels.add(pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString());packages.add(pkg);}catch(Exception ignored){}
            if(packages.size()==8)break;
        }
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Недавние приложения");
        if(packages.isEmpty())b.setMessage("История пока пуста. Откройте приложение с главного экрана.");
        else b.setItems(labels.toArray(new String[0]),(d,n)->{
            String pkg=packages.get(n);Intent i=pm.getLeanbackLaunchIntentForPackage(pkg);if(i==null)i=pm.getLaunchIntentForPackage(pkg);
            if(i==null)return;
            final Intent target=i;
            SmartVpn.before(a,pkg,()->{
                try{a.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));record(a,pkg);leave.run();}
                catch(Exception e){Toast.makeText(a,"Приложение недоступно",Toast.LENGTH_SHORT).show();}
            });
        });
        b.setNeutralButton("Очистить",(d,n)->{prefs(a).edit().remove("apps").apply();show(a,leave);})
            .setPositiveButton("Отключить",(d,n)->prefs(a).edit().clear().apply()).setNegativeButton("Назад",null).show();
    }
}