package com.gathin.tvhome;
import android.content.*;
import android.content.pm.*;
import android.os.Bundle;
import java.util.*;

final class QuickVpn {
    static final String WG="com.wireguard.android", PERMISSION=WG+".permission.CONTROL_TUNNELS";
    private static long last;
    static String kind(String p){
        if("com.happproxy".equals(p)||"su.happ.proxyutility".equals(p))return "happ";
        if("com.v2ray.ang".equals(p)||"com.v2ray.ang.fdroid".equals(p))return "v2ray";
        if(WG.equals(p))return "wireguard";return "";
    }
    static boolean tunnel(String s){return s!=null&&s.matches("[A-Za-z0-9_=+.-]{1,15}");}
    static Intent command(Context c,String pkg,boolean up,String tunnel){
        String k=kind(pkg);Intent i;
        if("happ".equals(k))i=new Intent(pkg+".action.widget.click");
        else if("v2ray".equals(k)){
            i=new Intent("com.twofortyfouram.locale.intent.action.FIRE_SETTING");
            Bundle b=new Bundle();b.putBoolean("tasker_extra_bundle_switch",up);b.putString("tasker_extra_bundle_guid","Default");
            i.putExtra("com.twofortyfouram.locale.intent.extra.BUNDLE",b);
        }else if("wireguard".equals(k)){
            if(!tunnel(tunnel)||c.checkSelfPermission(PERMISSION)!=PackageManager.PERMISSION_GRANTED)return null;
            i=new Intent(WG+".action.SET_TUNNEL_"+(up?"UP":"DOWN")).putExtra("tunnel",tunnel);
        }else return null;
        i.setPackage(pkg);PackageManager pm=c.getPackageManager();
        try{
            for(ResolveInfo ri:pm.queryBroadcastReceivers(i,0)){
                ActivityInfo a=ri.activityInfo;
                if(a!=null&&pkg.equals(a.packageName)&&allowed(c,a))return i.setComponent(new ComponentName(pkg,a.name));
            }
            if("happ".equals(k)){
                ComponentName receiver=new ComponentName(pkg,pkg+".receiver.WidgetProvider");
                if(allowed(c,pm.getReceiverInfo(receiver,0)))return i.setComponent(receiver);
            }
        }catch(Exception ignored){}
        return null;
    }
    private static boolean allowed(Context c,ActivityInfo a){return a.exported&&a.enabled&&(a.permission==null||c.checkSelfPermission(a.permission)==PackageManager.PERMISSION_GRANTED);}
    static synchronized boolean send(Context c,Intent i){
        long now=android.os.SystemClock.elapsedRealtime();
        if(i==null||last>0&&now-last<2500)return false;
        try{c.sendBroadcast(i);last=now;return true;}catch(Exception e){return false;}
    }
}