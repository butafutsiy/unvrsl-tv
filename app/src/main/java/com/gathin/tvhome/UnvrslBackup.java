package com.gathin.tvhome;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Explicit allowlist, no secrets, location, notes, remote keys or cached data. */
final class UnvrslBackup {
    private static final String[] BOOLS={"animations","advanced_effects","scene_depth"};
    private static final String[] INTS={"columns",Config.ROWS_BELOW_DOCK_KEY,Config.DOCK_OPACITY_KEY};
    private static final String[] WIDGETS=ScenePolicy.KEYS;
    private static SharedPreferences settings(Context c){return c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);}
    private static SharedPreferences hub(Context c){return c.getSharedPreferences("unvrsl_hub",Context.MODE_PRIVATE);}
    static String export(Context c)throws Exception{
        JSONObject root=new JSONObject().put("schema",1), appearance=new JSONObject(), panel=new JSONObject();
        SharedPreferences s=settings(c),h=hub(c);
        for(String k:BOOLS)if(s.contains(k))appearance.put(k,s.getBoolean(k,false));
        for(String k:INTS)if(s.contains(k))appearance.put(k,s.getInt(k,0));
        if(s.contains(Config.CLOCK_FORMAT_KEY))appearance.put(Config.CLOCK_FORMAT_KEY,s.getString(Config.CLOCK_FORMAT_KEY,"system"));
        SceneSettings scene=new SceneSettings(c);
        for(int i=0;i<Design.KEYS.length;i++)appearance.put(Design.KEYS[i],Design.value(s,i));
        appearance.put("scene_layout",scene.baseLayout()).put("scene_font",scene.font()).put("scene_size",scene.size()).put("scene_glass",scene.glass()).put("scene_position",scene.position());
        appearance.put("scene_schedule",new SceneSchedule(c).mode())
            .put("scene_night",new SceneSchedule(c).nightLayout())
            .put("scene_day_at",s.getInt("scene_day_at",420)).put("scene_night_at",s.getInt("scene_night_at",1320));
        appearance.put("scene_tile_style",s.getString("scene_tile_style","theme"));
        appearance.put(IdleOptions.MODE,IdleOptions.mode(c));if(s.contains(IdleOptions.MINUTES))appearance.put(IdleOptions.MINUTES,IdleOptions.minutes(c,0));
        DockOptions dock=new DockOptions(c);
        appearance.put(DockOptions.SCALE,dock.scale()).put(DockOptions.SHAPE,dock.shape()).put(DockOptions.SURFACE,dock.surface()).put(DockOptions.INSET,dock.inset()).put(DockOptions.NAMES,dock.names());
        HubData data=new HubData(c);
        panel.put("profile",HubPolicy.profile(h.getInt("profile",0)));
        for(int p=0;p<3;p++){
            for(String k:WIDGETS){String key="p"+p+"_"+k;panel.put(key,data.enabled(p,k));panel.put(key+"_place",data.place(p,k));panel.put(key+"_style",data.style(p,k));panel.put(key+"_size",data.size(p,k));}
            panel.put("p"+p+"_fx_codes",RateOptions.selected(data,p));
            String key="p"+p+"_forecast";panel.put(key,"days".equals(h.getString(key,"hours"))?"days":"hours");
        }
        root.put("appearance",appearance).put("panel",panel);return root.toString(2);
    }
    static boolean validInt(String key,int v){
        if("columns".equals(key))return v>=4&&v<=7;
        if(Config.ROWS_BELOW_DOCK_KEY.equals(key))return v>=0&&v<=3;
        return Config.DOCK_OPACITY_KEY.equals(key)&&(v==30||v==50||v==70||v==100);
    }
    static void validate(Context c,InputStream in)throws Exception{read(c,in,false);}
    static void restore(Context c,InputStream in)throws Exception{read(c,in,true);}
    private static void read(Context c,InputStream in,boolean apply)throws Exception{
        ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;
        while((n=in.read(buffer))!=-1){if(b.size()+n>32768)throw new java.io.IOException("Large file");b.write(buffer,0,n);}
        JSONObject root=new JSONObject(new String(b.toByteArray(),StandardCharsets.UTF_8));
        if(root.getInt("schema")!=1)throw new java.io.IOException("Schema");
        JSONObject a=root.getJSONObject("appearance"),p=root.getJSONObject("panel");
        SharedPreferences.Editor s=settings(c).edit(),h=hub(c).edit();
        for(int i=0;i<Design.KEYS.length;i++){
            String k=Design.KEYS[i];
            if(!a.has(k))continue;
            Object v=a.get(k);
            if(!(v instanceof String)||!Arrays.asList(Design.VALUES[i]).contains(v))throw new java.io.IOException(k);
            s.putString(k,(String)v);
        }
        for(String k:BOOLS)if(a.has(k)){Object v=a.get(k);if(!(v instanceof Boolean))throw new java.io.IOException(k);s.putBoolean(k,(Boolean)v);}
        for(String k:INTS)if(a.has(k)){Object v=a.get(k);if(!(v instanceof Integer)||!validInt(k,(Integer)v))throw new java.io.IOException(k);s.putInt(k,(Integer)v);}
        if(a.has(Config.CLOCK_FORMAT_KEY)){String v=a.getString(Config.CLOCK_FORMAT_KEY);if(!Arrays.asList("system","12","24").contains(v))throw new java.io.IOException("clock");s.putString(Config.CLOCK_FORMAT_KEY,v);}
        for(String key:new String[]{"scene_layout","scene_font","scene_position"})if(a.has(key)){
            Object v=a.get(key);String[] allowed="scene_layout".equals(key)?SceneSettings.IDS:"scene_font".equals(key)?SceneSettings.FONTS:new String[]{"auto","left","center","right"};
            if(!(v instanceof String)||!Arrays.asList(allowed).contains(v))throw new java.io.IOException(key);s.putString(key,(String)v);
        }
        for(String key:new String[]{"scene_size","scene_glass"})if(a.has(key)){
            Object v=a.get(key);if(!(v instanceof Integer))throw new java.io.IOException(key);int sceneValue=(Integer)v;
            if("scene_size".equals(key)?sceneValue<70||sceneValue>150:sceneValue<0||sceneValue>100)throw new java.io.IOException(key);s.putInt(key,sceneValue);
        }
        for(String key:new String[]{"scene_schedule","scene_night"})if(a.has(key)){
            Object value=a.get(key);String[] allowed="scene_schedule".equals(key)?new String[]{"off","fixed","sun"}:new String[]{"ambient","oled"};
            if(!(value instanceof String)||!Arrays.asList(allowed).contains(value))throw new java.io.IOException(key);
            s.putString(key,(String)value);
        }
        for(String key:new String[]{"scene_day_at","scene_night_at"})if(a.has(key)){
            Object value=a.get(key);if(!(value instanceof Integer)||(Integer)value<0||(Integer)value>=1440)throw new java.io.IOException(key);
            s.putInt(key,(Integer)value);
        }
        if(a.has("scene_tile_style")){
            Object value=a.get("scene_tile_style");
            if(!(value instanceof String)||!Arrays.asList("theme","banner","uniform").contains(value))throw new java.io.IOException("scene_tile_style");
            s.putString("scene_tile_style",(String)value);
        }
        if(a.has(DockOptions.SCALE)){
            Object value=a.get(DockOptions.SCALE);if(!(value instanceof Integer)||DockOptions.clamp((Integer)value)!=(Integer)value)throw new java.io.IOException(DockOptions.SCALE);
            s.putInt(DockOptions.SCALE,(Integer)value);
        }
        for(String key:new String[]{DockOptions.SHAPE,DockOptions.SURFACE})if(a.has(key)){
            Object value=a.get(key);String[] allowed=DockOptions.SHAPE.equals(key)?DockOptions.SHAPES:DockOptions.SURFACES;
            if(!(value instanceof String)||!Arrays.asList(allowed).contains(value))throw new java.io.IOException(key);
            s.putString(key,(String)value);
        }
        if(a.has(DockOptions.INSET)){Object v=a.get(DockOptions.INSET);if(!(v instanceof Integer)||DockOptions.insetLimit((Integer)v)!=(Integer)v)throw new java.io.IOException(DockOptions.INSET);s.putInt(DockOptions.INSET,(Integer)v);}
        if(a.has(DockOptions.NAMES)){Object v=a.get(DockOptions.NAMES);if(!(v instanceof String)||!Arrays.asList(DockOptions.NAME_MODES).contains(v))throw new java.io.IOException(DockOptions.NAMES);s.putString(DockOptions.NAMES,(String)v);}
        if(a.has(IdleOptions.MODE)){Object v=a.get(IdleOptions.MODE);if(!(v instanceof String)||!Arrays.asList(IdleOptions.MODES).contains(v))throw new java.io.IOException("Idle mode");s.putString(IdleOptions.MODE,(String)v);}
        if(a.has(IdleOptions.MINUTES)){Object v=a.get(IdleOptions.MINUTES);if(!(v instanceof Integer)||(Integer)v<0||(Integer)v>120)throw new java.io.IOException("Idle minutes");s.putInt(IdleOptions.MINUTES,(Integer)v);}
        Object profile=p.get("profile");if(!(profile instanceof Integer)||((Integer)profile)<0||((Integer)profile)>2)throw new java.io.IOException("profile");
        h.putInt("profile",(Integer)profile);
        for(int i=0;i<3;i++){
            for(String k:WIDGETS){String key="p"+i+"_"+k;if("spotify".equals(k)&&!p.has(key))continue;Object v=p.get(key);if(!(v instanceof Boolean))throw new java.io.IOException(key);h.putBoolean(key+"_enabled",(Boolean)v);
                for(String suffix:new String[]{"_place","_style","_size"})if(p.has(key+suffix)){
                    Object value=p.get(key+suffix);String[] allowed="_place".equals(suffix)?ScenePolicy.PLACES:"_size".equals(suffix)?HubData.SIZES:ScenePolicy.STYLES;
                    if(!(value instanceof String)||!Arrays.asList(allowed).contains(value))throw new java.io.IOException(key+suffix);
                    h.putString(key+suffix,(String)value);
                }}
            String rates="p"+i+"_fx_codes";
            if(p.has(rates)){Object value=p.get(rates);if(!(value instanceof String)||!RateOptions.valid((String)value))throw new java.io.IOException(rates);h.putString(rates,(String)value);}
            String key="p"+i+"_forecast",v=p.getString(key);if(!Arrays.asList("hours","days").contains(v))throw new java.io.IOException(key);h.putString(key,v);
        }
        // Validate every supported field before saving anything; unrelated preferences are preserved.
        if(apply&&(!s.commit()||!h.commit()))throw new java.io.IOException("Save");
    }
}
