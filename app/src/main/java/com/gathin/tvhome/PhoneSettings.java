package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.Arrays;

/** The phone receives only appearance settings and the active profile's editable widget content. */
final class PhoneSettings {
    private final Context context;
    private final SharedPreferences appearance, panel;
    private final Config initial;
    private boolean restartPending;
    boolean restartPending(){return restartPending;}
    PhoneSettings(Context c,Config cfg){
        initial=cfg;
        context=c;
        appearance=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        panel=c.getSharedPreferences("unvrsl_hub",Context.MODE_PRIVATE);
    }
    JSONObject state() throws Exception {
        SceneSettings s=new SceneSettings(context);HubData d=new HubData(context);int p=d.profile();
        JSONObject result=new JSONObject().put("layout",s.baseLayout()).put("font",s.font()).put("size",s.size())
            .put("glass",s.glass()).put("position",s.position()).put("depth",s.depth()).put("profile",p)
            .put("greetingName",d.get(p,"greetingName")).put("notes",d.get(p,"notes")).put("city",d.get(p,"city")).put("fx",!d.get(p,"fx_optin").isEmpty());
        android.content.res.Configuration config=context.getResources().getConfiguration();
        result.put("widthDp",config.screenWidthDp).put("heightDp",config.screenHeightDp)
            .put("system12",!android.text.format.DateFormat.is24HourFormat(context));
        result.put("tvTime",java.time.LocalDateTime.now().toString());
        result.put("weatherBrief",d.fresh(p,"weather",1800000L)?Horizon.brief(d.get(p,"weather")):"");
        result.put("effectiveLayout",s.layout()).put("effectivePosition",ScenePolicy.anchor(s.layout(),s.position()));
        result.put("fxCodes",RateOptions.selected(d,p)).put("fxSummary",RateOptions.display(d,p,true));
        DockOptions dock=new DockOptions(context);
        result.put("dockShape",dock.shape()).put("dockSurface",dock.surface()).put("dockScale",dock.scale()).put("dockInset",dock.inset()).put("dockNames",dock.names())
            .put("columns",appearance.getInt("columns",initial.columns)).put("clockFormat",appearance.getString(Config.CLOCK_FORMAT_KEY,initial.clockFormat))
            .put("tileStyle",appearance.getString("scene_tile_style","theme")).put("performance",PerformanceMode.mode(context))
            .put("schedule",new SceneSchedule(context).mode()).put("nightLayout",new SceneSchedule(context).nightLayout())
            .put("dayAt",appearance.getInt("scene_day_at",420)).put("nightAt",appearance.getInt("scene_night_at",1320))
            .put("restartRequired",restartPending);
        for(int i=0;i<Design.KEYS.length;i++)result.put(Design.KEYS[i],Design.value(appearance,i));
        org.json.JSONArray plans=new org.json.JSONArray();
        for(LayoutPlan plan:LayoutPlan.values()){
            JSONObject zones=new JSONObject();
            for(String key:ScenePolicy.KEYS)zones.put(key,plan.zone(key));
            plans.put(new JSONObject().put("name",plan.name).put("layout",plan.layout).put("zones",zones));
        }
        result.put("plans",plans);
        JSONObject widgets=new JSONObject();
        for(String key:ScenePolicy.KEYS)widgets.put(key,new JSONObject().put("place",d.enabled(p,key)?d.place(p,key):"off").put("style",d.style(p,key)).put("effectivePlace",d.zone(p,key,s.layout())).put("size",d.size(p,key)));
        return result.put("widgets",widgets);
    }
    private static String choice(JSONObject o,String k,String[] allowed)throws Exception{
        Object v=o.get(k);if(!(v instanceof String)||!Arrays.asList(allowed).contains(v))throw new IllegalArgumentException(k);return (String)v;
    }
    private static int number(JSONObject o,String k,int min,int max)throws Exception{
        Object v=o.get(k);if(!(v instanceof Integer))throw new IllegalArgumentException(k);
        int n=(Integer)v;if(n<min||n>max)throw new IllegalArgumentException(k);return n;
    }
    private static boolean flag(JSONObject o,String k)throws Exception{
        Object v=o.get(k);if(!(v instanceof Boolean))throw new IllegalArgumentException(k);return (Boolean)v;
    }
    private static String text(JSONObject o,String k,int limit)throws Exception{
        Object v=o.get(k);if(!(v instanceof String)||((String)v).length()>limit)throw new IllegalArgumentException(k);return ((String)v).trim();
    }
    void apply(JSONObject o)throws Exception{
        String layout=choice(o,"layout",SceneSettings.IDS),font=choice(o,"font",SceneSettings.FONTS);
        int size=number(o,"size",70,150),glass=number(o,"glass",0,100),p=number(o,"profile",0,2);
        if(p!=new HubData(context).profile())throw new IllegalArgumentException("Profile changed; reload settings");
        String position=choice(o,"position",new String[]{"auto","left","center","right"});
        String dockShape=choice(o,"dockShape",DockOptions.SHAPES),dockSurface=choice(o,"dockSurface",DockOptions.SURFACES);
        int scale=number(o,"dockScale",70,100),columns=number(o,"columns",4,7);
        DockOptions dock=new DockOptions(context);
        int inset=o.has("dockInset")?number(o,"dockInset",0,32):dock.inset();
        String dockNames=o.has("dockNames")?choice(o,"dockNames",DockOptions.NAME_MODES):dock.names();
        String format=choice(o,"clockFormat",new String[]{"system","12","24"});
        String tile=choice(o,"tileStyle",new String[]{"theme","banner","uniform"});
        String performance=choice(o,"performance",new String[]{"normal","auto","light"});
        String schedule=choice(o,"schedule",new String[]{"off","fixed","sun"}),nightLayout=choice(o,"nightLayout",new String[]{"ambient","oled"});
        int day=number(o,"dayAt",0,1439),night=number(o,"nightAt",0,1439);
        if("fixed".equals(schedule)&&day==night)throw new IllegalArgumentException("Schedule");
        boolean restart=inset!=dock.inset()||!dockNames.equals(dock.names())||scale!=dock.scale()||columns!=appearance.getInt("columns",initial.columns)
            ||!format.equals(appearance.getString(Config.CLOCK_FORMAT_KEY,initial.clockFormat))
            ||!tile.equals(appearance.getString("scene_tile_style","theme"))||!performance.equals(PerformanceMode.mode(context));
        boolean depth=flag(o,"depth"),fx=flag(o,"fx");
        String notes=text(o,"notes",500),city=text(o,"city",100);
        String codes=text(o,"fxCodes",120);if(!RateOptions.valid(codes))throw new IllegalArgumentException("fxCodes");
        JSONObject widgets=o.getJSONObject("widgets");
        SharedPreferences.Editor a=appearance.edit(),h=panel.edit();
        for(int i=0;i<Design.KEYS.length;i++){
            String key=Design.KEYS[i];
            if(o.has(key))a.putString(key,choice(o,key,Design.VALUES[i]));
        }
        a.putString("scene_layout",layout).putString("scene_font",font).putInt("scene_size",size)
            .putInt("scene_glass",glass).putString("scene_position",position).putBoolean("scene_depth",depth);
        a.putString(DockOptions.SHAPE,dockShape).putString(DockOptions.SURFACE,dockSurface)
            .putInt(DockOptions.SCALE,scale).putInt(DockOptions.INSET,inset).putString(DockOptions.NAMES,dockNames).putInt("columns",columns).putString(Config.CLOCK_FORMAT_KEY,format)
            .putString("scene_tile_style",tile).putString(PerformanceMode.KEY,performance)
            .putString("scene_schedule",schedule).putString("scene_night",nightLayout).putInt("scene_day_at",day).putInt("scene_night_at",night);
        if(restart)a.putLong(Config.SETTINGS_REVISION_KEY,appearance.getLong(Config.SETTINGS_REVISION_KEY,0)+1);
        HubData data=new HubData(context);
        if(o.has("greetingName"))h.putString(data.key(p,"greetingName"),text(o,"greetingName",32).trim());
        h.putInt("profile",p).putString(data.key(p,"notes"),notes).putString(data.key(p,"city"),city)
            .putString(data.key(p,"fx_optin"),fx?"1":"").putString(data.key(p,"fx_codes"),codes);
        if(!city.equals(data.get(p,"city"))){
            for(String key:new String[]{"weather","weather_at","report","hours","days"})h.remove(data.key(p,key));
        }
        for(String key:ScenePolicy.KEYS){
            if("spotify".equals(key)&&!widgets.has(key))continue;
            JSONObject item=widgets.getJSONObject(key);
            String place=choice(item,"place",ScenePolicy.PLACES),style=choice(item,"style",ScenePolicy.STYLES);
            String widgetSize=item.has("size")?choice(item,"size",HubData.SIZES):data.size(p,key);
            h.putString(data.key(p,key+"_size"),widgetSize);
            h.putString(data.key(p,key+"_place"),place).putBoolean(data.key(p,key+"_enabled"),!"off".equals(place))
                .putString(data.key(p,key+"_style"),style);
        }
        // All fields validated before persisting either group. No arbitrary preference keys are accepted.
        a.apply();h.apply();restartPending|=restart;
    }
    void selectProfile(int profile){
        if(profile<0||profile>2)throw new IllegalArgumentException("profile");
        new HubData(context).profile(profile);
    }
}
