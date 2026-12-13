package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import android.text.InputFilter;

/** All widget placement, style and content controls share the active local profile. */
final class WidgetSettings {
    private WidgetSettings(){}
    static void open(Activity a,Runnable changed){
        HubData data=new HubData(a);int p=data.profile();
        String[] rows=new String[ScenePolicy.KEYS.length];
        for(int i=0;i<ScenePolicy.KEYS.length;i++){String k=ScenePolicy.KEYS[i];rows[i]=ScenePolicy.NAMES[i]+" · "+ScenePolicy.PLACE_NAMES[SceneSettings.index(data.enabled(p,k)?data.place(p,k):"off",ScenePolicy.PLACES)];}
        new AlertDialog.Builder(a).setTitle("Виджеты · профиль "+(p+1)).setItems(rows,(d,i)->editWidget(a,data,p,i,changed))
            .setNeutralButton("Профиль",(d,i)->UnvrslHub.chooseProfile(a,()->{changed.run();open(a,changed);})).setNegativeButton("Готово",null).show();
    }
    private static void editWidget(Activity a,HubData data,int p,int i,Runnable changed){
        String key=ScenePolicy.KEYS[i],name=ScenePolicy.NAMES[i];
        Runnable next=()->{changed.run();editWidget(a,data,p,i,changed);};
        String placement=data.enabled(p,key)?data.place(p,key):"off";
        String[] rows={"Расположение · "+ScenePolicy.PLACE_NAMES[SceneSettings.index(placement,ScenePolicy.PLACES)],
            "Фон · "+ScenePolicy.STYLE_NAMES[SceneSettings.index(data.style(p,key),ScenePolicy.STYLES)],
            "Размер · "+new String[]{"Компактный","Средний","Крупный"}[SceneSettings.index(data.size(p,key),HubData.SIZES)],"weather".equals(key)?"Выбрать город":"notes".equals(key)?"Заметки и списки":"spotify".equals(key)?"Доступ к медиа":"Выбрать валюты и загрузку"};
        new AlertDialog.Builder(a).setTitle(name).setItems(rows,(d,j)->{
            if(j==0)choose(a,"Расположение",ScenePolicy.PLACE_NAMES,ScenePolicy.PLACES,placement,value->{data.put(p,key+"_place",value);data.enabled(p,key,!"off".equals(value));next.run();});
            else if(j==1)choose(a,"Фон",ScenePolicy.STYLE_NAMES,ScenePolicy.STYLES,data.style(p,key),value->{data.put(p,key+"_style",value);next.run();});
            else if(j==2)choose(a,"Размер виджета",new String[]{"S · компактный","M · стандартный","L · крупный"},HubData.SIZES,data.size(p,key),value->{data.put(p,key+"_size",value);next.run();});
            else if("spotify".equals(key))SpotifyWidget.openAccess(a);
            else if("notes".equals(key))TodoLists.open(a,data,p,next);
            else if("fx".equals(key)){RateOptions.open(a,data,p,()->{changed.run();editWidget(a,data,p,i,changed);});}
            else{
                boolean notes="notes".equals(key);
                EditText text=new EditText(a);text.setSingleLine(!notes);text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(notes?500:100)});
                text.setText(data.get(p,notes?"notes":"city"));if(notes)text.setMinLines(3);
                new AlertDialog.Builder(a).setTitle(notes?"Заметка":"Город").setView(text)
                    .setPositiveButton("Сохранить",(dd,n)->{String v=text.getText().toString().trim();if(notes)data.put(p,"notes",v);else data.city(p,v);next.run();})
                    .setNegativeButton("Отмена",null).show();
            }
        }).setNegativeButton("Назад",(d,n)->open(a,changed)).show();
    }
    private static void choose(Activity a,String title,String[] names,String[] values,String current,java.util.function.Consumer<String> save){
        new AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(names,SceneSettings.index(current,values),(d,i)->{d.dismiss();save.accept(values[i]);}).setNegativeButton("Отмена",null).show();
    }
}