package com.altvos;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;

/** Activity-local transaction, one editor per changed preferences file at Apply.
 * No global SharedPreferences wrapper: unrelated phone, provider and data operations
 * retain their existing committed behavior and cannot enter this overlay.
 */
final class AppearancePreview {
    private final SharedPreferences launcher,dashboard;
    private final PreviewValues values=new PreviewValues();
    AppearancePreview(Context host){
        launcher=host.getSharedPreferences("unvrsl_altvos_v040",Context.MODE_PRIVATE);
        dashboard=host.getSharedPreferences("unvrsl_dashboard_v1",Context.MODE_PRIVATE);
    }
    private SharedPreferences prefs(boolean dash){return dash?dashboard:launcher;}
    synchronized boolean active(){return values.active();}
    synchronized boolean begin(){values.begin();return true;}
    synchronized boolean cancel(){values.cancel();return true;}
    synchronized boolean reset(){return values.reset();}
    synchronized boolean apply(){
        if(!values.active())return false;
        // Only the dirty allowlisted visual keys; preserve unrelated concurrently
        // edited notes/cache/settings and phone configuration.
        for(boolean dash:new boolean[]{false,true}){
            Map<String,Object> changes=values.changes(dash);
            if(changes.isEmpty())continue;
            SharedPreferences.Editor editor=prefs(dash).edit();
            for(Map.Entry<String,Object> e:changes.entrySet())write(editor,e.getKey(),e.getValue());
            editor.apply();
        }
        values.cancel();return true;
    }
    private static void write(SharedPreferences.Editor editor,String key,Object value){
        if(value instanceof Boolean)editor.putBoolean(key,(Boolean)value);
        else if(value instanceof Integer)editor.putInt(key,(Integer)value);
        else if(value instanceof String)editor.putString(key,(String)value);
        else throw new IllegalArgumentException("Invalid appearance value");
    }
    synchronized boolean bool(boolean dash,String key,boolean fallback){return (Boolean)values.get(dash,key,prefs(dash).getBoolean(key,fallback));}
    synchronized int integer(boolean dash,String key,int fallback){return (Integer)values.get(dash,key,prefs(dash).getInt(key,fallback));}
    synchronized String string(boolean dash,String key,String fallback){return (String)values.get(dash,key,prefs(dash).getString(key,fallback));}
    synchronized void put(boolean dash,String key,Object value){
        if(values.active()){
            if(!values.put(dash,key,value))throw new IllegalArgumentException("Not a visual setting");
            return;
        }
        if(!PreviewValues.allowed(dash,key))throw new IllegalArgumentException("Not a visual setting");
        SharedPreferences.Editor editor=prefs(dash).edit();write(editor,key,value);editor.apply();
    }
}
