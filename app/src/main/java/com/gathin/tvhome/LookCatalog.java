package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

/** Built-in looks are small preference presets, not downloaded executable themes. */
final class LookCatalog {
    private LookCatalog(){}
    static void open(Activity a,Runnable changed){
        LayoutPlan[] plans=LayoutPlan.values();
        String[] names=new String[plans.length];
        for(int i=0;i<plans.length;i++)names[i]=plans[i].name;
        new Design.Dialog(a).setTitle("Расположение виджетов")
            .setItems(names,(dialog,i)->new Design.Dialog(a).setTitle(names[i])
                .setMessage(plans[i].description+" Отключённые виджеты останутся скрытыми. Расписание сцен выключится.")
                .setPositiveButton("Применить",(dd,n)->{apply(a,plans[i]);changed.run();}).setNegativeButton("Назад",null).show())
            .setNeutralButton("Мои оформления",(d,n)->PersonalLooks.open(a,changed))
            .setNegativeButton("Закрыть",null).show();
    }
    static void apply(Context c,LayoutPlan plan){
        c.getSharedPreferences(Config.SETTINGS_NAME,0).edit()
            .putString("scene_layout",plan.layout).putString("scene_position","auto")
            .putString("scene_schedule","off").apply();
        HubData data=new HubData(c);
        data.arrange(data.profile(),plan);
    }
    static void colors(Activity a,Runnable changed){
        SharedPreferences p=a.getSharedPreferences(Config.SETTINGS_NAME,0);
        String[] rows=new String[Design.KEYS.length];
        for(int i=0;i<rows.length;i++){
            int current=SceneSettings.index(Design.value(p,i),Design.VALUES[i]);
            rows[i]=Design.TITLES[i]+" · "+Design.LABELS[i][current];
        }
        new Design.Dialog(a).setTitle("Стекло, цвета и шрифт").setItems(rows,(dialog,i)->{
            int current=SceneSettings.index(Design.value(p,i),Design.VALUES[i]);
            new Design.Dialog(a).setTitle(Design.TITLES[i])
                .setSingleChoiceItems(Design.LABELS[i],current,(d,n)->{
                    p.edit().putString(Design.KEYS[i],Design.VALUES[i][n]).apply();
                    d.dismiss();changed.run();colors(a,changed);
                }).setNegativeButton("Назад",(d,n)->colors(a,changed)).show();
        }).setNegativeButton("Готово",null).show();
    }
    static void tiles(Activity a,Runnable changed){
        SharedPreferences p=a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        String[] keys={"theme","banner","uniform"};
        String[] labels={"По теме","Баннеры приложений","Единые карточки с иконками"};
        new Design.Dialog(a).setTitle("Вид иконок приложений")
            .setSingleChoiceItems(labels,SceneSettings.index(p.getString("scene_tile_style","theme"),keys),(d,i)->{
                p.edit().putString("scene_tile_style",keys[i]).apply();d.dismiss();changed.run();
            }).setNegativeButton("Отмена",null).show();
    }
}