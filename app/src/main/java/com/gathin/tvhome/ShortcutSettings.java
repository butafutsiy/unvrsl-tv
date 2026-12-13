package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.view.KeyEvent;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit foreground-only shortcuts. Never captures navigation, power, volume or Home. */
final class ShortcutSettings {
    private static final String STORE="unvrsl_shortcuts";
    private static final String[] ACTIONS={"hub","library","vpn","settings","tv_settings","none"};
    private static final String[] LABELS={"Нижний экран","Все приложения","VPN и сеть","Настройки UNVRSL","Настройки ТВ","Не назначено"};
    private ShortcutSettings(){}
    static boolean allowed(int code){
        return ShortcutPolicy.allowed(code);
    }
    static String target(Context c,int code,int scan){
        if(!allowed(code))return "";
        SharedPreferences p=c.getSharedPreferences(STORE,Context.MODE_PRIVATE);
        String exact=scan>0?p.getString(code+":"+scan,""):"";
        return exact.isEmpty()?p.getString(code+":0",""):exact;
    }
    static void open(Activity a){
        SharedPreferences p=a.getSharedPreferences(STORE,Context.MODE_PRIVATE);
        ArrayList<String> keys=new ArrayList<>(p.getAll().keySet());java.util.Collections.sort(keys);
        ArrayList<String> names=new ArrayList<>();
        names.add("Добавить кнопку");
        for(String key:keys){
            String[] parts=key.split(":");String label=key;
            try{label=KeyEvent.keyCodeToString(Integer.parseInt(parts[0]));if(!"0".equals(parts[1]))label+=" · scan "+parts[1];}catch(Exception ignored){}
            Object value=p.getAll().get(key);String action=value instanceof String?(String)value:"";
            int i=java.util.Arrays.asList(ACTIONS).indexOf(action);names.add(label+" · "+(i>=0?LABELS[i]:action.startsWith("app:")?action.substring(4):"Не назначено"));
        }
        new AlertDialog.Builder(a).setTitle("Кнопки пульта").setItems(names.toArray(new String[0]),(d,i)->{
            if(i==0)capture(a);
            else{String key=keys.get(i-1);choose(a,key);}
        }).setNeutralButton("Сбросить",(d,i)->new AlertDialog.Builder(a).setTitle("Сбросить все назначения?")
            .setPositiveButton("Сбросить",(dd,n)->{p.edit().clear().apply();open(a);}).setNegativeButton("Отмена",null).show())
            .setNegativeButton("Назад",null).show();
    }
    private static void capture(Activity a){
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Нажмите дополнительную кнопку")
            .setMessage("Цветная или специальная кнопка приложения. Стрелки, OK, Home, Back, питание и громкость не переназначаются. Работает только в UNVRSL TV.")
            .setNegativeButton("Отмена",null).create();
        dialog.setOnKeyListener((d,code,event)->{
            if(!allowed(code))return false;
            if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled()){
                String key=code+":"+Math.max(0,event.getScanCode());dialog.dismiss();choose(a,key);
            }
            return true;
        });dialog.show();
    }
    private static void choose(Activity a,String key){
        ArrayList<String> labels=new ArrayList<>(java.util.Arrays.asList(LABELS));
        ArrayList<String> targets=new ArrayList<>(java.util.Arrays.asList(ACTIONS));
        labels.add("Открыть приложение");targets.add("pick_app");
        new AlertDialog.Builder(a).setTitle("Действие кнопки").setItems(labels.toArray(new String[0]),(d,i)->{
            String value=targets.get(i);if("pick_app".equals(value))chooseApp(a,key);else save(a,key,value);
        }).setNegativeButton("Назад",(d,i)->open(a)).show();
    }
    private static void chooseApp(Activity a,String key){
        Map<String,String> apps=new LinkedHashMap<>();
        for(String category:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER}){
            for(ResolveInfo info:a.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category),0)){
                if(info.activityInfo==null||a.getPackageName().equals(info.activityInfo.packageName))continue;
                apps.put(info.activityInfo.packageName,info.loadLabel(a.getPackageManager()).toString());
            }
        }
        ArrayList<Map.Entry<String,String>> sorted=new ArrayList<>(apps.entrySet());sorted.sort((x,y)->x.getValue().compareToIgnoreCase(y.getValue()));
        String[] names=new String[sorted.size()];for(int i=0;i<names.length;i++)names[i]=sorted.get(i).getValue();
        new AlertDialog.Builder(a).setTitle("Приложение").setItems(names,(d,i)->save(a,key,"app:"+sorted.get(i).getKey())).setNegativeButton("Назад",null).show();
    }
    private static void save(Activity a,String key,String value){
        SharedPreferences.Editor e=a.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit();
        if("none".equals(value))e.remove(key);else e.putString(key,value);e.apply();Toast.makeText(a,"Назначение сохранено",Toast.LENGTH_SHORT).show();open(a);
    }
}
