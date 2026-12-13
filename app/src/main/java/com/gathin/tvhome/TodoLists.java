package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** Local, profile-specific lists. All mobile writes are validated and check the version that was edited. */
final class TodoLists {
    static final int MAX_LISTS=6,MAX_ITEMS=20,MAX_TOTAL=60,MAX_TEXT=120;
    private TodoLists(){}
    private static String text(JSONObject o,String key,int max)throws Exception{
        Object value=o.get(key);if(!(value instanceof String))throw new IllegalArgumentException(key);
        String s=((String)value).trim();if(s.isEmpty()||s.length()>max)throw new IllegalArgumentException(key);
        for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))throw new IllegalArgumentException(key);
        return s;
    }
    static JSONArray validate(JSONArray source)throws Exception{
        if(source.length()>MAX_LISTS)throw new IllegalArgumentException("Lists");
        JSONArray clean=new JSONArray();int total=0;
        for(int i=0;i<source.length();i++){
            JSONObject row=source.getJSONObject(i);String title=text(row,"title",60);
            JSONArray items=row.getJSONArray("items"),next=new JSONArray();
            if(items.length()>MAX_ITEMS||(total+=items.length())>MAX_TOTAL)throw new IllegalArgumentException("Items");
            for(int j=0;j<items.length();j++){
                JSONObject item=items.getJSONObject(j);Object done=item.get("done");
                if(!(done instanceof Boolean))throw new IllegalArgumentException("Done");
                next.put(new JSONObject().put("text",text(item,"text",MAX_TEXT)).put("done",done));
            }
            clean.put(new JSONObject().put("title",title).put("items",next));
        }
        return clean;
    }
    static JSONArray load(HubData d,int p){
        try{return validate(new JSONArray(d.get(p,"todo")));}catch(Exception e){return new JSONArray();}
    }
    static String revision(JSONArray lists)throws Exception{
        byte[] raw=MessageDigest.getInstance("SHA-256").digest(lists.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder s=new StringBuilder();for(byte b:raw)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
    }
    static JSONObject state(HubData d,int p)throws Exception{
        JSONArray list=load(d,p);return new JSONObject().put("profile",p).put("revision",revision(list)).put("lists",list);
    }
    static void save(HubData d,int p,JSONArray lists)throws Exception{d.put(p,"todo",validate(lists).toString());}
    static String summary(HubData d,int p){
        JSONArray lists=load(d,p);StringBuilder out=new StringBuilder();int all=0,done=0,shown=0;
        for(int i=0;i<lists.length();i++){
            JSONArray items=lists.optJSONObject(i).optJSONArray("items");
            for(int j=0;j<items.length();j++){JSONObject item=items.optJSONObject(j);all++;if(item.optBoolean("done"))done++;}
        }
        if(lists.length()>0){
            out.append("Выполнено ").append(done).append("/").append(all);
            for(int i=0;i<lists.length()&&shown<3;i++){
                JSONArray items=lists.optJSONObject(i).optJSONArray("items");
                for(int j=0;j<items.length()&&shown<3;j++){
                    JSONObject item=items.optJSONObject(j);if(item.optBoolean("done"))continue;
                    out.append("\n□ ").append(item.optString("text"));shown++;
                }
            }
        }
        String notes=d.get(p,"notes");
        if(!notes.isEmpty()){if(out.length()>0)out.append("\n");out.append(notes);}
        return out.length()==0?"Добавить заметку или список":out.toString();
    }
    static void open(Activity a,HubData d,int p,Runnable changed){
        JSONArray lists=load(d,p);String[] titles=new String[lists.length()+1];
        titles[0]="Обычная заметка";
        for(int i=0;i<lists.length();i++){
            JSONObject list=lists.optJSONObject(i);JSONArray items=list.optJSONArray("items");int done=0;
            for(int j=0;j<items.length();j++)if(items.optJSONObject(j).optBoolean("done"))done++;
            titles[i+1]=list.optString("title")+" · "+done+"/"+items.length();
        }
        new AlertDialog.Builder(a).setTitle("Заметки и списки").setItems(titles,(dialog,i)->{
            if(i==0){
                android.widget.EditText edit=new android.widget.EditText(a);edit.setMinLines(3);edit.setText(d.get(p,"notes"));
                edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
                new AlertDialog.Builder(a).setTitle("Заметка").setView(edit).setPositiveButton("Сохранить",(dd,n)->{d.put(p,"notes",edit.getText().toString());changed.run();}).setNegativeButton("Отмена",null).show();
            }else check(a,d,p,i-1,changed);
        }).setNeutralButton("Как добавить",(dialog,i)->new AlertDialog.Builder(a).setTitle("Редактор списков")
            .setMessage("Откройте веб-пульт UNVRSL TV на телефоне, затем Дизайн → Списки. Там можно создавать, переименовывать и удалять списки и задачи. На ТВ отмечайте выполнение.").setPositiveButton("Готово",null).show()).setNegativeButton("Назад",null).show();
    }
    private static void check(Activity a,HubData d,int p,int index,Runnable changed){
        JSONArray lists=load(d,p);JSONObject list=lists.optJSONObject(index);if(list==null)return;
        JSONArray items=list.optJSONArray("items");String[] names=new String[items.length()];boolean[] checked=new boolean[items.length()];
        for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);names[i]=item.optString("text");checked[i]=item.optBoolean("done");}
        final String expected;try{expected=revision(lists);}catch(Exception e){return;}
        new AlertDialog.Builder(a).setTitle(list.optString("title")).setMultiChoiceItems(names,checked,(dialog,i,value)->checked[i]=value)
            .setPositiveButton("Сохранить",(dialog,n)->{
                try{
                    if(!expected.equals(revision(load(d,p))))throw new IllegalStateException("Changed");
                    for(int i=0;i<items.length();i++)items.getJSONObject(i).put("done",checked[i]);
                    save(d,p,lists);changed.run();
                }catch(Exception e){android.widget.Toast.makeText(a,"Список изменился. Откройте его заново.",android.widget.Toast.LENGTH_SHORT).show();}
            }).setNegativeButton("Назад",(dialog,n)->open(a,d,p,changed)).show();
    }
}