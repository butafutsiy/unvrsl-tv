package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** VPN connection status comes from Android, not from assumptions about a launched client. */
final class HubNetwork {
    private final Activity activity;
    private final SharedPreferences prefs;
    HubNetwork(Activity a){activity=a;prefs=a.getSharedPreferences("unvrsl_network",Context.MODE_PRIVATE);}
    static final class State {
        final boolean vpn,wifi,ethernet,online,known;
        State(boolean vpn,boolean wifi,boolean ethernet,boolean online,boolean known){
            this.vpn=vpn;this.wifi=wifi;this.ethernet=ethernet;this.online=online;this.known=known;
        }
        String internet(){return !known?"Нет данных":!online?"Нет доступа к интернету":ethernet?"Ethernet · онлайн":wifi?"Wi-Fi · онлайн":"Подключено";}
        String vpnText(){return !known?"Статус недоступен":vpn?"VPN активен":"VPN не активен";}
    }
    State read(){
        boolean vpn=false,wifi=false,ethernet=false,online=false;
        try{
            ConnectivityManager cm=(ConnectivityManager)activity.getSystemService(Context.CONNECTIVITY_SERVICE);
            if(cm==null)return new State(false,false,false,false,false);
            for(Network net:cm.getAllNetworks()){
                NetworkCapabilities c=cm.getNetworkCapabilities(net);if(c==null)continue;
                vpn|=c.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
                wifi|=c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                ethernet|=c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                online|=c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            }
            return new State(vpn,wifi,ethernet,online,true);
        }catch(Exception e){return new State(false,false,false,false,false);}
    }
    private Intent launch(String pkg){
        if(pkg.isEmpty())return null;
        PackageManager pm=activity.getPackageManager();
        Intent intent=pm.getLeanbackLaunchIntentForPackage(pkg);
        return intent!=null?intent:pm.getLaunchIntentForPackage(pkg);
    }
    void open(Runnable leave,Runnable changed){
        State state=read();String pkg=prefs.getString("vpn_package","");
        Intent client=launch(pkg);
        String label="Не выбран";
        if(client!=null)try{label=activity.getPackageManager().getApplicationLabel(activity.getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception ignored){}
        final Intent selected=client;
        new AlertDialog.Builder(activity).setTitle("VPN и сеть")
            .setMessage(state.vpnText()+"\n"+state.internet()+"\n\nКлиент: "+label+"\nПодключение и отключение выполняются в VPN-клиенте.")
            .setPositiveButton(selected==null?"Настройки VPN":"Открыть клиент",(d,i)->go(selected==null?new Intent(Settings.ACTION_VPN_SETTINGS):selected,leave))
            .setNeutralButton("Выбрать клиент",(d,i)->choose(changed))
            .setNegativeButton("Назад",null).show();
    }
    private void choose(Runnable changed){
        PackageManager pm=activity.getPackageManager();
        Map<String,String> apps=new LinkedHashMap<>();
        for(String category:new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER}){
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(category);
            for(ResolveInfo info:pm.queryIntentActivities(query,0)){
                if(info.activityInfo==null)continue;
                String pkg=info.activityInfo.packageName;
                if(pkg.equals(activity.getPackageName())||launch(pkg)==null)continue;
                apps.put(pkg,info.loadLabel(pm).toString());
            }
        }
        ArrayList<Map.Entry<String,String>> sorted=new ArrayList<>(apps.entrySet());
        sorted.sort((a,b)->a.getValue().compareToIgnoreCase(b.getValue()));
        String[] names=new String[sorted.size()+1];names[0]="Без выбранного клиента";
        for(int i=0;i<sorted.size();i++)names[i+1]=sorted.get(i).getValue();
        new AlertDialog.Builder(activity).setTitle("Выберите установленный VPN-клиент").setItems(names,(d,i)->{
            prefs.edit().putString("vpn_package",i==0?"":sorted.get(i-1).getKey()).apply();changed.run();
        }).setNegativeButton("Отмена",null).show();
    }
    private void go(Intent intent,Runnable leave){
        try{activity.startActivity(intent);leave.run();}
        catch(Exception e){Toast.makeText(activity,"Недоступно на этом ТВ",Toast.LENGTH_SHORT).show();}
    }
}
