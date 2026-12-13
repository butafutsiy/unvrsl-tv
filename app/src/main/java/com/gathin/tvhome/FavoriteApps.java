package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

/** A one-time initial shelf plus explicit library additions/removals. New installs never join the shelf automatically. */
final class FavoriteApps {
    private static final String STORE="unvrsl_favorite_defaults";
    private FavoriteApps(){}
    static Set<String> initial(List<String> preferred,Set<String> available,Set<String> added,Set<String> removed,int limit){
        LinkedHashSet<String> out=new LinkedHashSet<>();
        for(String pkg:preferred)if(available.contains(pkg)&&!removed.contains(pkg)&&out.size()<limit)out.add(pkg);
        if(out.isEmpty()&&added.isEmpty()){
            List<String> sorted=new ArrayList<>(available);Collections.sort(sorted);
            for(String pkg:sorted)if(!removed.contains(pkg)&&out.size()<limit)out.add(pkg);
        }
        return out;
    }
    static Set<String> merge(Set<String> defaults,Set<String> added,Set<String> removed){
        Set<String> out=new HashSet<>(defaults);out.addAll(added);out.removeAll(removed);return out;
    }
    static Set<String> resolve(Context c,List<String> preferred,Set<String> available,Set<String> added,Set<String> removed,int limit){
        SharedPreferences p=c.getSharedPreferences(STORE,Context.MODE_PRIVATE);
        Set<String> defaults=p.getStringSet("seed",null);
        if(defaults==null){
            defaults=initial(preferred,available,added,removed,Math.max(1,Math.min(12,limit)));
            if(!available.isEmpty()||!added.isEmpty())p.edit().putStringSet("seed",new HashSet<>(defaults)).apply();
        }
        return merge(defaults,added,removed);
    }
    static Set<String> defaults(Context c){return new HashSet<>(c.getSharedPreferences(STORE,Context.MODE_PRIVATE).getStringSet("seed",Collections.emptySet()));}
    static boolean restoreDefaults(Context c,Set<String> values){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putStringSet("seed",new HashSet<>(values)).commit();}
    static Set<String> selected(Context c){
        Set<String> defaults=c.getSharedPreferences(STORE,Context.MODE_PRIVATE).getStringSet("seed",Collections.emptySet());
        return merge(defaults,LibraryApps.load(c),LibraryApps.loadRemoved(c));
    }
}