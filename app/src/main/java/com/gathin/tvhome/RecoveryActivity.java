package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/** Separate recovery entry point: does not inflate Home or initialize its wallpaper renderer. */
public final class RecoveryActivity extends Activity {
    private static final String[] KEYS={
        "ui_surface","ui_accent","ui_text","ui_font","scene_layout","scene_font","scene_size","scene_glass","scene_position","scene_depth",
        "scene_schedule","scene_night","scene_day_at","scene_night_at","scene_tile_style",DockOptions.SCALE,DockOptions.SHAPE,DockOptions.SURFACE,DockOptions.INSET,DockOptions.NAMES,IdleOptions.MODE,IdleOptions.MINUTES,PerformanceMode.KEY,"columns","animations","advanced_effects",
        Config.ROWS_BELOW_DOCK_KEY,Config.WALLPAPER_CHOICE_KEY,Config.DOCK_OPACITY_KEY,Config.CLOCK_FORMAT_KEY
    };
    @Override protected void onCreate(Bundle state){super.onCreate(state);showMenu();}
    private void showMenu(){
        new AlertDialog.Builder(this).setTitle("UNVRSL TV · Восстановление")
            .setItems(new String[]{"Безопасное оформление","Вернуть стандартное оформление","Открыть настройки Android","Открыть UNVRSL TV","Выйти из автоматического безопасного режима","Классический экран · без сброса","Включить новый экран Atelier"},(d,i)->{
                if(i==0||i==1)confirm(i==0);
                else if(i==2){try{startActivity(new Intent(Settings.ACTION_SETTINGS));}catch(Exception e){Toast.makeText(this,"Настройки недоступны",Toast.LENGTH_SHORT).show();}finish();}
                else if(i==4)new AlertDialog.Builder(this).setTitle("Вернуть обычное оформление?")
                    .setPositiveButton("Вернуть",(dd,n)->{StartupGuard.clear(this);openHome();}).setNegativeButton("Отмена",(dd,n)->showMenu()).show();
                else if(i==5||i==6){AtelierActivity.enable(this,i==6);openHome();}
                else openHome();
            }).setNegativeButton("Закрыть",(d,n)->finish()).setOnCancelListener(d->finish()).show();
    }
    private void confirm(boolean safe){
        new AlertDialog.Builder(this).setTitle(safe?"Включить безопасное оформление?":"Сбросить оформление?")
            .setMessage("Будут сброшены параметры оформления и расположение виджетов. Заметки, города, файлы обоев и порядок приложений сохранятся. Системные настройки телевизора не изменятся.")
            .setPositiveButton("Применить",(d,n)->{reset(this,safe);openHome();})
            .setNegativeButton("Отмена",(d,n)->showMenu()).setOnCancelListener(d->showMenu()).show();
    }
    static void reset(Context c,boolean safe){
        SharedPreferences p=c.getSharedPreferences(Config.SETTINGS_NAME,MODE_PRIVATE);
        SharedPreferences.Editor e=p.edit();for(String key:KEYS)e.remove(key);
        if(safe)AtelierActivity.enable(c,false);
        if(safe)e.putString(PerformanceMode.KEY,"light").putString("scene_layout","native").putBoolean("animations",false).putBoolean("advanced_effects",false)
            .putBoolean("scene_depth",false).putString("scene_schedule","off").putString(Config.WALLPAPER_CHOICE_KEY,"none").putInt("scene_glass",0);
        e.putLong(Config.SETTINGS_REVISION_KEY,p.getLong(Config.SETTINGS_REVISION_KEY,0)+1).commit();
        SharedPreferences.Editor h=c.getSharedPreferences("unvrsl_hub",MODE_PRIVATE).edit();
        for(int profile=0;profile<3;profile++)for(String key:ScenePolicy.KEYS){
            h.putString("p"+profile+"_"+key+"_place","hub");
            h.putString("p"+profile+"_"+key+"_style","bare");
            h.remove("p"+profile+"_"+key+"_size");
            h.putBoolean("p"+profile+"_"+key+"_enabled",!safe);
        }
        h.commit();
    }
    private void openHome(){try{startActivity(new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP));}catch(Exception ignored){}finish();}
}