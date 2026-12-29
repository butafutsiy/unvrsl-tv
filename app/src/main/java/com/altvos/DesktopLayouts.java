package com.altvos;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Each desktop keeps its own visual settings while the shared Dock and providers stay intact. */
final class DesktopLayouts {
    static final String[] NAMES={"Сбалансированный","Часы","Виджеты","Приложения","Медиа"};
    static final String[] CLOCK_SIZES={"Маленькие","Средние","Большие","Очень большие"};
    private final LauncherActivity host;
    private final SharedPreferences prefs;
    private String selected="notes";
    private String previousCells;
    private int previousPreset;
    private static final String[] SHAPES={"S","M","L"};

    DesktopLayouts(LauncherActivity host) {
        this.host=host;
        prefs=host.getSharedPreferences("unvrsl_dashboard_v1",0);
    }
    int current(){return Math.max(0,Math.min(NAMES.length-1,prefs.getInt("desktop_layout",0)));}
    int pageDirection(){
        if(!prefs.getBoolean("desktop_pages",true))return 0;
        return prefs.getBoolean("media_first",false)?-1:1;
    }
    boolean pageAction(String action){
        if(host.appearance().active())return false;
        if(action.equals("desktop:pages")||action.equals("desktop:reverse")){
            String key=action.equals("desktop:pages")?"desktop_pages":"media_first";
            prefs.edit().putBoolean(key,!prefs.getBoolean(key,key.equals("desktop_pages"))).apply();
            return true;
        }
        if(!action.equals("desktop:nextPage")||pageDirection()==0)return false;
        return switchTo(current()==4?Math.max(0,Math.min(3,prefs.getInt("desktop_home",0))):4);
    }
    boolean titleEnabled(){return prefs.getBoolean("desktop_dock_title",true);}
    boolean titleToggle(){prefs.edit().putBoolean("desktop_dock_title",!titleEnabled()).apply();return true;}
    String selected(){return selected;}
    void initialize(){
        // Upgrades keep the existing Home geometry and clock preferences.
        SharedPreferences launcher=host.getSharedPreferences("unvrsl_altvos_v040",0);
        if(!prefs.getAll().isEmpty()||launcher.contains("favorites")||launcher.contains("clock"))return;
        AppearancePreview stage=host.appearance();
        stage.begin();
        defaults(0);
        stage.apply();
    }
    private void defaults(int target){
        AppearancePreview stage=host.appearance();
        String order=target==0?"vpn,spotify,rates,notes":target==2?"spotify,vpn,rates,notes,weather":"";
        stage.put(true,"order",String.join(",",DashboardPolicy.order(order)));
        for(String id:DashboardPolicy.IDS){
            if(!id.equals("vpn"))stage.put(true,"show_"+id,order.contains(id));
        }
        stage.put(true,"vpn_placement",target==0||target==2?2:0);
        stage.put(true,"center_clock",true);
        stage.put(true,"center_weather",target!=2);
        stage.put(true,"show_clock_date",true);
        stage.put(true,"clock_position",target>=2?8:0);
        stage.put(true,"clock_size",target==1?3:target>=2?0:1);
        stage.put(false,"clock",target!=4);
        stage.put(true,"grid_preset",target==2?5:0);
        stage.put(true,"grid_cells",target==2?"spotify=16,vpn=2,rates=3,notes=6,weather=7":"");
    }
    boolean switchTo(int target){
        if(target<0||target>=NAMES.length)return false;
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            int old=current();
            if(stage.active())return false;
            if(old==target)return true;
            stage.begin();
            try{
                JSONObject snapshot=desktopOnly(new JSONObject(host.dashboard().layoutSnapshot()));
                String next=prefs.getString("desktop_snapshot_"+target,"");
                if(next.isEmpty())defaults(target);
                else if(!host.dashboard().restoreScene(desktopOnly(new JSONObject(next))))return false;
                if(!stage.apply())return false;
                prefs.edit().putInt("desktop_home",target==4?old:target).putString("desktop_snapshot_"+old,snapshot.toString()).putInt("desktop_layout",target).apply();
                return true;
            }catch(org.json.JSONException malformed){return false;}
            finally{stage.cancel();}
        }
    }
    private static JSONObject desktopOnly(JSONObject snapshot){
        for(String key:new String[]{MotionPolicy.SIZE,MotionPolicy.GAP,MotionPolicy.OFFSET,MotionPolicy.ICONS}){
            snapshot.remove(key);
        }
        return snapshot;
    }

    DeviceSettings.Row[] rows(){
        List<DeviceSettings.Row> rows=new ArrayList<>();
        for(int i=0;i<NAMES.length;i++)rows.add(row(NAMES[i],i==current()?"✓":"","desktop:"+i));
        rows.add(row(current()==4?"Настройки рекомендаций":"Размер часов",current()==4?"":CLOCK_SIZES[clockSize()],current()==4?"page:widgets-media":"desktop:clockSize"));
        String favorites=host.favoritePackages();
        int pinned=favorites.isEmpty()||favorites.equals("-")?0:favorites.split("\n").length;
        rows.add(row("Избранное",pinned+" / "+CataloguePersistence.CAPACITY,"desktop:favorites"));
        rows.add(row("Название приложения над доком",titleEnabled()?"Вкл.":"Выкл.","desktop:title"));
        if(current()!=4)rows.add(row("Редактировать рабочий стол","","editor:begin"));
        rows.add(row("Настройки Dock","","page:home"));
        rows.add(row("Макеты и сохранённые копии","","page:widgets-layout"));
        rows.add(row("Листать страницы с края дока",pageDirection()==0?"Выкл.":"Вкл.","desktop:pages"));
        if(pageDirection()!=0)rows.add(row("Медиатека",pageDirection()==1?"Справа":"Слева","desktop:reverse"));
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    private int clockSize(){return Math.max(0,Math.min(3,host.dashboard().clockSize()));}
    boolean clockSize(int direction){
        host.appearance().put(true,"clock_size",Math.floorMod(clockSize()+(direction<0?-1:1),4));
        return true;
    }

    private static DeviceSettings.Row row(String title,String value,String action){return new DeviceSettings.Row(title,value,action);}
    void begin(String id){
        selected=DashboardPolicy.IDS.contains(id)?id:"clock".equals(id)?"clock":host.dashboard().visibleIds().stream().findFirst().orElse("clock");
        previousCells=null;
    }
    private int[] shapes(){
        if(selected.equals("vpn"))return new int[]{0};
        return new int[]{0,1,2};
    }
    DeviceSettings.Row[] editRows(){
        if(previousCells!=null)return new DeviceSettings.Row[]{
            row("Подтвердить перестановку","","editor:accept"),row("Вернуть позиции","","editor:reject")};
        DashboardWidgets dashboard=host.dashboard();
        List<DeviceSettings.Row> rows=new ArrayList<>();
        rows.add(row("Элемент",selected.equals("clock")?"Часы":dashboard.label(selected),"editor:select"));
        boolean widgets=current()==0||current()==2;
        if(!selected.equals("clock")&&widgets){
            List<String> visible=dashboard.visibleIds();
            if(visible.contains(selected)){
                int shape=DashboardGrid.kind(dashboard.gridCell(selected));
                for(int size:shapes())rows.add(row("Размер "+SHAPES[size],shape==size?"✓":"","editor:size:"+size));
                rows.add(row("Столбец",DashboardGrid.coordinate(dashboard.gridCell(selected)),"editor:x"));
                rows.add(row("Ряд",DashboardGrid.coordinate(dashboard.gridCell(selected)),"editor:y"));
                rows.add(row("Убрать виджет","","editor:toggle"));
            }else rows.add(row("Добавить виджет","","editor:toggle"));
        }
        rows.add(row("Размер часов",CLOCK_SIZES[clockSize()],"desktop:clockSize"));
        rows.add(row("Дата",dashboard.showClockDate()?"Вкл.":"Выкл.","widget:clockDate"));
        rows.add(row("Погода у часов",dashboard.centerWeather()?"Вкл.":"Выкл.","widget:clockWeather"));
        rows.add(row("Сохранить","","editor:save"));
        rows.add(row("Отмена","","editor:cancel"));
        rows.add(row("Листать страницы с края дока",pageDirection()==0?"Выкл.":"Вкл.","desktop:pages"));
        if(pageDirection()!=0)rows.add(row("Медиатека",pageDirection()==1?"Справа":"Слева","desktop:reverse"));
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    boolean edit(String op,int dir){
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!stage.active())return false;
            if(previousCells!=null){
                if(op.equals("reject")){
                    stage.put(true,"grid_cells",previousCells);
                    stage.put(true,"grid_preset",previousPreset);
                }else if(!op.equals("accept"))return false;
                previousCells=null;
                return true;
            }
            if(op.equals("select")){
                if(current()==1||current()>=3){selected="clock";return true;}
                List<String> ids=new ArrayList<>(DashboardPolicy.IDS);
                ids.add("clock");
                selected=ids.get(Math.floorMod(ids.indexOf(selected)+(dir<0?-1:1),ids.size()));
                return true;
            }
            if(selected.equals("clock")||current()==1||current()>=3)return false;
            DashboardWidgets widgets=host.dashboard();
            List<String> ids=widgets.visibleIds();
            if(op.equals("toggle")){
                if(!ids.contains(selected)&&ids.size()>=((current()==2)?5:4))return false;
                if(current()==2&&selected.equals("weather")){
                    stage.put(true,"show_weather",!ids.contains("weather"));
                    return true;
                }
                if(!widgets.previewWidgetAction("preview:widgetToggle:"+selected))return false;
                return true;
            }
            if(!ids.contains(selected))return false;
            String raw=widgets.gridCells();
            Map<String,Integer> before=DashboardGrid.resolve(ids,raw);
            int old=before.get(selected);
            String next;
            if(op.startsWith("size:")){
                int size=Integer.parseInt(op.substring(5));
                boolean valid=false;
                for(int shape:shapes())valid|=size==shape;
                if(!valid)return false;
                next=DashboardGrid.resize(ids,raw,selected,size);
            }else if(op.equals("x")||op.equals("y"))next=DashboardGrid.edit(ids,raw,selected,op,dir);
            else return false;
            if(next==null)return false;
            Map<String,Integer> after=DashboardGrid.resolve(ids,next);
            for(String id:ids)if(!id.equals(selected)&&!before.get(id).equals(after.get(id))){
                previousCells=raw;
                previousPreset=widgets.gridPreset();
                break;
            }
            stage.put(true,"grid_cells",next);
            stage.put(true,"grid_preset",5);
            return true;
        }
    }
}
