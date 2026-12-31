package com.altvos;

import java.util.ArrayList;
import java.util.List;

/** Independent optional tile. The package-shaped key is a reserved local
 * catalogue sentinel, never an Android application, intent or VPN service. */
final class VpnTilePolicy {
    static final String KEY="com.unvrsl.tv.universal.vpn_tile";
    static final int CAPACITY=6;
    enum Observation {ACTIVE, ABSENT, UNKNOWN}
    static final String ACTIVE="Активен", INACTIVE="Не активен", UNCONFIGURED="Не настроен",
        UNKNOWN="Неизвестно", SWITCHING="Переключение…";

    // "Не настроен" describes the launcher's routing choice, never inferred
    // credentials, subscription validity or unobservable Android profiles.
    static boolean configuredRoute(String selected,boolean selectedAvailable,boolean happApk,boolean happPlay){
        if("@android".equals(selected))return true;
        if(selected!=null&&!selected.isEmpty())return selectedAvailable;
        return happApk!=happPlay;
    }
    static String status(Observation observed,boolean configured){
        if(observed==Observation.ACTIVE)return ACTIVE;
        if(observed!=Observation.ABSENT)return UNKNOWN;
        return configured?INACTIVE:UNCONFIGURED;
    }
    static boolean switching(Observation observed,Observation before,long now,long until){
        return until>now&&observed==before;
    }


    static final class Change {
        final boolean enabled;
        final String order,favorites;
        Change(boolean enabled,String order,String favorites) {
            this.enabled=enabled;this.order=order;this.favorites=favorites;
        }
    }

    private static String withoutTile(String raw) {
        if(raw==null||raw.isEmpty())return "";
        List<String> lines=new ArrayList<>();
        for(String line:raw.split("\\n",-1))
            if(!KEY.equals(line)&&!("!"+KEY).equals(line))lines.add(line);
        return String.join("\n",lines);
    }
    private static String append(String raw,String key){return raw.isEmpty()?key:raw+"\n"+key;}
    private static int count(String raw){
        int count=0;
        for(String line:raw.split("\\n",-1))if(!line.isEmpty())count++;
        return count;
    }
    static boolean contains(String raw,String target){
        if(raw==null)return false;
        for(String line:raw.split("\\n",-1))if(target.equals(line))return true;
        return false;
    }

    /** Explicit enable can fill an empty Dock slot but never displaces a favorite.
     * Disabled removes only the sentinel. Unpinning is independent of opt-in;
     * automatic pin happens only here, never on refresh. */
    static Change toggle(boolean enabled,String rawOrder,String rawFavorites){
        String order=withoutTile(rawOrder);
        String favorites=withoutTile(rawFavorites);
        boolean legacy="-".equals(favorites);
        if(enabled)return new Change(false,order,favorites);
        order=append(order,KEY);
        if(!legacy&&count(favorites)<CAPACITY)favorites=append(favorites,KEY);
        return new Change(true,order,favorites);
    }

    static String label(boolean enabled,String order,String favorites){
        if(!enabled)return "Выкл.";
        if(contains(order,"!"+KEY))return "Скрыта";
        return contains(favorites,KEY)?"В Dock":"В каталоге";
    }
    private VpnTilePolicy(){}
}
