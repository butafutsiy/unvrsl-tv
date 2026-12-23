package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Xml;
import org.json.JSONObject;
import org.json.JSONArray;
import org.xmlpull.v1.XmlPullParser;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;

/** Data providers are opt-in and called off the UI thread, never at launcher startup. */
final class HubData {
    private final SharedPreferences prefs;
    HubData(Context c) { prefs = c.getSharedPreferences("unvrsl_hub", Context.MODE_PRIVATE); }
    int profile() { return HubPolicy.profile(prefs.getInt("profile", 0)); }
    void profile(int p) { prefs.edit().putInt("profile", HubPolicy.profile(p)).apply(); }
    String key(int p, String k) { return "p" + HubPolicy.profile(p) + "_" + k; }
    boolean enabled(int p, String k) {
        Object value=prefs.getAll().get(key(p,k+"_enabled"));
        if(value instanceof Boolean)return (Boolean)value;
        Object old=prefs.getAll().get(key(p,k));
        return old instanceof Boolean?((Boolean)old):!"spotify".equals(k);
    }
    void enabled(int p, String k, boolean v) { prefs.edit().putBoolean(key(p,k+"_enabled"),v).apply(); }
    String get(int p, String k) { Object v=prefs.getAll().get(key(p,k));return v instanceof String?(String)v:"fx_optin".equals(k)?"1":""; }
    void put(int p, String k, String value) { prefs.edit().putString(key(p,k),value).apply(); }
    void placeAllUnderClock(int p){
        SharedPreferences.Editor edit=prefs.edit();
        for(String k:ScenePolicy.KEYS){
            if("spotify".equals(k)&&!enabled(p,k))continue;
            edit.putString(key(p,k+"_place"),"bottom").putBoolean(key(p,k+"_enabled"),true);
        }
        edit.apply();
    }
    void arrange(int p,LayoutPlan plan){
        SharedPreferences.Editor edit=prefs.edit();
        for(String k:ScenePolicy.KEYS){
            if(!enabled(p,k)||"off".equals(place(p,k)))continue;
            edit.putString(key(p,k+"_place"),plan.zone(k)).putString(key(p,k+"_style"),"glass");
        }
        edit.apply();
    }
    String place(int p,String k){return ScenePolicy.valid(get(p,k+"_place"),ScenePolicy.PLACES,"hub");}
    String style(int p,String k){return ScenePolicy.valid(get(p,k+"_style"),ScenePolicy.STYLES,"glass");}
    static final String[] SIZES={"small","medium","large"};
    String size(int p,String k){return ScenePolicy.valid(get(p,k+"_size"),SIZES,"medium");}
    float sizeFactor(int p,String k){return "small".equals(size(p,k))?.85f:"large".equals(size(p,k))?1.18f:1f;}
    String zone(int p,String k,String layout){return ScenePolicy.place(layout,place(p,k),enabled(p,k));}
    String summary(int p,String k){
        if("fx".equals(k))return RateOptions.display(this,p,false);
        if("notes".equals(k))return TodoLists.summary(this,p);
        String saved=get(p,k);
        if("weather".equals(k)&&get(p,"city").isEmpty())return "Выберите город";
        if(saved.isEmpty())return "notes".equals(k)?"Нет заметок":"Нет данных";
        if(!"notes".equals(k)&&!fresh(p,k,"weather".equals(k)?1800000L:21600000L))return saved+"\nКэш";
        return saved;
    }
    long cachedAt(int p,String k){return prefs.getLong(key(p,k+"_at"),0);}
    boolean fresh(int p, String k, long age) { long t=prefs.getLong(key(p,k+"_at"),0); long now=System.currentTimeMillis(); return t>0 && now>=t && now-t<age; }
    void cache(int p, String k, String value) { prefs.edit().putString(key(p,k),value).putLong(key(p,k+"_at"),System.currentTimeMillis()).apply(); }
    void city(int p, String value) { prefs.edit().putString(key(p,"city"),value).remove(key(p,"weather")).remove(key(p,"weather_at")).remove(key(p,"report")).remove(key(p,"hours")).remove(key(p,"days")).apply(); }
    void invalidate(int p,String k){prefs.edit().remove(key(p,k+"_at")).apply();}
    void clear(int p, String k) { prefs.edit().remove(key(p,k)).remove(key(p,k+"_at")).apply(); }
    private static HttpURLConnection connect(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(5000); c.setReadTimeout(6000); c.setInstanceFollowRedirects(false);
        if(c.getResponseCode()!=200){c.disconnect();throw new java.io.IOException("HTTP");}
        return c;
    }
    private static JSONObject json(String address) throws Exception {
        HttpURLConnection c=connect(address);
        try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096]; int n,total=0;
            while((n=in.read(buf))!=-1){total+=n;if(total>262144)throw new java.io.IOException("response too large");out.write(buf,0,n);}
            return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
        } finally { c.disconnect(); }
    }
    static final class Forecast {
        final String current, hours, days,report;
        Forecast(String current,String hours,String days,String report){this.report=report;this.current=current;this.hours=hours;this.days=days;}
    }
    void cacheWeather(int p,Forecast f){
        prefs.edit().putString(key(p,"weather"),f.current).putLong(key(p,"weather_at"),System.currentTimeMillis())
            .putString(key(p,"report"),f.report).putString(key(p,"hours"),f.hours).putString(key(p,"days"),f.days).apply();
    }
    static String condition(int code){
        if(code==0)return "Ясно";
        if(code==1||code==2)return "Переменная облачность";
        if(code==3)return "Пасмурно";
        if(code==45||code==48)return "Туман";
        if(code>=51&&code<=57)return "Морось";
        if(code>=61&&code<=67||code>=80&&code<=82)return "Дождь";
        if(code>=71&&code<=77||code==85||code==86)return "Снег";
        if(code==95||code==96||code==99)return "Гроза";
        return "";
    }
    static int firstHour(JSONArray times,String current){
        if(current.length()<13)return 0;
        String hour=current.substring(0,13);
        for(int i=0;i<times.length();i++)if(times.optString(i).startsWith(hour))return i;
        return 0;
    }
    static Forecast weather(String city) throws Exception {
        JSONArray results=json("https://geocoding-api.open-meteo.com/v1/search?count=1&language=ru&format=json&name="+URLEncoder.encode(city,"UTF-8")).optJSONArray("results");
        if(results==null||results.length()==0) throw new java.io.IOException("Город не найден");
        JSONObject place=results.getJSONObject(0);
        JSONObject forecast=json("https://api.open-meteo.com/v1/forecast?latitude="+place.getDouble("latitude")+"&longitude="+place.getDouble("longitude")+"&current=temperature_2m,weather_code,relative_humidity_2m,wind_speed_10m&hourly=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,sunrise,sunset&forecast_days=5&timezone=auto");
        JSONObject now=forecast.getJSONObject("current");
        String current=Math.round(now.getDouble("temperature_2m"))+"°C  ·  "+place.getString("name");
        String sky=condition(now.optInt("weather_code",-1));
        if(!sky.isEmpty())current+="\n"+sky;
        JSONObject hourly=forecast.optJSONObject("hourly"), daily=forecast.optJSONObject("daily");
        StringBuilder hours=new StringBuilder(),days=new StringBuilder();
        if(hourly!=null){
            JSONArray times=hourly.getJSONArray("time"), temps=hourly.getJSONArray("temperature_2m");
            int first=firstHour(times,now.optString("time",""));
            for(int i=first;i<Math.min(first+18,Math.min(times.length(),temps.length()));i+=3){
                if(temps.isNull(i))continue;
                String time=times.getString(i);
                hours.append(time.substring(time.indexOf('T')+1)).append("   ").append(Math.round(temps.getDouble(i))).append("°C\n");
            }
        }
        if(daily!=null){
            JSONArray times=daily.getJSONArray("time"), lows=daily.getJSONArray("temperature_2m_min"), highs=daily.getJSONArray("temperature_2m_max");
            for(int i=0;i<Math.min(5,Math.min(times.length(),Math.min(lows.length(),highs.length())));i++){
                if(lows.isNull(i)||highs.isNull(i))continue;
                days.append(times.getString(i).substring(5)).append("   ").append(Math.round(lows.getDouble(i))).append("° / ").append(Math.round(highs.getDouble(i))).append("°C\n");
            }
            JSONArray sun=daily.optJSONArray("sunrise"),set=daily.optJSONArray("sunset");
            if(sun!=null&&set!=null&&sun.length()>0&&set.length()>0){
                String rise=sun.getString(0),dusk=set.getString(0);
                days.append("Восход ").append(rise.substring(rise.indexOf('T')+1)).append(" · закат ").append(dusk.substring(dusk.indexOf('T')+1));
            }
        }
        return new Forecast(current,hours.toString().trim(),days.toString().trim(),forecast.toString());
    }
    static String fiatRates() throws Exception {
        HttpURLConnection c=connect("https://www.cbr.ru/scripts/XML_daily.asp");
        Map<String,Double> values=new LinkedHashMap<>();
        String date="";
        try(InputStream in=c.getInputStream()){
            XmlPullParser parser=Xml.newPullParser(); parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false); parser.setInput(in,null);
            String code="",value=""; int nominal=1; int event;
            while((event=parser.next())!=XmlPullParser.END_DOCUMENT){
                if(event==XmlPullParser.START_TAG){
                    String tag=parser.getName();
                    if("ValCurs".equals(tag)) date=parser.getAttributeValue(null,"Date");
                    else if("Valute".equals(tag)){code="";value="";nominal=1;}
                    else if("CharCode".equals(tag)) code=parser.nextText();
                    else if("Nominal".equals(tag)) nominal=Integer.parseInt(parser.nextText().trim());
                    else if("Value".equals(tag)) value=parser.nextText();
                } else if(event==XmlPullParser.END_TAG && "Valute".equals(parser.getName()) && nominal>0 && !value.isEmpty()){
                    if(java.util.Arrays.asList(RateOptions.FIAT).contains(code)) values.put(code,Double.parseDouble(value.replace(',','.'))/nominal);
                }
            }
        } finally { c.disconnect(); }
        if(values.isEmpty())throw new java.io.IOException("No rates");
        JSONObject out=new JSONObject().put("date",date);
        for(Map.Entry<String,Double> e:values.entrySet())if(Double.isFinite(e.getValue())&&e.getValue()>0)out.put(e.getKey(),e.getValue());
        return out.toString();
    }
    static String cryptoRates()throws Exception{
        JSONObject response=json("https://api.kraken.com/0/public/Ticker?pair=XBTUSD,TONUSD,SOLUSD,ETHUSD,XRPUSD&assetVersion=1");
        JSONArray errors=response.optJSONArray("error");
        if(errors!=null&&errors.length()>0)throw new java.io.IOException("Ticker unavailable");
        JSONObject result=response.getJSONObject("result"),out=new JSONObject();
        for(String code:RateOptions.CRYPTO){
            JSONObject ticker=result.optJSONObject(code+"/USD");
            if(ticker==null)ticker=result.optJSONObject("BTC".equals(code)?"XXBTZUSD":"ETH".equals(code)?"XETHZUSD":"XRP".equals(code)?"XXRPZUSD":code+"USD");
            if(ticker==null)continue;JSONArray last=ticker.optJSONArray("c");if(last==null)continue;
            double v=last.optDouble(0,Double.NaN);if(Double.isFinite(v)&&v>0)out.put(code,v);
        }
        if(out.length()==0)throw new java.io.IOException("No crypto rates");
        out.put("date",new java.text.SimpleDateFormat("dd.MM HH:mm",Locale.ROOT).format(new java.util.Date()));
        return out.toString();
    }
}
