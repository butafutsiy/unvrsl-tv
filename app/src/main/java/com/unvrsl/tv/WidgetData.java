package com.unvrsl.tv;

import android.content.SharedPreferences;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

public final class WidgetData {
    public static final long WEATHER_TTL=30*60_000L, FX_TTL=6*60*60_000L;
    static String city(SharedPreferences p){return p.getString("weatherCity","Иркутск");}
    public static String pairs(SharedPreferences p){return p.getString("fxPairs","USD/RUB, EUR/RUB, CNY/RUB");}
    static String get(String url) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(6000);c.setReadTimeout(6000);c.setInstanceFollowRedirects(false);c.setRequestProperty("Accept","application/json");
        try { if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>262144)throw new IOException("Response too large");out.write(b,0,n);}return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{c.disconnect();}
    }
    static JSONArray cities(String name)throws Exception{return new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=ru&format=json&name="+URLEncoder.encode(name,"UTF-8"))).optJSONArray("results");}
    static String condition(int c){if(c==0)return "Ясно";if(c<=2)return "Переменная облачность";if(c==3)return "Пасмурно";if(c==45||c==48)return "Туман";if(c>=95)return "Гроза";if(c==71||c==73||c==75||c==77||c==85||c==86)return "Снег";if(c==56||c==57||c==66||c==67)return "Ледяные осадки";return "Дождь / морось";}
    static String weather(double lat,double lon)throws Exception{
        JSONObject j=new JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude="+lat+"&longitude="+lon+"&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"));JSONObject c=j.getJSONObject("current"),d=j.getJSONObject("daily");
        return String.format(Locale.US,"%+.0f°  ·  %s\nОщущается %+.0f° · ветер %.0f км/ч\nСегодня %+.0f° / %+.0f°",c.getDouble("temperature_2m"),condition(c.getInt("weather_code")),c.getDouble("apparent_temperature"),c.getDouble("wind_speed_10m"),d.getJSONArray("temperature_2m_min").getDouble(0),d.getJSONArray("temperature_2m_max").getDouble(0));
    }
    public static String normalizePairs(String raw){LinkedHashSet<String> out=new LinkedHashSet<>();for(String p:raw.toUpperCase(Locale.ROOT).split("[,;\\n]")){String s=p.trim().replaceAll("\\s+","");if(!s.matches("[A-Z]{3}/[A-Z]{3}")||s.substring(0,3).equals(s.substring(4)))throw new IllegalArgumentException();out.add(s);if(out.size()>6)throw new IllegalArgumentException();}if(out.isEmpty())throw new IllegalArgumentException();return String.join(", ",out);}
    public static String fx(String raw)throws Exception{StringBuilder out=new StringBuilder();int ok=0;for(String p:normalizePairs(raw).split(", ")){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(out.length()>0)out.append('\n');try{JSONObject j=new JSONObject(get("https://api.frankfurter.dev/v2/rate/"+p));double rate=j.getDouble("rate");if(!Double.isFinite(rate)||rate<=0)throw new IOException();out.append(p).append("  ").append(String.format(Locale.US,rate<1?"%.4f":"%.2f",rate)).append("  ·  ").append(j.getString("date"));ok++;}catch(Exception e){out.append(p).append("  ·  нет данных");}}if(ok==0)throw new IOException("No FX data");return out.toString();}
    public static String cached(SharedPreferences p,String key){String data=p.getString(key+"Data","");long time=p.getLong(key+"Time",0);String error=p.getString(key+"Error","");if(data.isEmpty())return error.isEmpty()?"Загрузка…":error;String date=new SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(time));return data+"\n"+(error.isEmpty()?"Обновлено ":"Кэш · ")+date;}
}
