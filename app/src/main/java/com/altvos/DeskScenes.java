package com.altvos;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Calendar;

/** Explicitly selected, TV-local desks. No provider cache, tokens or note bodies. */
final class DeskScenes {
    static final String[] NAMES={"Основная","Утро","Кино","Ночь","Минимализм","Моя сцена 1","Моя сцена 2","Моя сцена 3"};
    private final LauncherActivity host;
    private final SharedPreferences prefs;
    private int pending=-1;
    private JSONObject incoming;
    private String leaving;
    private long checked=-1;
    private boolean refresh;
    DeskScenes(LauncherActivity host){
        this.host=host;
        prefs=host.getSharedPreferences("unvrsl_altvos_v040",Context.MODE_PRIVATE);
    }
    int current(){return Math.max(0,Math.min(NAMES.length-1,prefs.getInt("desk",0)));}
    int selected(){return pending<0?current():pending;}
    private String key(int scene){return "desk_snapshot_"+scene;}
    private boolean auto(){return prefs.getBoolean("desk_auto",false);}
    private JSONObject capture()throws Exception{
        JSONObject out=new JSONObject();
        out.put("layout",new JSONObject(host.dashboard().layoutSnapshot()));
        out.put("favorites",host.favoritePackages());
        for(String k:new String[]{"grid_custom","grid_legacy"})out.put(k,host.appearance().string(true,k,""));
        out.put("wall",host.walls.enabled()).put("phone",host.walls.phoneActive()).put("baikal",host.walls.baikal());
        out.put("local",prefs.getBoolean("local",false));
        out.put("category",host.walls.value("category")).put("dim",host.walls.value("dim"));
        return out;
    }
    private static final String[] SAVERS={"Выкл.","Часы","Фоторамка","Погода","Обложка"};
    private static final int[] DELAYS={1,3,5,10,15};
    int saver(){return Math.max(0,Math.min(4,prefs.getInt("idle_mode",0)));}
    int delay(){return DELAYS[Math.max(0,Math.min(4,prefs.getInt("idle_delay",2)))];}
    DeviceSettings.Row[] rows(){
        ArrayList<DeviceSettings.Row> list=new ArrayList<>();
        list.add(new DeviceSettings.Row("По времени",auto()?"Вкл.":"Выкл.","desk:auto"));
        if(auto())list.add(new DeviceSettings.Row("06 Утро · 11 Основная","18 Кино · 23 Ночь",""));
        for(int i=0;i<NAMES.length;i++)list.add(new DeviceSettings.Row(NAMES[i],
            i==current()?"Активна":prefs.contains(key(i))?"Сохранена":i<5?"Готовая":"Создать из текущей","desk:"+i));
        list.add(new DeviceSettings.Row("Заставка",SAVERS[saver()],"desk:idle"));
        if(saver()!=0)list.add(new DeviceSettings.Row("Бездействие",delay()+" мин","desk:delay"));
        list.add(new DeviceSettings.Row("Экспорт сцены","Без фото","desk:export"));
        if(host.walls.phoneActive())list.add(new DeviceSettings.Row("Экспорт с фото","Личные обои","desk:photo"));
        list.add(new DeviceSettings.Row("Восстановить","Просмотр","desk:import"));
        return list.toArray(new DeviceSettings.Row[0]);
    }
    void restored(){refresh=true;}
    void discard(){pending=-1;incoming=null;leaving=null;}
    // Called with appearance locked. Only visual changes enter the live draft.
    boolean preview(int target){
        AppearancePreview stage=host.appearance();
        if(!stage.active()||target<0||target>=NAMES.length)return false;
        try{
            JSONObject next=new JSONObject(prefs.getString(key(target),"{}"));
            if(next.has("layout"))next.getJSONObject("layout").getString("order");
            stage.reset();
            discard();
            if(current()==target)return true;
            leaving=capture().toString();
            if(next.has("layout")){
                if(!host.dashboard().restoreScene(next.getJSONObject("layout"))){stage.reset();discard();return false;}
                for(String k:new String[]{"grid_custom","grid_legacy"})stage.put(true,k,next.optString(k,""));
                stage.put(false,"dim",Math.max(0,Math.min(5,next.optInt("dim",0))));
            }else if(target>0&&target<5){
                int template=target==1?2:target==2?3:target==3?4:1;
                host.dashboard().useTemplate(template);
                stage.put(false,"dim",target==3?5:target==2?3:0);
            }
            pending=target;
            incoming=next;
            return true;
        }catch(Exception invalid){stage.reset();discard();return false;}
    }
    boolean commit(){
        if(pending<0)return host.appearance().apply();
        SharedPreferences.Editor edit=prefs.edit().putString(key(current()),leaving).putInt("desk",pending);
        String favorites=incoming.optString("favorites",host.favoritePackages());
        if(!"-".equals(favorites))edit.putString("favorites",favorites);
        edit.putBoolean("wall",incoming.optBoolean("wall",false));
        edit.putBoolean("baikal",incoming.optBoolean("baikal",false));
        edit.putBoolean("local",incoming.optBoolean("local",false)&&prefs.getInt("count",0)>0);
        edit.putBoolean("phoneWall",incoming.optBoolean("phone",false)&&host.walls.scenePhoto(pending).isFile());
        edit.putInt("category",incoming.optInt("category",0));
        edit.putLong("phoneEpoch",System.currentTimeMillis());
        if(!host.appearance().apply())return false;
        edit.apply();
        discard();
        refresh=true;
        return true;
    }
    boolean apply(String op,int dir){
        boolean ok;
        synchronized(host.appearance()){
            if(host.appearancePreviewActive())return false;
            if(op.equals("export")||op.equals("photo")||op.equals("import"))return host.backup.pick(op);
            if(op.equals("idle")||op.equals("delay")){
                String key=op.equals("idle")?"idle_mode":"idle_delay";
                prefs.edit().putInt(key,Math.floorMod(prefs.getInt(key,op.equals("idle")?0:2)+(dir<0?-1:1),5)).apply();
                refresh=true;
                return true;
            }
            if(op.equals("auto")){
                prefs.edit().putBoolean("desk_auto",!auto()).remove("desk_period").apply();
                checked=-1;
                return true;
            }
            if(!op.matches("[0-7]"))return false;
            host.appearance().begin();
            ok=preview(Integer.parseInt(op))&&commit();
            if(!ok){host.appearance().cancel();discard();}
        }
        return ok;
    }
    boolean tick(boolean home){
        if(!home)return false;
        long minute=System.currentTimeMillis()/60000L;
        if(checked!=minute&&auto()&&!host.appearancePreviewActive()){
            checked=minute;
            Calendar now=Calendar.getInstance();
            int h=now.get(Calendar.HOUR_OF_DAY);
            int next=h<6||h>=23?3:h<11?1:h<18?0:2;
            if(next!=prefs.getInt("desk_period",-1)&&(next==current()||apply(String.valueOf(next),0)))
                prefs.edit().putInt("desk_period",next).apply();
        }
        synchronized(host.appearance()){
            if(!refresh)return false;
            refresh=false;
        }
        host.walls.sceneChanged();
        return true;
    }
}
