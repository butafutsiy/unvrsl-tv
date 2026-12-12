package com.unvrsl.tv;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.*;
import android.os.*;
import java.util.*;

/** No VPN service, credentials, root, or accessibility permissions. Observes visible VPN networks only. */
final class VpnControl {
    static final class State {
        final boolean known; final Set<Network> networks;
        State(boolean known,Set<Network> networks){this.known=known;this.networks=networks;}
        boolean active(){return !networks.isEmpty();}
    }
    private final Activity host; private final ConnectivityManager cm; private final Handler handler; private final Runnable changed;
    private boolean registered; private final Runnable notify;
    private final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network n){signal();}
        @Override public void onLost(Network n){signal();}
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){signal();}
    };
    VpnControl(Activity host,Handler handler,Runnable changed){this.host=host;this.handler=handler;this.changed=changed;this.notify=changed;cm=(ConnectivityManager)host.getSystemService(Context.CONNECTIVITY_SERVICE);}
    private void signal(){handler.removeCallbacks(notify);handler.post(notify);}
    void start(){if(registered||cm==null)return;try{cm.registerNetworkCallback(vpnRequest(),callback);registered=true;}catch(RuntimeException ignored){}}
    private NetworkRequest vpnRequest(){
        NetworkRequest.Builder builder=new NetworkRequest.Builder();
        if(Build.VERSION.SDK_INT>=30)builder.clearCapabilities();
        else builder.removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED);
        return builder.addTransportType(NetworkCapabilities.TRANSPORT_VPN).build();
    }
    void stop(){if(registered){try{cm.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}registered=false;}handler.removeCallbacks(notify);}
    State state(){Set<Network> found=new HashSet<>();if(cm==null)return new State(false,found);try{for(Network n:cm.getAllNetworks()){NetworkCapabilities c=cm.getNetworkCapabilities(n);if(c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))found.add(n);}return new State(true,found);}catch(RuntimeException e){return new State(false,found);}}
    boolean installed(String pkg){try{host.getPackageManager().getApplicationInfo(pkg,0);return true;}catch(Exception e){return false;}}
    List<String> clients(){ArrayList<String> result=new ArrayList<>();for(String p:VpnPolicy.PACKAGES)if(installed(p))result.add(p);return result;}
    String selected(android.content.SharedPreferences prefs){String p=prefs.getString("vpnClient","");if(installed(p))return p;List<String> list=clients();return list.isEmpty()?"":list.get(0);}
    boolean toggle(String pkg,boolean before,String profile){
        if(!installed(pkg)||!VpnPolicy.direct(pkg))return false;
        if(VpnPolicy.requiresProfile(pkg)&&!VpnPolicy.validProfile(profile))return false;
        try{
            if(VpnPolicy.WG.equals(pkg)){
                if(host.checkSelfPermission(VpnPolicy.WG_PERMISSION)!=PackageManager.PERMISSION_GRANTED)return false;
                return broadcast(pkg,new Intent(VpnPolicy.command(pkg,before)).putExtra("tunnel",profile),null);
            }
            if(VpnPolicy.OVPN.equals(pkg)){
                Intent i=new Intent(Intent.ACTION_MAIN).setClassName(pkg,VpnPolicy.command(pkg,before));
                if(!before)i.putExtra("de.blinkt.openvpn.api.profileName",profile);
                return launch(i,pkg);
            }
            if(VpnPolicy.CONNECT.equals(pkg)){
                Intent i=new Intent(VpnPolicy.command(pkg,before)).setClassName(pkg,"net.openvpn.unified.MainActivity");
                if(before)i.putExtra(pkg+".STOP",true);else i.putExtra(pkg+".AUTOSTART_PROFILE_ID",profile).putExtra(pkg+".AUTOCONNECT",true);
                return launch(i,pkg);
            }
            return broadcast(pkg,new Intent(VpnPolicy.action(pkg)),pkg+".receiver.WidgetProvider");
        }catch(RuntimeException e){return false;}
    }
    private boolean launch(Intent i,String pkg){try{ActivityInfo a=host.getPackageManager().getActivityInfo(i.getComponent(),0);if(!allowed(a,pkg))return false;host.startActivity(i);return true;}catch(Exception e){return false;}}
    private boolean allowed(ActivityInfo a,String pkg){return a!=null&&a.exported&&a.enabled&&pkg.equals(a.packageName)&&(a.permission==null||host.checkSelfPermission(a.permission)==PackageManager.PERMISSION_GRANTED);}
    private boolean broadcast(String pkg,Intent i,String fallback){try{Intent intent=i.setPackage(pkg);PackageManager pm=host.getPackageManager();for(ResolveInfo r:pm.queryBroadcastReceivers(intent,0)){if(allowed(r.activityInfo,pkg)){host.sendBroadcast(new Intent(intent).setComponent(new ComponentName(pkg,r.activityInfo.name)));return true;}}
        if(fallback!=null){ComponentName c=new ComponentName(pkg,fallback);if(allowed(pm.getReceiverInfo(c,0),pkg)){host.sendBroadcast(intent.setComponent(c));return true;}}
        }catch(Exception ignored){}return false;}
    boolean open(String pkg){try{Intent i=host.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);if(i==null)i=host.getPackageManager().getLaunchIntentForPackage(pkg);if(i==null)return false;host.startActivity(i);return true;}catch(Exception e){return false;}}
}
