package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

final class SceneSchedule {
    private final Context c;
    private final SharedPreferences p;
    private static String lastSunKey="";
    private static int[] lastSun={420,1110};
    SceneSchedule(Context c){this.c=c;p=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);}
    String mode(){return p.getString("scene_schedule","off");}
    String nightLayout(){return "oled".equals(p.getString("scene_night","ambient"))?"oled":"ambient";}
    static boolean night(int now,int day,int night){
        if(day==night)return false;
        return day<night?now<day||now>=night:now>=night&&now<day;
    }
    private synchronized static int[] sun(Context c){
        LocalDate date=LocalDate.now();ZoneId zone=ZoneId.systemDefault();
        String lat=c.getString(R.string.latitude),lon=c.getString(R.string.longitude);
        String key=date+"|"+zone+"|"+lat+"|"+lon;
        if(!key.equals(lastSunKey)){lastSun=WallpaperMood.sun(date,lat,lon,zone);lastSunKey=key;}
        return lastSun;
    }
    String effective(String base){
        String mode=mode();if(!"fixed".equals(mode)&&!"sun".equals(mode))return base;
        int day=p.getInt("scene_day_at",420),night=p.getInt("scene_night_at",1320);
        if("sun".equals(mode)){int[] times=sun(c);day=times[0];night=times[1];}
        LocalTime time=LocalTime.now();
        return night(time.getHour()*60+time.getMinute(),day,night)?nightLayout():base;
    }
    static void open(Activity a,Runnable changed){
        SceneSchedule s=new SceneSchedule(a);
        String[] modes={"off","fixed","sun"},labels={"Выключено","По расписанию","По восходу и закату"};
        new AlertDialog.Builder(a).setTitle("Автоматическое оформление")
            .setItems(new String[]{"Режим · "+labels[SceneSettings.index(s.mode(),modes)],"Ночной экран · "+s.nightLayout(),"Начало дня · "+format(s.p.getInt("scene_day_at",420)),"Начало ночи · "+format(s.p.getInt("scene_night_at",1320))},(d,i)->{
                if(i==0)new AlertDialog.Builder(a).setTitle("Режим (без координат: 07:00 / 18:30)").setSingleChoiceItems(labels,SceneSettings.index(s.mode(),modes),(dd,n)->{
                    s.p.edit().putString("scene_schedule",modes[n]).apply();dd.dismiss();changed.run();open(a,changed);
                }).setNegativeButton("Отмена",null).show();
                else if(i==1)new AlertDialog.Builder(a).setTitle("Ночной экран").setItems(new String[]{"Ambient","OLED"},(dd,n)->{
                    s.p.edit().putString("scene_night",n==0?"ambient":"oled").apply();changed.run();open(a,changed);
                }).setNegativeButton("Отмена",null).show();
                else{String key=i==2?"scene_day_at":"scene_night_at";int time=s.p.getInt(key,i==2?420:1320);
                    new android.app.TimePickerDialog(a,(v,h,m)->{s.p.edit().putInt(key,h*60+m).apply();changed.run();open(a,changed);},time/60,time%60,true).show();}
            }).setNegativeButton("Готово",null).show();
    }
    private static String format(int v){return String.format(java.util.Locale.ROOT,"%02d:%02d",v/60,v%60);}
}