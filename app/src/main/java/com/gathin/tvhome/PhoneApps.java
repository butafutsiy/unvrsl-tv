package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** Session-local inventory of launchable apps; no arbitrary intents, hidden app management or uninstall. */
final class PhoneApps {
    private final Map<String,String> labels=new LinkedHashMap<>();
    static PhoneApps load(Context c,Set<String> excluded){
        PhoneApps result=new PhoneApps();PackageManager pm=c.getPackageManager();
        Set<String> blocked=new HashSet<>(excluded);blocked.add(c.getPackageName());
        for(ResolveInfo ri:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0))
            if(ri.activityInfo!=null)blocked.add(ri.activityInfo.packageName);
        Map<String,String> all=new HashMap<>();
        for(String category:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER}){
            for(ResolveInfo ri:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category),0)){
                if(ri.activityInfo==null||!ri.activityInfo.exported||blocked.contains(ri.activityInfo.packageName))continue;
                String name=ri.loadLabel(pm).toString();all.putIfAbsent(ri.activityInfo.packageName,name.length()>100?name.substring(0,100):name);
            }
        }
        List<Map.Entry<String,String>> sorted=new ArrayList<>(all.entrySet());sorted.sort((x,y)->x.getValue().compareToIgnoreCase(y.getValue()));
        for(Map.Entry<String,String> e:sorted){if(result.labels.size()==150)break;result.labels.put(e.getKey(),e.getValue());}
        return result;
    }
    boolean contains(String pkg){return labels.containsKey(pkg);}
    String json(Context c)throws Exception{
        Set<String> selected=FavoriteApps.selected(c);
        JSONArray apps=new JSONArray();for(Map.Entry<String,String> e:labels.entrySet())apps.put(new JSONObject().put("package",e.getKey()).put("label",e.getValue()).put("favorite",selected.contains(e.getKey())));
        return new JSONObject().put("apps",apps).toString();
    }
    Intent intent(Context c,String pkg){
        if(!labels.containsKey(pkg))return null;
        PackageManager pm=c.getPackageManager();Intent i=pm.getLeanbackLaunchIntentForPackage(pkg);
        if(i==null)i=pm.getLaunchIntentForPackage(pkg);
        if(i==null||i.getComponent()==null||!pkg.equals(i.getComponent().getPackageName()))return null;
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }
}