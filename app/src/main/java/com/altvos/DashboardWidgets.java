package com.altvos;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.EditText;
import android.text.InputFilter;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import android.util.Xml;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Dashboard data remains on this TV. Only public, read-only provider requests. */
final class DashboardWidgets {
    private static final long MINUTE = 60_000L;
    private static final int MAX_RESPONSE = 512 * 1024;
    private static final String DEFAULT_CITY = "Иркутск";
    private static final String CBR = "https://www.cbr.ru/scripts/XML_daily.asp";
    private static final String MIRROR = "https://www.cbr-xml-daily.ru/daily_json.js";
    private static final String KRAKEN = "https://api.kraken.com/0/public/Ticker?pair=XBTUSD,ETHUSD,SOLUSD,USDTUSD";
    private static final String NEWS = "https://habr.com/ru/rss/news/?fl=ru";
    private static final String WEATHER_SEARCH = "https://geocoding-api.open-meteo.com/v1/search?count=5&language=ru&format=json&name=";
    private final LauncherActivity host;
    private final SharedPreferences prefs;
    private final SharedPreferences launcherPrefs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final long[] lastAttempt = new long[3];
    private final boolean[] running = new boolean[3];
    private volatile boolean closed;
    // Java field names are JNI contract. No mutable user/provider object reaches Slint.
    static final class Card {
        final String id,title,value,detail,status;
        Card(String id,String title,String value,String detail,String status) {
            this.id=id;this.title=title;this.value=value;this.detail=detail;this.status=status;
        }
    }
    DashboardWidgets(LauncherActivity host) {
        this.host=host;
        prefs=host.getSharedPreferences("unvrsl_dashboard_v1",0);
        launcherPrefs=host.getSharedPreferences("unvrsl_altvos_v040",0);
    }
    String note() {return prefs.getString("note","");}
    void setNote(String value) {prefs.edit().putString("note",DashboardPolicy.limit(value,2000)).apply();}
    boolean notePreview(){return prefs.getBoolean("note_preview",false);}
    void setNotePreview(boolean value){prefs.edit().putBoolean("note_preview",value).apply();}
    String city(){return prefs.getString("city",DEFAULT_CITY);}
    void setCity(String value) {
        String clean=DashboardPolicy.limit(value,80).replaceAll("\\s+"," ").trim();
        if (clean.isEmpty() || clean.equals(city())) return;
        prefs.edit().putString("city",clean).remove("data_weather").remove("error_weather").apply();
        synchronized(this){lastAttempt[0]=0;}
        refresh(false);
    }
    boolean centerClock(){return prefs.getBoolean("center_clock",true);}
    int clockStyle(){return DashboardPolicy.clockStyle(prefs.getInt("clock_style",0));}
    private static final String[] CLOCK_STYLES={"Классический","Тонкий","Жирный"};
    boolean centerWeather(){return prefs.getBoolean("center_weather",true);}
    private boolean centerWeatherActive(){return DashboardPolicy.inlineWeather(launcherPrefs.getBoolean("clock",true),centerClock(),centerWeather());}
    String centerWeatherCaption(){
        if(!centerWeatherActive())return "";
        JSONObject d=cached("weather");
        boolean valid=d.has("temperature") && city().equals(d.optString("query"));
        return DashboardPolicy.weatherCaption(city(),valid?d.optInt("temperature"):null,status("weather",d,60*MINUTE));
    }
    boolean enabled(String id){return prefs.getBoolean("show_"+id,true);}
    private String order(){return prefs.getString("order","notes,weather,rates,news");}
    private static String label(String id){switch(id){case "notes":return "Заметки";case "weather":return "Погода";case "rates":return "Курсы";case "news":return "Новости";default:return "";}}
    private JSONObject cached(String id) { try{return new JSONObject(prefs.getString("data_"+id,"{}"));}catch(Exception e){return new JSONObject();} }
    private String status(String id,JSONObject d,long ttl) {
        return d.optLong("received",0)==0 ? (isRunning(id)?"Загрузка…":"Нет данных")
            : (prefs.getBoolean("error_"+id,false)||DashboardPolicy.stale(System.currentTimeMillis(),d.optLong("received"),ttl)) ? "Из кэша" : "";
    }
    private String detailStatus(String id,JSONObject d,long ttl){String value=status(id,d,ttl);return value.isEmpty()?"Получено":value;}
    private boolean isRunning(String id){synchronized(this){return running[id.equals("weather")?0:id.equals("rates")?1:2];}}
    private String time(long millis){return millis>0?new SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(millis)):"—";}
    Card[] cards(){
        refresh(false);
        ArrayList<Card> rows=new ArrayList<>();
        boolean inline=centerWeatherActive();
        for(String id:DashboardPolicy.order(order())) if(DashboardPolicy.showCard(id,enabled(id),inline)){
            JSONObject d=cached(id);
            switch(id){
                case "notes":
                    String note=note().trim();
                    rows.add(new Card(id,label(id),note.isEmpty()?"Новая заметка":notePreview()?DashboardPolicy.limit(note.replaceAll("\\s+"," "),80):"Есть заметка",note.isEmpty()?"Нажмите OK":notePreview()?"На этом ТВ":"Просмотр скрыт",""));break;
                case "weather":
                    boolean weather=d.has("temperature") && city().equals(d.optString("query"));
                    rows.add(new Card(id,label(id),weather?d.optInt("temperature")+"°":"—",weather?d.optString("place")+" · "+d.optString("condition"):city(),status(id,d,60*MINUTE)));break;
                case "rates":
                    String value=d.has("USD")?"$ "+DashboardPolicy.number(d.optDouble("USD"),2)+"  ₽":"—";
                    String detail=d.has("EUR")?"€ "+DashboardPolicy.number(d.optDouble("EUR"),2)+"  ·  ¥ "+DashboardPolicy.number(d.optDouble("CNY"),2):"Валюта и крипто";
                    rows.add(new Card(id,label(id),value,detail,status(id,d,36*60*MINUTE)));break;
                case "news":
                    JSONArray news=d.optJSONArray("items");JSONObject item=news!=null&&news.length()>0?news.optJSONObject(0):null;
                    rows.add(new Card(id,label(id),item!=null?DashboardPolicy.limit(item.optString("title"),120):"—","Хабр · последние новости",status(id,d,6*60*MINUTE)));break;
            }
        }
        return rows.toArray(new Card[0]);
    }
    void refresh(boolean forced) {refreshOne("weather",forced);refreshOne("rates",forced);refreshOne("news",forced);}
    private void refreshOne(String id,boolean forced) {
        if(closed||(!enabled(id)&&!(id.equals("weather")&&centerWeatherActive())&&!forced))return;
        int n=id.equals("weather")?0:id.equals("rates")?1:2;
        long now=System.currentTimeMillis();
        synchronized(this){
            if(closed)return;
            long interval=n==0?15*MINUTE:n==1?30*MINUTE:20*MINUTE;
            JSONObject previous=cached(id);
            if(running[n] || now-lastAttempt[n]<(forced?15_000:interval) || (!forced && !DashboardPolicy.stale(now,previous.optLong("received"),interval)))return;
            running[n]=true;lastAttempt[n]=now;
            String requestCity=city();
            worker.execute(()->{
                try{
                    JSONObject result=n==0?weather(requestCity):n==1?rates(previous):news();
                    if(!closed&&(n!=0||requestCity.equals(city()))) {
                        result.put("received",System.currentTimeMillis());
                        prefs.edit().putString("data_"+id,result.toString()).putBoolean("error_"+id,false).apply();
                    }
                }catch(Exception error){if(!closed&&(n!=0||requestCity.equals(city())))prefs.edit().putBoolean("error_"+id,true).apply();}
                finally{synchronized(this){running[n]=false; if(n==0&&!requestCity.equals(city()))lastAttempt[n]=0;}}
            });
        }
    }
    private static byte[] read(String address,String host) throws Exception {
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol())||!host.equalsIgnoreCase(url.getHost())||url.getUserInfo()!=null||(url.getPort()!=-1&&url.getPort()!=443))throw new IOException("Untrusted source");
        HttpsURLConnection cn=(HttpsURLConnection)url.openConnection();
        try{
            cn.setInstanceFollowRedirects(false);cn.setConnectTimeout(7000);cn.setReadTimeout(7000);
            cn.setRequestProperty("User-Agent","UNVRSL-TV/3 dashboard (read-only)");
            cn.setRequestProperty("Accept-Encoding","identity");
            if(cn.getResponseCode()!=200||cn.getContentLengthLong()>MAX_RESPONSE)throw new IOException("Unavailable");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=cn.getInputStream()){
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1){if(out.size()+count>MAX_RESPONSE)throw new IOException("Response limit");out.write(buffer,0,count);}
            }
            return out.toByteArray();
        }finally{cn.disconnect();}
    }
    private static JSONObject json(String address,String host)throws Exception{return new JSONObject(new String(read(address,host),StandardCharsets.UTF_8));}
    private JSONObject weather(String query)throws Exception {
        double lat=52.2864,lon=104.2807;
        String place=DEFAULT_CITY;
        if(!DEFAULT_CITY.equalsIgnoreCase(query)){
            JSONObject geo=json(WEATHER_SEARCH+URLEncoder.encode(query,"UTF-8"),"geocoding-api.open-meteo.com");
            JSONArray matches=geo.optJSONArray("results");if(matches==null||matches.length()==0)throw new IOException("City not found");
            JSONObject row=matches.getJSONObject(0);lat=row.getDouble("latitude");lon=row.getDouble("longitude");
            place=DashboardPolicy.limit(row.getString("name")+" · "+row.optString("country",""),80);
        }
        if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IOException("Coordinates");
        String url=String.format(Locale.ROOT,"https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,weather_code,apparent_temperature&timezone=auto&forecast_days=1",lat,lon);
        JSONObject current=json(url,"api.open-meteo.com").getJSONObject("current");
        double temp=current.getDouble("temperature_2m"),feel=current.getDouble("apparent_temperature");
        if(!Double.isFinite(temp)||Math.abs(temp)>100||!Double.isFinite(feel)||Math.abs(feel)>150)throw new IOException("Temperature");
        return new JSONObject().put("query",query).put("place",place).put("temperature",(int)Math.round(temp)).put("feels",(int)Math.round(feel)).put("condition",DashboardPolicy.weather(current.getInt("weather_code"))).put("observed",current.optString("time",""));
    }
    private static XmlPullParser xmlParser(byte[] data)throws Exception{
        // Never allow document declarations, entity expansion or external resources.
        String head=new String(data,StandardCharsets.ISO_8859_1).toUpperCase(Locale.ROOT);
        if(head.contains("<!DOCTYPE")||head.contains("<!ENTITY"))throw new IOException("Unsupported XML declaration");
        XmlPullParser p=Xml.newPullParser();p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);p.setInput(new ByteArrayInputStream(data),null);return p;
    }
    private static double positive(double d)throws IOException{if(!Double.isFinite(d)||d<=0||d>1e10)throw new IOException("Invalid price");return d;}
    private JSONObject fiat()throws Exception{
        try{
            XmlPullParser p=xmlParser(read(CBR,"www.cbr.ru"));JSONObject out=new JSONObject();
            String code="",val="",date="";double nominal=0;boolean entry=false;
            for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT;event=p.next()){
                if(event==XmlPullParser.START_TAG){String tag=p.getName();if("ValCurs".equals(tag))date=p.getAttributeValue(null,"Date");else if("Valute".equals(tag)){entry=true;code="";val="";nominal=0;}
                    else if(entry&&"CharCode".equals(tag))code=p.nextText();else if(entry&&"Nominal".equals(tag))nominal=Double.parseDouble(p.nextText());else if(entry&&"Value".equals(tag))val=p.nextText();}
                if(event==XmlPullParser.END_TAG&&"Valute".equals(p.getName())){entry=false;if(code.equals("USD")||code.equals("EUR")||code.equals("CNY"))out.put(code,positive(Double.parseDouble(val.replace(',','.'))/positive(nominal)));}
            }
            if(!out.has("USD")||!out.has("EUR")||!out.has("CNY"))throw new IOException("Incomplete CBR");
            return out.put("fiat_source","Банк России").put("fiat_date",date);
        }catch(Exception unavailable){
            JSONObject raw=json(MIRROR,"www.cbr-xml-daily.ru"),values=raw.getJSONObject("Valute"),out=new JSONObject();
            for(String code:new String[]{"USD","EUR","CNY"}){JSONObject row=values.getJSONObject(code);out.put(code,positive(row.getDouble("Value")/positive(row.getDouble("Nominal"))));}
            return out.put("fiat_source","Банк России · зеркало CBR XML Daily").put("fiat_date",raw.optString("Date",""));
        }
    }
    private JSONObject rates(JSONObject previous)throws Exception{
        JSONObject out=fiat();
        try{
            JSONObject raw=json(KRAKEN,"api.kraken.com");JSONArray errors=raw.optJSONArray("error");if(errors!=null&&errors.length()>0)throw new IOException("Kraken unavailable");
            JSONObject result=raw.getJSONObject("result");for(java.util.Iterator<String> it=result.keys();it.hasNext();){
                String key=it.next();String symbol=key.contains("XBT")||key.contains("BTC")?"BTC":key.contains("ETH")?"ETH":key.contains("SOL")?"SOL":key.contains("USDT")?"USDT":"";
                if(!symbol.isEmpty())out.put(symbol,positive(result.getJSONObject(key).getJSONArray("c").getDouble(0)));
            }
            out.put("crypto_received",System.currentTimeMillis()).put("crypto_source","Kraken · USD");
        }catch(Exception e){
            for(String symbol:new String[]{"BTC","ETH","SOL","USDT"})if(previous.has(symbol))out.put(symbol,previous.getDouble(symbol));
            out.put("crypto_received",previous.optLong("crypto_received",0)).put("crypto_source","Kraken · сохранённые данные");
        }
        return out;
    }
    private JSONObject news()throws Exception{
        XmlPullParser p=xmlParser(read(NEWS,"habr.com"));JSONArray items=new JSONArray();JSONObject item=null;
        for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT&&items.length()<6;event=p.next()){
            if(event==XmlPullParser.START_TAG){String tag=p.getName();if("item".equals(tag))item=new JSONObject();else if(item!=null&&("title".equals(tag)||"link".equals(tag)||"pubDate".equals(tag)))item.put(tag,DashboardPolicy.limit(p.nextText().trim(),tag.equals("link")?500:160));}
            if(event==XmlPullParser.END_TAG&&"item".equals(p.getName())&&item!=null){if(!item.optString("title").isEmpty()&&DashboardPolicy.allowedNewsLink(item.optString("link")))items.put(item);item=null;}
        }
        if(items.length()==0)throw new IOException("No headlines");return new JSONObject().put("items",items).put("source","Хабр · RSS");
    }
    private DeviceSettings.Row row(String title,String value,String action){return new DeviceSettings.Row(title,value,action);}
    DeviceSettings.Row[] rows(String page){
        ArrayList<DeviceSettings.Row> rows=new ArrayList<>();
        if(page.equals("widgets")){
            rows.add(row("Часы по центру",centerClock()?"Вкл.":"Выкл.","widget:clock"));
            rows.add(row("Стиль часов",CLOCK_STYLES[clockStyle()],"widget:clockStyle"));
            rows.add(row("Погода рядом с часами",centerWeather()?"Вкл.":"Выкл.","widget:clockWeather"));
            for(String id:DashboardPolicy.order(order()))rows.add(row(label(id),id.equals("weather")&&centerWeatherActive()?"У часов":enabled(id)?"Вкл.":"Выкл.","page:widgets-"+id));
            rows.add(row("Порядок карточек","","page:widgets-order"));
        }else if(page.equals("widgets-order")){
            int index=0;for(String id:DashboardPolicy.order(order()))rows.add(row(label(id),String.valueOf(++index)+" · < / >","widget:move:"+id));
        }else{
            String id=page.substring("widgets-".length());if(!DashboardPolicy.IDS.contains(id))return new DeviceSettings.Row[]{row("Недоступно","","")};
            rows.add(row(id.equals("weather")?"Отдельная карточка":"На главном экране",enabled(id)?"Вкл.":"Выкл.","widget:show:"+id));
            if(id.equals("weather")&&centerWeatherActive())rows.add(row("Сейчас погода","У часов",""));
            if(id.equals("notes")){
                rows.add(row("Текст заметки",note().isEmpty()?"Пусто":"На этом ТВ","widget:note"));
                rows.add(row("Предпросмотр",notePreview()?"Вкл.":"Выкл.","widget:notePreview"));
            }else if(id.equals("weather")){
                JSONObject d=cached(id);rows.add(row("Город",city(),"widget:city"));
                if(d.has("temperature")){rows.add(row(d.optString("place"),d.optInt("temperature")+"° · "+d.optString("condition"),""));rows.add(row("Ощущается как",d.optInt("feels")+"°",""));rows.add(row("Прогноз на",d.optString("observed"),""));}
                rows.add(row("Источник","Open-Meteo",""));rows.add(row("Обновлено",time(d.optLong("received")),""));rows.add(row("Состояние",detailStatus(id,d,60*MINUTE),""));rows.add(row("Обновить","","widget:refresh:weather"));
            }else if(id.equals("rates")){
                JSONObject d=cached(id);for(String symbol:new String[]{"USD","EUR","CNY"})rows.add(row(symbol,d.has(symbol)?DashboardPolicy.number(d.optDouble(symbol),2)+" ₽":"—",""));
                rows.add(row("Дата курса",d.optString("fiat_date","—"),""));rows.add(row("Источник",d.optString("fiat_source","Банк России"),""));
                for(String symbol:new String[]{"BTC","ETH","SOL","USDT"})rows.add(row(symbol,d.has(symbol)?"$ "+DashboardPolicy.number(d.optDouble(symbol),2):"—",""));
                rows.add(row("Крипто · Kraken",(DashboardPolicy.stale(System.currentTimeMillis(),d.optLong("crypto_received"),60*MINUTE)||d.optString("crypto_source").contains("сохранённые")?"Из кэша · ":"")+time(d.optLong("crypto_received")),""));rows.add(row("Состояние",detailStatus(id,d,36*60*MINUTE),""));rows.add(row("Обновить","","widget:refresh:rates"));
            }else if(id.equals("news")){
                JSONObject d=cached(id);JSONArray items=d.optJSONArray("items");if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);if(item!=null)rows.add(row(item.optString("title"),DashboardPolicy.limit(item.optString("pubDate"),25),"widget:news:"+i));}
                rows.add(row("Источник","Хабр · RSS",""));rows.add(row("Обновлено",time(d.optLong("received")),""));rows.add(row("Состояние",detailStatus(id,d,6*60*MINUTE),""));rows.add(row("Обновить","","widget:refresh:news"));
            }
        }
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    boolean apply(String action,int direction){
        if(action.equals("widget:clock")){prefs.edit().putBoolean("center_clock",!centerClock()).apply();return true;}
        if(action.equals("widget:clockStyle")){prefs.edit().putInt("clock_style",DashboardPolicy.nextClockStyle(clockStyle(),direction)).apply();return true;}
        if(action.equals("widget:clockWeather")){prefs.edit().putBoolean("center_weather",!centerWeather()).apply();refresh(false);return true;}
        if(action.equals("widget:notePreview")){setNotePreview(!notePreview());return true;}
        if(action.startsWith("widget:show:")){String id=action.substring(12);if(!DashboardPolicy.IDS.contains(id))return false;prefs.edit().putBoolean("show_"+id,!enabled(id)).apply();return true;}
        if(action.startsWith("widget:move:")){String id=action.substring(12);if(!DashboardPolicy.IDS.contains(id)||direction==0)return false;prefs.edit().putString("order",DashboardPolicy.move(order(),id,direction)).apply();return true;}
        if(action.startsWith("widget:refresh:")){String id=action.substring(15);if(!DashboardPolicy.IDS.contains(id)||id.equals("notes"))return false;refreshOne(id,true);return true;}
        if(action.equals("widget:note")||action.equals("widget:city")){
            boolean noteEdit=action.equals("widget:note");host.runOnUiThread(()->{
                if(host.isFinishing()||host.isDestroyed())return;
                EditText edit=new EditText(host);edit.setSingleLine(!noteEdit);edit.setMaxLines(noteEdit?7:1);edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(noteEdit?2000:80)});edit.setText(noteEdit?note():city());edit.setSelection(edit.length());
                AlertDialog dialog=new AlertDialog.Builder(host).setTitle(noteEdit?"Заметка на этом ТВ":"Город для прогноза").setView(edit)
                    .setPositiveButton("Сохранить",(d,w)->{if(noteEdit)setNote(edit.getText().toString());else setCity(edit.getText().toString());}).setNegativeButton("Отмена",null).create();
                dialog.setOnShowListener(d->{edit.requestFocus();if(dialog.getWindow()!=null){dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);}});dialog.show();
            });return true;
        }
        if(action.startsWith("widget:news:")){
            try{int i=Integer.parseInt(action.substring(12));JSONObject item=cached("news").getJSONArray("items").getJSONObject(i);String url=item.getString("link"), title=item.optString("title"), date=item.optString("pubDate");if(!DashboardPolicy.allowedNewsLink(url))return false;host.runOnUiThread(()->{
                if(host.isFinishing()||host.isDestroyed())return;
                new AlertDialog.Builder(host).setTitle(title).setMessage("Хабр\n"+date)
                    .setPositiveButton("Открыть источник",(d,w)->{try{host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException e){new AlertDialog.Builder(host).setMessage("Браузер недоступен").setPositiveButton("OK",null).show();}}).setNegativeButton("Закрыть",null).show();
            });return true;}catch(Exception e){return false;}
        }
        return false;
    }
    synchronized void close(){closed=true;worker.shutdownNow();}
}
