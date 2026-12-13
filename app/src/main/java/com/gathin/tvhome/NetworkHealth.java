package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import org.json.JSONObject;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** On-demand check of the launcher's own default network; never claims to identify a specific VPN tunnel. */
final class NetworkHealth {
    private NetworkHealth(){}
    static JSONObject check(Context c)throws Exception{
        ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active=cm==null?null:cm.getActiveNetwork();
        NetworkCapabilities caps=active==null?null:cm.getNetworkCapabilities(active);
        JSONObject result=new JSONObject().put("vpn",caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            .put("validated",caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            .put("network",caps==null?"Неизвестно":caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?"VPN":caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?"Ethernet":caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":"Другая сеть");
        HttpsURLConnection http=null;long start=SystemClock.elapsedRealtime();
        try{
            http=(HttpsURLConnection)new URL("https://api.ipify.org?format=json").openConnection();
            http.setInstanceFollowRedirects(false);http.setConnectTimeout(5000);http.setReadTimeout(5000);
            if(http.getResponseCode()!=200)throw new java.io.IOException("HTTP");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=http.getInputStream()){byte[] b=new byte[512];int n;while((n=in.read(b))!=-1){if(out.size()+n>1024||SystemClock.elapsedRealtime()-start>12000)throw new java.io.IOException("Limit");out.write(b,0,n);}}
            String ip=new JSONObject(out.toString("UTF-8")).getString("ip");
            if(ip.length()>64||!ip.matches("[0-9a-fA-F:.]+"))throw new java.io.IOException("IP");
            result.put("ip",ip).put("ms",SystemClock.elapsedRealtime()-start).put("ok",true);
        }catch(Exception e){result.put("ok",false);}
        finally{if(http!=null)http.disconnect();}
        return result;
    }
    static String describe(JSONObject o){
        return "Маршрут приложения: "+o.optString("network")+"\nAndroid: "+(o.optBoolean("validated")?"интернет подтверждён":"интернет не подтверждён")
            +"\n"+(o.optBoolean("ok")?"Внешний IP: "+o.optString("ip")+"\nHTTPS: "+o.optLong("ms")+" мс":"HTTPS-проверка не удалась")
            +"\n\nЗапрос выполняется от UNVRSL TV. Другие приложения могут использовать иной маршрут. Время HTTPS не является ping.";
    }
    static void open(Activity a){
        new AlertDialog.Builder(a).setTitle("Диагностика сети").setMessage("Проверить интернет и внешний IP через api.ipify.org? Сервис получит IP текущего соединения.")
            .setPositiveButton("Проверить",(d,n)->{
                AlertDialog loading=new AlertDialog.Builder(a).setTitle("Диагностика").setMessage("Проверка…").setNegativeButton("Закрыть",null).create();loading.show();
                new Thread(()->{
                    String message;try{message=describe(check(a));}catch(Exception e){message="Сеть недоступна";}
                    String finalMessage=message;a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed()&&loading.isShowing())loading.setMessage(finalMessage);});
                },"unvrsl-net-health").start();
            }).setNegativeButton("Отмена",null).show();
    }
}