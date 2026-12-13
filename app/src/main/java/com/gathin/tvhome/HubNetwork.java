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
    String selected(){return prefs.getString("vpn_package","");}
    String clientName(){
        String pkg=selected();if(pkg.isEmpty())return "Не выбран";
        try{return activity.getPackageManager().getApplicationLabel(activity.getPackageManager().getApplicationInfo(pkg,0)).toString();}
        catch(Exception e){return pkg;}
    }
    private Intent quickCommand(){
        State state=read();
        return state.known?QuickVpn.command(activity,selected(),!state.vpn,prefs.getString("vpn_tunnel","")):null;
    }
    org.json.JSONObject status()throws Exception{
        State s=read();return new org.json.JSONObject().put("active",s.vpn).put("known",s.known).put("text",s.vpnText()).put("client",clientName()).put("quick",quickCommand()!=null);
    }
    boolean requestUp(){
        State state=read();
        if(!state.known)return false;
        if(state.vpn)return true; // do not toggle off an existing VPN; caller verifies the default route
        Intent i=QuickVpn.command(activity,selected(),true,prefs.getString("vpn_tunnel",""));
        return i!=null&&QuickVpn.send(activity,i);
    }
    String sendQuick(){
        Intent i=quickCommand();if(i==null)return "Быстрая команда недоступна: выберите и настройте клиент на ТВ";
        return QuickVpn.send(activity,i)?"":"Команда не отправлена или повтор слишком быстрый";
    }
    void toggle(Runnable leave,Runnable changed){
        if(selected().isEmpty()){choose(changed);return;}
        if(quickCommand()==null){open(leave,changed);return;}
        String error=sendQuick();
        Toast.makeText(activity,error.isEmpty()?"Команда отправлена · проверяем VPN":error,Toast.LENGTH_SHORT).show();
        if(error.isEmpty()){
            android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
            for(long delay:new long[]{700,2000,4500,8000})timer.postDelayed(()->{if(!activity.isFinishing()&&!activity.isDestroyed())changed.run();},delay);
        }
    }
    private void wireguard(Runnable changed){
        android.widget.EditText edit=new android.widget.EditText(activity);edit.setSingleLine(true);edit.setText(prefs.getString("vpn_tunnel",""));
        new AlertDialog.Builder(activity).setTitle("Имя туннеля WireGuard").setMessage("Введите точное имя туннеля. Разрешите удалённое управление в WireGuard.").setView(edit)
            .setPositiveButton("Сохранить",(d,i)->{
                String name=edit.getText().toString().trim();
                if(!QuickVpn.tunnel(name)){Toast.makeText(activity,"Некорректное имя туннеля",Toast.LENGTH_SHORT).show();return;}
                prefs.edit().putString("vpn_tunnel",name).apply();
                if(activity.checkSelfPermission(QuickVpn.PERMISSION)!=PackageManager.PERMISSION_GRANTED)try{activity.requestPermissions(new String[]{QuickVpn.PERMISSION},920);}catch(Exception ignored){}
                changed.run();
            }).setNegativeButton("Отмена",null).show();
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
        String[] actions=QuickVpn.WG.equals(pkg)?new String[]{"Выбрать клиент","Имя туннеля / разрешение WireGuard","Открыть клиент","Настройки VPN Android","Smart VPN · приложения"}:
            new String[]{"Выбрать клиент","Открыть клиент","Настройки VPN Android","Smart VPN · приложения"};
        new AlertDialog.Builder(activity).setTitle("VPN и сеть · "+label)
            .setItems(actions,(d,k)->{
                if(k==0)choose(changed);
                else if(QuickVpn.WG.equals(pkg)&&k==1)wireguard(changed);
                else if(k==actions.length-1)SmartVpn.open(activity);
                else if(k==actions.length-3)go(selected==null?new Intent(Settings.ACTION_VPN_SETTINGS):selected,leave);
                else go(new Intent(Settings.ACTION_VPN_SETTINGS),leave);
            }).setNeutralButton("Статус",(d,k)->new AlertDialog.Builder(activity).setTitle(state.vpnText()).setMessage(state.internet()+"\n"+(quickCommand()!=null?"Быстрое переключение доступно":"Быстрое переключение недоступно")+"\nПервое подключение и разрешение выполняются в VPN-клиенте.").setPositiveButton("OK",null).show())
            .setPositiveButton("Диагностика",(d,k)->NetworkHealth.open(activity))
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
        for(int i=0;i<sorted.size();i++)names[i+1]=sorted.get(i).getValue()+(QuickVpn.kind(sorted.get(i).getKey()).isEmpty()?"":" · быстрый VPN");
        new AlertDialog.Builder(activity).setTitle("Выберите установленный VPN-клиент").setItems(names,(d,i)->{
            String pkg=i==0?"":sorted.get(i-1).getKey();prefs.edit().putString("vpn_package",pkg).apply();changed.run();
            if(QuickVpn.WG.equals(pkg))wireguard(changed);
        }).setNegativeButton("Отмена",null).show();
    }
    private void go(Intent intent,Runnable leave){
        try{activity.startActivity(intent);leave.run();}
        catch(Exception e){Toast.makeText(activity,"Недоступно на этом ТВ",Toast.LENGTH_SHORT).show();}
    }
}
