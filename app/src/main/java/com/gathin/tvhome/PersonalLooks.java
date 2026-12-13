package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/** Three small local snapshots of the same validated, privacy-safe appearance backup format. */
final class PersonalLooks {
    private static final String STORE="unvrsl_personal_looks";
    private PersonalLooks(){}
    static void open(Activity a,Runnable changed){
        SharedPreferences p=a.getSharedPreferences(STORE,Context.MODE_PRIVATE);
        String[] labels=new String[3];
        for(int i=0;i<3;i++)labels[i]="Оформление "+(i+1)+(p.contains("slot"+i)?" · сохранено":" · пусто");
        new AlertDialog.Builder(a).setTitle("Мои оформления").setItems(labels,(d,i)->{
            String key="slot"+i;
            new AlertDialog.Builder(a).setTitle("Оформление "+(i+1))
                .setItems(p.contains(key)?new String[]{"Применить","Перезаписать текущим","Удалить"}:new String[]{"Сохранить текущее"},(dd,n)->{
                    if(!p.contains(key)){save(a,p,key);return;}
                    if(n==0)new AlertDialog.Builder(a).setTitle("Применить сохранённое оформление?")
                        .setMessage("Будут заменены часы, стиль Dock, виджеты и расписание. Обои, заметки и история приложений сохранятся.")
                        .setPositiveButton("Применить",(x,y)->{
                            try{String json=p.getString(key,"");UnvrslBackup.restore(a,new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));changed.run();Toast.makeText(a,"Оформление применено",Toast.LENGTH_SHORT).show();}
                            catch(Exception e){Toast.makeText(a,"Не удалось восстановить оформление",Toast.LENGTH_SHORT).show();}
                        }).setNegativeButton("Отмена",null).show();
                    else if(n==1)new AlertDialog.Builder(a).setTitle("Перезаписать оформление?").setPositiveButton("Сохранить",(x,y)->save(a,p,key)).setNegativeButton("Отмена",null).show();
                    else new AlertDialog.Builder(a).setTitle("Удалить сохранённое оформление?").setPositiveButton("Удалить",(x,y)->p.edit().remove(key).apply()).setNegativeButton("Отмена",null).show();
                }).setNegativeButton("Назад",null).show();
        }).setNegativeButton("Закрыть",null).show();
    }
    private static void save(Activity a,SharedPreferences p,String key){
        try{p.edit().putString(key,UnvrslBackup.export(a)).apply();Toast.makeText(a,"Оформление сохранено",Toast.LENGTH_SHORT).show();}
        catch(Exception e){Toast.makeText(a,"Не удалось сохранить",Toast.LENGTH_SHORT).show();}
    }
}