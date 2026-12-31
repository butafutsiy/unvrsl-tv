package com.altvos;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Each desktop keeps its own visual settings while the shared Dock and providers stay intact. */
final class DesktopLayouts {
    static final String[] NAMES={"Сбалансированный","Часы","Виджеты","Приложения"};
    static final String[] CLOCK_SIZES={"Очень маленькие","Маленькие","Средние","Большие","Очень большие"};
    private final LauncherActivity host;
    private final SharedPreferences prefs;
    private String selected="notes";
    private String previousCells;
    private int previousPreset;
    private boolean moving;
    private String moveCells,moveOrder;
    private int movePreset;
    private static final String[] SHAPES={"S","M","L"};

    DesktopLayouts(LauncherActivity host) {
        this.host=host;
        prefs=host.getSharedPreferences("unvrsl_dashboard_v1",0);
    }
    static int validMode(int mode){return DesktopLayoutPolicy.mode(mode);}
    int current(){return validMode(host.appearance().integer(true,"desktop_layout",0));}
    int pageDirection(){return 0;}
    boolean pageAction(String action){return false;}
    boolean titleEnabled(){return host.appearance().bool(true,"desktop_dock_title",true);}
    boolean titleToggle(){host.appearance().put(true,"desktop_dock_title",!titleEnabled());return true;}
    String selected(){return selected;}
    void initialize(){
        SharedPreferences launcher=host.getSharedPreferences("unvrsl_altvos_v040",0);
        AppearancePreview stage=host.appearance();
        int raw=prefs.getInt("desktop_layout",0);
        // Code35 could leave Media active with its own hide-all geometry.
        // Restore the last balanced snapshot without touching other saved
        // desktops, providers, favourites or wallpapers.
        if(raw!=validMode(raw)){
            stage.begin();
            try{
                String saved=prefs.getString("desktop_snapshot_0","");
                if(saved.isEmpty()||!host.dashboard().restoreScene(desktopOnly(new JSONObject(saved))))defaults(0);
                stage.put(true,"desktop_layout",0);
                stage.apply();
            }catch(org.json.JSONException bad){stage.cancel();stage.begin();defaults(0);stage.put(true,"desktop_layout",0);stage.apply();}
            finally{stage.cancel();}
        }else if(prefs.getAll().isEmpty()&&!launcher.contains("favorites")&&!launcher.contains("clock")){
            stage.begin();defaults(0);stage.apply();
        }
        // Recover the common Code35 editor regression: ordinary two-card
        // balanced layout was irreversibly converted into a full-width grid.
        // Preserve the old custom geometry as a separate fallback. Only a
        // detected one-row pair is migrated; purposeful multi-row grids stay.
        if(!prefs.getBoolean("compact_row_repaired_v36",false)){
            if(current()==0&&host.dashboard().gridPreset()==5){
                List<String> ids=host.dashboard().visibleIds();
                Map<String,Integer> cells=DashboardGrid.resolve(ids,host.dashboard().gridCells());
                if(DesktopLayoutPolicy.stretchedPair(current(),host.dashboard().gridPreset(),ids,cells)){
                    stage.begin();
                    stage.put(true,"grid_custom",host.dashboard().layoutSnapshot());
                    compactRow();
                    stage.apply();
                }
            }
            prefs.edit().putBoolean("compact_row_repaired_v36",true).apply();
        }
    }
    private void compactRow(){
        AppearancePreview stage=host.appearance();
        stage.put(true,"grid_preset",0);
        stage.put(true,"widget_alignment",1);
        for(String id:DashboardPolicy.IDS)stage.put(true,"widget_size_"+id,0);
    }
    private void defaults(int target){
        AppearancePreview stage=host.appearance();
        String order=target==0?"rates,notes":target==2?"spotify,vpn,rates,notes,weather":"";
        stage.put(true,"order",String.join(",",DashboardPolicy.order(order)));
        for(String id:DashboardPolicy.IDS){
            if(!id.equals("vpn"))stage.put(true,"show_"+id,order.contains(id));
        }
        stage.put(true,"vpn_placement",target==2?2:0);
        stage.put(true,"center_clock",true);
        stage.put(true,"center_weather",target!=2);
        stage.put(true,"show_clock_date",true);
        stage.put(true,"clock_position",target>=2?8:target==0?6:0);
        stage.put(true,"clock_size",target==1?4:target>=2?0:3);
        stage.put(false,"clock",true);
        if(target==0)compactRow();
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
                stage.put(true,"desktop_layout",target);
                if(!stage.apply())return false;
                prefs.edit().putInt("desktop_home",target).putString("desktop_snapshot_"+old,snapshot.toString()).apply();
                return true;
            }catch(org.json.JSONException malformed){return false;}
            finally{stage.cancel();}
        }
    }
    static JSONObject desktopOnly(JSONObject snapshot){
        for(String key:new String[]{MotionPolicy.SIZE,MotionPolicy.GAP,MotionPolicy.OFFSET,MotionPolicy.ICONS,MotionPolicy.LABELS,MotionPolicy.ZOOM,MotionPolicy.MODE,MotionPolicy.QUALITY,MotionPolicy.AVATAR,MotionPolicy.SHAPE,"desktop_layout","desktop_dock_title","glass_material","widget_glass_style","widget_ink_mode","glass","zoom","shelf","youtube","dim"}){
            snapshot.remove(key);
        }
        return snapshot;
    }

    DeviceSettings.Row[] rows(){
        List<DeviceSettings.Row> rows=new ArrayList<>();
        rows.add(row("Редактировать рабочий стол","","editor:begin"));
        rows.add(row("Макет",NAMES[current()],"page:desktop-layouts"));
        rows.add(row("Оформление",host.appearance().bool(false,"glass",true)?"Стекло":"Без стекла","page:widgets-glass"));
        rows.add(row("Обои","","page:wall"));
        rows.add(row("Виджеты","","page:widgets"));
        rows.add(row("Часы и дата","","page:widgets-clock"));
        rows.add(row("Dock","","page:home"));
        rows.add(row("Сохранённые копии","","page:widgets-layout"));
        rows.add(row("Сцены и расписание","","page:desks"));
        return rows.toArray(new DeviceSettings.Row[0]);
    }

    DeviceSettings.Row[] layoutRows(){
        List<DeviceSettings.Row> rows=new ArrayList<>();
        for(int i=0;i<NAMES.length;i++)rows.add(row(NAMES[i],i==current()?"✓":"","desktop:"+i));
        if(current()==2)rows.add(row("Компоновка сетки",host.dashboard().gridPresetLabel(),"widget:gridPreset"));
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    private int clockSize(){return Math.max(0,Math.min(4,host.dashboard().clockSize()));}
    boolean clockSize(int direction){
        host.appearance().put(true,"clock_size",Math.floorMod(clockSize()+(direction<0?-1:1),CLOCK_SIZES.length));
        return true;
    }

    private static DeviceSettings.Row row(String title,String value,String action){return new DeviceSettings.Row(title,value,action);}
    void begin(String id){
        if("add".equals(id)){
            selected=DashboardPolicy.IDS.stream().filter(x->!host.dashboard().enabled(x)).findFirst().orElse("clock");
        }else selected=DashboardPolicy.IDS.contains(id)?id:"clock".equals(id)?"clock":host.dashboard().visibleIds().stream().findFirst().orElse("clock");
        previousCells=null;
        moving=false;
    }
    private int[] shapes(){
        if(selected.equals("vpn")&&host.dashboard().gridActive())return new int[]{0};
        return new int[]{0,1,2};
    }
    DeviceSettings.Row[] editRows(){
        if(moving)return new DeviceSettings.Row[]{
            row("Готово",host.dashboard().label(selected),"editor:moveDone"),
            row(host.dashboard().gridActive()?"Стрелки перемещают карточку":"Влево и вправо: перемещение","",""),
            row("Назад отменяет перемещение","","")};
        if(previousCells!=null)return new DeviceSettings.Row[]{
            row("Подтвердить перестановку","","editor:accept"),row("Вернуть позиции","","editor:reject")};
        DashboardWidgets dashboard=host.dashboard();
        List<DeviceSettings.Row> rows=new ArrayList<>();
        rows.add(row("Элемент",selected.equals("clock")?"Часы":dashboard.label(selected)+(dashboard.visibleIds().contains(selected)?" · На экране":" · Не добавлен"),"editor:select"));
        boolean widgets=current()==0||current()==2;
        if(!selected.equals("clock")&&widgets){
            List<String> visible=dashboard.visibleIds();
            if(visible.contains(selected)){
                boolean grid=dashboard.gridActive();
                int shape=grid?DashboardGrid.kind(dashboard.gridCell(selected)):rowShape(dashboard.cardSize(selected));
                for(int size:shapes())rows.add(row("Размер "+SHAPES[size],shape==size?"✓":"","editor:size:"+size));
                if(grid){
                    rows.add(row("Столбец",DashboardGrid.coordinate(dashboard.gridCell(selected)),"editor:x"));
                    rows.add(row("Ряд",DashboardGrid.coordinate(dashboard.gridCell(selected)),"editor:y"));
                }else {
                    rows.add(row("Позиция в ряду",(visible.indexOf(selected)+1)+" / "+visible.size(),"editor:x"));
                }
                rows.add(row("Переместить стрелками","OK","editor:moveStart"));
                rows.add(row("Убрать виджет","","editor:toggle"));
            }else rows.add(row("Добавить виджет","","editor:toggle"));
        }
        if(current()==0){
            if(!dashboard.gridActive()&&!dashboard.visibleIds().isEmpty())rows.add(row("Свободная сетка","4 столбца · 2 ряда","editor:grid"));
            rows.add(row("Вернуть компактный ряд","M · Центр","editor:compact"));
        }
        rows.add(row("Размер часов",CLOCK_SIZES[clockSize()],"desktop:clockSize"));
        rows.add(row("Дата",dashboard.showClockDate()?"Вкл.":"Выкл.","widget:clockDate"));
        rows.add(row("Погода у часов",dashboard.centerWeather()?"Вкл.":"Выкл.","widget:clockWeather"));
        rows.add(row("Сохранить","","editor:save"));
        rows.add(row("Отмена","","editor:cancel"));
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    // Balanced row uses independent S/M/L widths, not a full-screen grid.
    static int rowShape(int size){return DesktopLayoutPolicy.rowShape(size);}
    static int rowSize(int shape){return DesktopLayoutPolicy.rowSize(shape);}
    boolean edit(String op,int dir){
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!stage.active())return false;
            if(moving){
                if(op.equals("moveCancel")){
                    stage.put(true,"grid_cells",moveCells);
                    stage.put(true,"grid_preset",movePreset);
                    stage.put(true,"order",moveOrder);
                    moving=false;
                    return true;
                }
                if(op.equals("moveDone")){moving=false;return true;}
                DashboardWidgets dashboard=host.dashboard();
                if(!op.equals("moveX")&&!op.equals("moveY"))return false;
                if(!dashboard.gridActive()){
                    return op.equals("moveX")&&dashboard.previewWidgetAction("preview:widgetMove:"+selected+":"+(dir<0?-1:1));
                }
                String next=DashboardGrid.edit(dashboard.visibleIds(),dashboard.gridCells(),selected,op.equals("moveX")?"x":"y",dir);
                if(next==null)return false;
                stage.put(true,"grid_cells",next);
                stage.put(true,"grid_preset",5);
                return true;
            }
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
            if(op.equals("compact")&&current()==0){
                if(host.dashboard().gridActive())stage.put(true,"grid_custom",host.dashboard().layoutSnapshot());
                compactRow();
                return true;
            }
            DashboardWidgets widgets=host.dashboard();
            List<String> ids=widgets.visibleIds();
            if(op.equals("grid")&&current()==0&&!widgets.gridActive()&&!ids.isEmpty()){
                stage.put(true,"grid_legacy",widgets.layoutSnapshot());
                java.util.Map<String,Integer> shapes=new java.util.LinkedHashMap<>();
                for(String id:ids)shapes.put(id,id.equals("vpn")?0:rowShape(widgets.cardSize(id)));
                java.util.Map<String,Integer> retained=DashboardGrid.parse(widgets.gridCells());
                retained.putAll(DashboardGrid.parse(DashboardGrid.fromRow(ids,shapes)));
                stage.put(true,"grid_cells",DashboardGrid.encode(retained));
                stage.put(true,"grid_preset",5);
                return true;
            }
            if(selected.equals("clock")||current()==1||current()>=3)return false;
            if(op.equals("toggle")){
                if(!ids.contains(selected)&&ids.size()>=((current()==2)?5:4))return false;
                if(selected.equals("weather")){
                    stage.put(true,"center_weather",false);
                    stage.put(true,"show_weather",!ids.contains("weather"));
                    return true;
                }
                if(!widgets.previewWidgetAction("preview:widgetToggle:"+selected))return false;
                return true;
            }
            if(!ids.contains(selected))return false;
            if(op.equals("moveStart")){
                moveCells=widgets.gridCells();
                movePreset=widgets.gridPreset();
                moveOrder=stage.string(true,"order","notes,weather,rates,news");
                moving=true;
                return true;
            }
            if(!widgets.gridActive()){
                if(op.startsWith("size:")){
                    int size=Integer.parseInt(op.substring(5));
                    if(size<0||size>2)return false;
                    stage.put(true,"widget_size_"+selected,rowSize(size));
                    return true;
                }
                if(op.equals("x"))return widgets.previewWidgetAction("preview:widgetMove:"+selected+":"+(dir<0?-1:1));
                return false;
            }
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
