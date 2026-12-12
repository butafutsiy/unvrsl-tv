package com.unvrsl.tv;
import org.json.*;
import java.util.*;
/** Data-only themes, never executable code or Android permissions. */
final class LiveConfig {
    static final class Preset{final String name;final int theme,accent,dim,tile,iconStyle;Preset(JSONObject j)throws Exception{name=j.getString("name");if(name.isEmpty()||name.length()>60)throw new IllegalArgumentException();theme=number(j,"theme",0,5);if(theme==4)throw new IllegalArgumentException("Local photo only");accent=number(j,"accent",0,4);dim=number(j,"dim",0,204);tile=number(j,"tile",0,2);iconStyle=j.has("iconStyle")?number(j,"iconStyle",0,2):-1;}}
    static int number(JSONObject j,String key,int min,int max)throws Exception{Object o=j.get(key);if(!(o instanceof Integer))throw new IllegalArgumentException();int n=(Integer)o;if(n<min||n>max)throw new IllegalArgumentException();return n;}
    static List<Preset> parse(String json)throws Exception{JSONObject j=new JSONObject(json);if(j.getInt("schema")!=1)throw new IllegalArgumentException();JSONArray a=j.getJSONArray("presets");if(a.length()>30)throw new IllegalArgumentException();List<Preset> result=new ArrayList<>();for(int i=0;i<a.length();i++)result.add(new Preset(a.getJSONObject(i)));return result;}
    static String fetch(String repo)throws Exception{if(!Updates.validRepo(repo))throw new IllegalArgumentException();String raw=WidgetData.get("https://raw.githubusercontent.com/"+repo+"/HEAD/live-config.json");parse(raw);return raw;}
}
