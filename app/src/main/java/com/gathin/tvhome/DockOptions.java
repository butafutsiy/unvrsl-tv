package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

final class DockOptions {
    static final String SCALE="scene_dock_scale", SHAPE="scene_dock_shape", SURFACE="scene_dock_surface", INSET="scene_dock_inset", NAMES="scene_dock_names";
    static final String[] NAME_MODES={"focus","always","hidden"};
    static final String[] SHAPES={"soft","rounded","capsule"}, SURFACES={"glass","solid","floating"};
    private final SharedPreferences p;
    DockOptions(Context c){p=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);}
    static int clamp(int value){return Math.max(70,Math.min(100,value));}
    static int scaled(int original,int percent){return Math.max(1,Math.round(original*clamp(percent)/100f));}
    static int insetLimit(int value){return Math.max(0,Math.min(32,value));}
    int inset(){return insetLimit(p.getInt(INSET,0));}
    String names(){return NAME_MODES[SceneSettings.index(p.getString(NAMES,"focus"),NAME_MODES)];}
    int scale(){return clamp(p.getInt(SCALE,100));}
    String shape(){return SHAPES[SceneSettings.index(p.getString(SHAPE,"soft"),SHAPES)];}
    String surface(){return SURFACES[SceneSettings.index(p.getString(SURFACE,"glass"),SURFACES)];}
    static float radius(String shape,float fallback,float height,float density){
        if("capsule".equals(shape))return height/2;
        if("rounded".equals(shape))return Math.min(height/2,36*density);
        return Math.min(height/2,fallback);
    }
    static void open(Activity a,Runnable changed){
        DockOptions s=new DockOptions(a);
        new AlertDialog.Builder(a).setTitle("Конструктор Dock")
            .setItems(new String[]{"Размер карточек · "+s.scale()+"%","Форма панели · "+labelShape(s.shape()),"Подложка · "+labelSurface(s.surface()),"Отступ снизу · "+s.inset()+" dp","Названия приложений · "+s.names()},(d,i)->{
                if(i==3){
                    int[] values={0,8,16,24,32};String[] labels={"Стандартный","8 dp","16 dp","24 dp","32 dp"};
                    new AlertDialog.Builder(a).setTitle("Дополнительный отступ снизу").setSingleChoiceItems(labels,java.util.Arrays.asList(0,8,16,24,32).indexOf(s.inset()),(dd,n)->{
                        s.p.edit().putInt(INSET,values[n]).apply();dd.dismiss();changed.run();open(a,changed);
                    }).setNegativeButton("Назад",null).show();return;
                }
                if(i==4){
                    new AlertDialog.Builder(a).setTitle("Названия приложений").setSingleChoiceItems(new String[]{"Только выбранное","Всегда","Скрыть подписи"},SceneSettings.index(s.names(),NAME_MODES),(dd,n)->{
                        s.p.edit().putString(NAMES,NAME_MODES[n]).apply();dd.dismiss();changed.run();open(a,changed);
                    }).setNegativeButton("Назад",null).show();return;
                }
                if(i==0){
                    int[] values={70,80,90,100};String[] labels={"70%","80%","90%","100%"};
                    new AlertDialog.Builder(a).setTitle("Размер и интервалы").setSingleChoiceItems(labels,java.util.Arrays.asList(70,80,90,100).indexOf(s.scale()),(dd,n)->{
                        s.p.edit().putInt(SCALE,values[n]).apply();dd.dismiss();changed.run();open(a,changed);
                    }).setNegativeButton("Назад",null).show();
                }else{
                    String[] keys=i==1?SHAPES:SURFACES;
                    String[] labels=i==1?new String[]{"Мягкая","Скруглённая","Капсула"}:new String[]{"Стекло","Плотная","Без подложки"};
                    new AlertDialog.Builder(a).setTitle(i==1?"Форма панели":"Подложка").setSingleChoiceItems(labels,SceneSettings.index(i==1?s.shape():s.surface(),keys),(dd,n)->{
                        s.p.edit().putString(i==1?SHAPE:SURFACE,keys[n]).apply();dd.dismiss();changed.run();open(a,changed);
                    }).setNegativeButton("Назад",null).show();
                }
            }).setNegativeButton("Готово",null).show();
    }
    private static String labelShape(String s){return "capsule".equals(s)?"Капсула":"rounded".equals(s)?"Скруглённая":"Мягкая";}
    private static String labelSurface(String s){return "floating".equals(s)?"Без подложки":"solid".equals(s)?"Плотная":"Стекло";}
}