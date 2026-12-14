package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

/** Built-in looks are small preference presets, not downloaded executable themes. */
final class LookCatalog {
    private static final String[] NAMES={"Cinema Glass","Studio Frost","Studio Clean","Compact Grid","Ambient Quiet","OLED Night","Панорама","Soft Glass","Nothing Dot"};
    private static final String[] LAYOUT={"cinema","studio_left","studio_right","compact","ambient","oled","horizon","horizon","horizon"};
    private static final String[] FONT={"sans-serif-light","sans-serif","sans-serif-light","sans-serif-medium","sans-serif-light","monospace","sans-serif-condensed","sans-serif-light","dot"};
    private static final int[] SIZE={115,100,100,85,85,100,100,100,100},GLASS={65,80,40,50,25,0,75,65,65};
    private static final String[] TILE={"banner","uniform","uniform","uniform","banner","uniform","uniform","uniform","uniform"};
    private LookCatalog(){}
    static void open(Activity a,Runnable changed){
        new AlertDialog.Builder(a).setTitle("Коллекция оформления")
            .setItems(NAMES,(dialog,i)->new AlertDialog.Builder(a).setTitle(NAMES[i])
                .setMessage("Композиция: "+SceneSettings.NAMES[SceneSettings.index(LAYOUT[i],SceneSettings.IDS)]+"\nШрифт: "+SceneSettings.FONT_NAMES[SceneSettings.index(FONT[i],SceneSettings.FONTS)]+"\nСтекло: "+GLASS[i]+"%\nИконки: "+("uniform".equals(TILE[i])?"Единый стиль":"Баннеры приложений")+(i>=7?"\nВиджеты: погода и Spotify справа, заметки и курсы под часами. Обои, данные и порядок приложений сохраняются.":"\nОбои, виджеты и порядок приложений сохраняются.")+" Автоматический сценарий отключится.")
                .setPositiveButton("Применить",(dd,n)->{apply(a,i);changed.run();}).setNegativeButton("Назад",null).show())
            .setNeutralButton("Мои оформления",(d,n)->PersonalLooks.open(a,changed))
            .setNegativeButton("Закрыть",null).show();
    }
    static void apply(Context c,int i){
        if(i<0||i>=NAMES.length)throw new IllegalArgumentException("Look");
        SharedPreferences p=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        SharedPreferences.Editor edit=p.edit();
        if("horizon".equals(LAYOUT[i]))edit.putString(DockOptions.SHAPE,"rounded").putString(DockOptions.SURFACE,"glass");
        edit.putString("scene_layout",LAYOUT[i]).putString("scene_font",FONT[i]).putInt("scene_size",SIZE[i])
            .putInt("scene_glass",GLASS[i]).putString("scene_position","auto").putString("scene_tile_style",TILE[i])
            .putString("scene_schedule","off").putBoolean("scene_depth",i==0||i>=6).apply();
        if(i>=7){HubData data=new HubData(c);data.softGlassLayout(data.profile());}
    }
    static void tiles(Activity a,Runnable changed){
        SharedPreferences p=a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        String[] keys={"theme","banner","uniform","uniform"};
        String[] labels={"По теме","Баннеры приложений","Единые карточки с иконками"};
        new AlertDialog.Builder(a).setTitle("Вид иконок приложений")
            .setSingleChoiceItems(labels,SceneSettings.index(p.getString("scene_tile_style","theme"),keys),(d,i)->{
                p.edit().putString("scene_tile_style",keys[i]).apply();d.dismiss();changed.run();
            }).setNegativeButton("Отмена",null).show();
    }
}