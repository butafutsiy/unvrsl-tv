package com.altvos;

import java.util.LinkedHashMap;
import java.util.Map;

/** Pure typed overlay: dirty keys only, no persistence, no external side effects. */
final class PreviewValues {
    private boolean active;
    private final Map<String,Object> launcher = new LinkedHashMap<>();
    private final Map<String,Object> dashboard = new LinkedHashMap<>();
    boolean active(){return active;}
    void begin(){if(!active){launcher.clear();dashboard.clear();active=true;}}
    void cancel(){active=false;launcher.clear();dashboard.clear();}
    boolean reset(){if(!active)return false;launcher.clear();dashboard.clear();return true;}
    static boolean allowed(boolean dash,String key){
        if(!dash) return MotionPolicy.allowed(key)||java.util.Arrays.asList("glass","zoom","clock","shelf","youtube","navigationSounds","dim").contains(key);
        if(java.util.Arrays.asList("desktop_layout","desktop_dock_title","center_clock","clock_position","clock_style","clock_size","widget_alignment","glass_material","widget_glass_style","widget_ink_mode","center_weather","show_clock_date","order","vpn_placement","note_preview","grid_preset","grid_cells","grid_legacy","grid_custom","grid_slot_1","grid_slot_2","grid_slot_3").contains(key))return true;
        if(DashboardContent.VISUAL_KEYS.contains(key))return true;
        if(key.startsWith("widget_size_"))return DashboardPolicy.canSize(key.substring(12));
        if(key.startsWith("wide_"))return DashboardPolicy.canWide(key.substring(5));
        return key.startsWith("show_")&&DashboardPolicy.IDS.contains(key.substring(5))&&!key.equals("show_vpn");
    }
    static boolean actionAllowed(String action){
        if("wall:dim".equals(action)||MotionPolicy.actionAllowed(action))return true;
        if(action.startsWith("toggle:"))return allowed(false,action.substring(7))&&!action.equals("toggle:dim");
        if(java.util.Arrays.asList("widget:clock","widget:clockStyle","widget:clockSize","widget:align","widget:material","widget:glassStyle","widget:inkMode","widget:clockWeather","widget:clockDate","widget:vpnPlacement","widget:notePreview","widget:gridPreset").contains(action))return true;
        if(action.matches("widget:(save|load)Layout:[1-3]"))return true;
        if(DashboardContent.actionAllowed(action))return true;
        if(action.startsWith("widget:gridSize:"))return DashboardPolicy.canSize(action.substring(16));
        if(action.startsWith("widget:gridX:")||action.startsWith("widget:gridY:"))return DashboardPolicy.canSize(action.substring(13));
        if(action.startsWith("widget:size:"))return DashboardPolicy.canSize(action.substring(12));
        if(action.startsWith("widget:show:"))return allowed(true,"show_"+action.substring(12));
        if(action.startsWith("widget:move:"))return DashboardPolicy.IDS.contains(action.substring(12));
        return false;
    }
    private Map<String,Object> map(boolean dash){return dash?dashboard:launcher;}
    Object get(boolean dash,String key,Object original){return active&&allowed(dash,key)?map(dash).getOrDefault(key,original):original;}
    boolean put(boolean dash,String key,Object value){
        if(!active||!allowed(dash,key))return false;
        map(dash).put(key,value);return true;
    }
    Map<String,Object> changes(boolean dash){return new LinkedHashMap<>(map(dash));}
}
