package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

final class SceneSettings {
    static final String[] IDS={"native","cinema","studio_left","studio_right","compact","ambient","oled","horizon"};
    static final String[] NAMES={"Классический","Cinema","Studio Left","Studio Right","Compact","Ambient","OLED","Панорама"};
    static final String[] CLOCK_IDS={"horizon","cinema","compact","oled","native"};
    static final String[] CLOCK_NAMES={"С приветствием","Крупные","Компактные","OLED","Системные"};
    String clockMode(){
        String mode=baseLayout();
        if(mode.startsWith("studio"))return "cinema";
        return "ambient".equals(mode)?"compact":mode;
    }
    static final String[] FONTS={"sans-serif-light","sans-serif","sans-serif-medium","sans-serif-condensed","serif","monospace","custom","dot"};
    static final String[] FONT_NAMES={"Light","Modern","Medium","Condensed","Serif","Mono","Свой шрифт","Nothing Dot"};
    private final SharedPreferences p;
    private final SceneSchedule schedule;
    private final Context context;
    SceneSettings(Context c){context=c;p=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);schedule=new SceneSchedule(c);}
    static int index(String value,String[] options){for(int i=0;i<options.length;i++)if(options[i].equals(value))return i;return 0;}
    String baseLayout(){return IDS[index(p.getString("scene_layout","horizon"),IDS)];}
    String layout(){return StartupGuard.active(context)?"native":schedule.effective(baseLayout());}
    String font(){return FONTS[index(p.getString("scene_font","sans-serif-light"),FONTS)];}
    int size(){return Math.max(70,Math.min(150,p.getInt("scene_size",100)));}
    boolean depth(){return p.getBoolean("scene_depth",true);}
    int glass(){return Math.max(0,Math.min(100,p.getInt("scene_glass",65)));}
    String position(){String v=p.getString("scene_position","auto");return java.util.Arrays.asList("auto","left","center","right").contains(v)?v:"auto";}
    static void open(Activity a,Runnable changed){
        SceneSettings s=new SceneSettings(a);
        String[] rows={"Вид часов · "+CLOCK_NAMES[index(s.clockMode(),CLOCK_IDS)],"Шрифт часов · "+FONT_NAMES[index(s.font(),FONTS)],"Размер часов · "+s.size()+"%","Интенсивность стекла · "+s.glass()+"%","Положение часов · "+new String[]{"Авто","Слева","По центру","Справа"}[index(s.position(),new String[]{"auto","left","center","right"})],"Виджеты · расположение и стиль","Глубина часов · "+(s.depth()?"Вкл":"Выкл"),"Автоматическое оформление","Макеты виджетов","Вид иконок","Ручная линия глубины","Сброс ручных линий","Конструктор Dock","Мои оформления"};
        new Design.Dialog(a).setTitle("Оформление UNVRSL TV").setItems(rows,(dialog,i)->{
            if(i==0)s.choose(a,"Вид часов",CLOCK_NAMES,CLOCK_IDS,"scene_layout",s.clockMode(),changed);
            else if(i==1)s.choose(a,"Шрифт часов",FONT_NAMES,FONTS,"scene_font",s.font(),changed);
            else if(i==2)s.number(a,"Размер часов","scene_size",new int[]{70,85,100,115,130,150},s.size(),changed);
            else if(i==3)s.number(a,"Интенсивность стекла","scene_glass",new int[]{0,25,50,65,80,100},s.glass(),changed);
            else if(i==5)WidgetSettings.open(a,changed);
            else if(i==7)SceneSchedule.open(a,changed);
            else if(i==8)LookCatalog.open(a,changed);
            else if(i==9)LookCatalog.tiles(a,changed);
            else if(i==10)DepthMaskEditor.open(a,changed);
            else if(i==11)DepthMaskEditor.clear(a,changed);
            else if(i==12)DockOptions.open(a,changed);
            else if(i==13)PersonalLooks.open(a,changed);
            else if(i==6){s.p.edit().putBoolean("scene_depth",!s.depth()).apply();changed.run();open(a,changed);}
            else s.choose(a,"Положение часов",new String[]{"Автоматически","Слева","По центру","Справа"},new String[]{"auto","left","center","right"},"scene_position",s.position(),changed);
        }).setNegativeButton("Готово",null).show();
    }
    private void choose(Activity a,String title,String[] names,String[] values,String key,String current,Runnable changed){
        new Design.Dialog(a).setTitle(title).setSingleChoiceItems(names,index(current,values),(d,i)->{p.edit().putString(key,values[i]).apply();changed.run();d.dismiss();open(a,changed);}).setNegativeButton("Назад",null).show();
    }
    private void number(Activity a,String title,String key,int[] values,int current,Runnable changed){
        String[] labels=new String[values.length];int selected=-1;for(int i=0;i<values.length;i++){labels[i]=values[i]+"%";if(values[i]==current)selected=i;}
        new Design.Dialog(a).setTitle(title).setSingleChoiceItems(labels,selected,(d,i)->{p.edit().putInt(key,values[i]).apply();changed.run();d.dismiss();open(a,changed);}).setNegativeButton("Назад",null).show();
    }
}
