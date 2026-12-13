package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

final class IdleOptions {
    static final String MODE="unvrsl_idle_mode",MINUTES="unvrsl_idle_minutes";
    static final String[] MODES={"theme","glow","photo","oled"};
    static int minutes(Context c,int fallback){
        int n=prefs(c).getInt(MINUTES,fallback);
        return Math.max(0,Math.min(120,n));
    }
    static String mode(Context c){return ScenePolicy.valid(prefs(c).getString(MODE,"theme"),MODES,"theme");}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);}
    static void open(Activity a,Runnable changed){
        new AlertDialog.Builder(a).setTitle("Экран ожидания").setItems(new String[]{"Оформление · "+mode(a),"Время бездействия"},(d,i)->{
            if(i==0)new AlertDialog.Builder(a).setTitle("Оформление ожидания").setSingleChoiceItems(new String[]{"По теме","Мягкое свечение","Обои","OLED · чёрный"},SceneSettings.index(mode(a),MODES),(dd,n)->{
                prefs(a).edit().putString(MODE,MODES[n]).apply();dd.dismiss();changed.run();open(a,changed);
            }).setNegativeButton("Назад",null).show();
            else{
                int[] options={0,2,5,10,15,30,60};
                new AlertDialog.Builder(a).setTitle("Время бездействия").setSingleChoiceItems(new String[]{"Отключено","2 минуты","5 минут","10 минут","15 минут","30 минут","60 минут"},-1,(dd,n)->{
                    prefs(a).edit().putInt(MINUTES,options[n]).apply();dd.dismiss();changed.run();open(a,changed);
                }).setNegativeButton("Назад",null).show();
            }
        }).setNegativeButton("Готово",null).show();
    }
}