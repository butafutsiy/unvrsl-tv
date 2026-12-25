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
import java.util.List;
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
    private final SpotifySessions spotify;
    private final MediaShelfPanel media;
    private volatile boolean foreground;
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
        spotify=new SpotifySessions(host);media=new MediaShelfPanel(host);
    }
    void previewStarted(){spotify.enabled(false);media.configure(false,false,false);}
    void foreground(boolean active){foreground=active;spotify.foreground(active);media.configure(enabled("media"),mediaConsent(),active);}
    private boolean mediaConsent(){return prefs.getBoolean("media_consent",false);}
    private void configureMedia(){media.configure(enabled("media"),mediaConsent(),foreground);}
    private SpotifySessions.Snapshot spotifySnapshot(){spotify.enabled(enabled("spotify"));return spotify.snapshot();}
    private static String spotifyStatus(String status){switch(status){
        case "not_installed":return "Не установлен";
        case "permission_required":return "Нужен доступ";
        case "no_session":return "Нет активного трека";
        case "unavailable":return "Недоступно";
        case "disabled":return "Выкл.";
        case "background":return "Откройте Spotify";
        default:return "Готово";
    }}
    private static String playback(String state){switch(state){
        case "playing":return "Играет";case "paused":return "Пауза";case "buffering":return "Загрузка…";case "stopped":return "Остановлено";default:return "Состояние не сообщено";
    }}
    String spotifyArtKey(){
        if(host.appearancePreviewActive()||!visibleIds().contains("spotify")||!foreground)return "";
        SpotifySessions.Snapshot snap=spotifySnapshot();
        return snap.artwork==null?"":Integer.toString(System.identityHashCode(snap.artwork));
    }
    int[] spotifyArtPixels(){
        if(host.appearancePreviewActive()||!visibleIds().contains("spotify")||!foreground)return null;
        android.graphics.Bitmap b=spotifySnapshot().artwork;
        if(b==null||b.isRecycled())return null;
        android.graphics.Bitmap scaled=null;
        try{
            int side=Math.min(b.getWidth(),b.getHeight()); if(side<=0)return null;
            scaled=android.graphics.Bitmap.createBitmap(128,128,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c=new android.graphics.Canvas(scaled);
            int x=(b.getWidth()-side)/2,y=(b.getHeight()-side)/2;
            c.drawBitmap(b,new android.graphics.Rect(x,y,x+side,y+side),new android.graphics.Rect(0,0,128,128),new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            int[] out=new int[128*128];scaled.getPixels(out,0,128,0,0,128,128);return out;
        }catch(RuntimeException|OutOfMemoryError unavailable){return null;}finally{if(scaled!=null)scaled.recycle();}
    }
    String note() {return prefs.getString("note","");}
    void setNote(String value) {prefs.edit().putString("note",DashboardPolicy.limit(value,2000)).apply();}
    boolean notePreview(){return host.appearance().bool(true,"note_preview",false);}
    void setNotePreview(boolean value){prefs.edit().putBoolean("note_preview",value).apply();}
    String city(){return prefs.getString("city",DEFAULT_CITY);}
    void setCity(String value) {
        String clean=DashboardPolicy.limit(value,80).replaceAll("\\s+"," ").trim();
        if (clean.isEmpty() || clean.equals(city())) return;
        prefs.edit().putString("city",clean).remove("data_weather").remove("error_weather").apply();
        synchronized(this){lastAttempt[0]=0;}
        refresh(false);
    }
    boolean centerClock(){return host.appearance().bool(true,"center_clock",true);}
    int clockPosition(){return DashboardPolicy.clockPosition(host.appearance().bool(false,"clock",true),centerClock(),host.appearance().integer(true,"clock_position",-1));}
    boolean changeClockPosition(int direction){
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            int next=DashboardPolicy.nextClockPosition(stage.bool(false,"clock",true),centerClock(),stage.integer(true,"clock_position",-1),direction);
            stage.put(false,"clock",next!=2);
            if(next!=2){stage.put(true,"center_clock",DashboardPolicy.largeClock(next));stage.put(true,"clock_position",next);}
            return true;
        }
    }
    int widgetAlignment(){return DashboardPolicy.alignment(host.appearance().integer(true,"widget_alignment",1));}
    int widgetGlassStyle(){return DashboardPolicy.glassStyle(host.appearance().integer(true,"widget_glass_style",0));}
    int cardSize(String id){
        if(!DashboardPolicy.canSize(id))return 0;
        int legacy=DashboardPolicy.canWide(id)&&host.appearance().bool(true,"wide_"+id,false)?1:0;
        return DashboardPolicy.widgetSize(host.appearance().integer(true,"widget_size_"+id,legacy));
    }
    int sizeCode(){int code=0,index=0;for(String id:visibleIds()){code|=cardSize(id)<<(2*index);index++;}return code;}
    int[] appearanceSnapshot(){return new int[]{widgetInkMode(),vpnPlacement(),clockSize(),clockStyle(),clockPosition(),widgetAlignment(),widgetGlassStyle(),sizeCode()};}
    private static final String[] CLOCK_POS_LABELS={"Центр","Справа вверху","Скрыты","Слева","Справа","Слева вверху","Центр ниже","Во весь экран"};
    private static final String[] WIDGET_ALIGNMENT={"Слева","По центру","Справа"};
    private static final String[] GLASS_STYLES={"Прозрачное","Матовое","Мягкое"};
    int clockStyle(){return DashboardPolicy.clockStyle(host.appearance().integer(true,"clock_style",0));}
    int widgetInkMode(){return DashboardPolicy.widgetInkMode(host.appearance().integer(true,"widget_ink_mode",0));}
    private static final String[] WIDGET_INK_MODES={"Авто","Белый","Тёмный"};
    int clockSize(){return DashboardPolicy.clockSize(host.appearance().integer(true,"clock_size",2));}
    private static final String[] CLOCK_SIZES={"Очень маленький","Маленький","Средний","Большой","Очень большой"};
    private static final String[] CLOCK_STYLES={"Классический","Тонкий","Жирный","Узкий","Моноширинный","Разреженный","Широкий","Мягкий","Табло"};
    boolean showClockDate(){return host.appearance().bool(true,"show_clock_date",true);}
    boolean centerWeather(){return host.appearance().bool(true,"center_weather",true);}
    private boolean centerWeatherActive(){return DashboardPolicy.inlineWeather(host.appearance().bool(false,"clock",true),centerClock(),centerWeather());}
    String centerWeatherCaption(){
        if(!centerWeatherActive())return "";
        JSONObject d=cached("weather");
        boolean valid=d.has("temperature") && city().equals(d.optString("query"));
        return DashboardPolicy.weatherCaption(city(),valid?d.optInt("temperature"):null,status("weather",d,60*MINUTE));
    }
    int vpnPlacement(){return DashboardPolicy.vpnPlacement(host.appearance().integer(true,"vpn_placement",0));}
    private static final String[] VPN_PLACEMENTS={"Только в панели", "Сверху", "Карточка"};
    boolean enabled(String id){return id.equals("vpn")?vpnPlacement()==2:host.appearance().bool(true,"show_"+id,DashboardPolicy.defaultEnabled(id));}
    private List<String> enabledIds(){
        List<String> selected=new ArrayList<>();
        for(String id:DashboardPolicy.IDS) if(enabled(id))selected.add(id);
        return selected;
    }
    private List<String> visibleIds(){
        return DashboardPolicy.visible(order(),enabledIds(),centerWeatherActive());
    }

    /** Stable native tray record: label, status, active position/count, visible
     * card index (or -1). Fixed selector order, never provider/private data. */
    String previewWidgetInfo(int index){
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!stage.active()||index<0||index>=DashboardPolicy.IDS.size())return "";
            String id=DashboardPolicy.IDS.get(index);
            List<String> active=DashboardPolicy.active(order(),enabledIds(),centerWeatherActive());
            int position=active.indexOf(id);
            int visible=position>=0&&position<DashboardPolicy.MAX_VISIBLE?position:-1;
            String state;
            if(id.equals("weather")&&centerWeatherActive())state="У часов";
            else if(id.equals("vpn")&&vpnPlacement()!=2)
                state=vpnPlacement()==1?"Сверху":"В панели";
            else if(position<0)state="Скрыт";
            else state=visible>=0?"На главном":"Вне ряда";
            return label(id)+"\n"+state+"\n"+(position<0?"—":(position+1)+" / "+active.size())+"\n"+visible+"\n"+DashboardPolicy.widgetSizeLabel(cardSize(id));
        }
    }

    /** Only explicit staged layout commands. The stage monitor is held across
     * validation/read/write so onStop/cancel cannot turn a late UI action into
     * a committed preference mutation. No refresh, consent or provider calls. */
    boolean previewWidgetAction(String action){
        if(action==null||action.length()>64)return false;
        String[] parts=action.split(":",-1);
        if(parts.length<3||!"preview".equals(parts[0])||!DashboardPolicy.IDS.contains(parts[2]))return false;
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!stage.active())return false;
            String id=parts[2];
            if("widgetMove".equals(parts[1])&&parts.length==4){
                int delta="-1".equals(parts[3])?-1:"1".equals(parts[3])?1:0;
                String next=DashboardPolicy.moveActive(order(),enabledIds(),centerWeatherActive(),id,delta);
                if(next==null)return false;
                stage.put(true,"order",next);
                return true;
            }
            if(!"widgetToggle".equals(parts[1])||parts.length!=3)return false;
            if(id.equals("vpn")){
                stage.put(true,"vpn_placement",DashboardPolicy.previewVpnToggle(vpnPlacement()));
            }else if(id.equals("weather")){
                // A toggle is about actual visibility, not merely the card flag.
                // Hide weather in both positions, or re-enable a separate card.
                boolean shown=DashboardPolicy.previewWeatherToggle(centerWeatherActive(),enabled(id));
                stage.put(true,"center_weather",false);
                stage.put(true,"show_weather",shown);
            }else stage.put(true,"show_"+id,!enabled(id));
            return true;
        }
    }
    private String widgetState(String id){
        if(id.equals("vpn"))return vpnPlacement()==2&&!visibleIds().contains(id)?"Вне первых 4":VPN_PLACEMENTS[vpnPlacement()];
        if(id.equals("weather")&&centerWeatherActive())return "У часов";
        if(!enabled(id))return "Выкл.";
        return visibleIds().contains(id)?"Вкл.":"Вне первых 4";
    }
    private String order(){return host.appearance().string(true,"order","notes,weather,rates,news");}
    private static String label(String id){switch(id){case "notes":return "Заметки";case "weather":return "Погода";case "rates":return "Курсы";case "news":return "Новости";case "vpn":return "VPN";case "spotify":return "Spotify";case "media":return "Медиа";default:return "";}}
    private final Object cacheLock=new Object();
    private final String[] cacheSource=new String[3];
    private final JSONObject[] cacheParsed=new JSONObject[3];
    private static final JSONObject EMPTY_PROVIDER=new JSONObject();
    private JSONObject cached(String id) {
        final int index="weather".equals(id)?0:"rates".equals(id)?1:"news".equals(id)?2:-1;
        if(index<0)return EMPTY_PROVIDER;
        String raw;try{raw=prefs.getString("data_"+id,"{}");}catch(RuntimeException invalid){raw="{}";}
        if(raw==null)raw="{}";
        synchronized(cacheLock){
            if(cacheParsed[index]!=null&&raw.equals(cacheSource[index]))return cacheParsed[index];
            JSONObject parsed;try{parsed=new JSONObject(raw);}catch(Exception invalid){parsed=new JSONObject();}
            cacheSource[index]=raw;cacheParsed[index]=parsed;return parsed;
        }
    }
    private String status(String id,JSONObject d,long ttl) {
        return d.optLong("received",0)==0 ? (isRunning(id)?"Загрузка…":"Нет данных")
            : (prefs.getBoolean("error_"+id,false)||DashboardPolicy.stale(System.currentTimeMillis(),d.optLong("received"),ttl)) ? "Из кэша" : "";
    }
    private String detailStatus(String id,JSONObject d,long ttl){String value=status(id,d,ttl);return value.isEmpty()?"Получено":value;}
    private boolean isRunning(String id){synchronized(this){return running[id.equals("weather")?0:id.equals("rates")?1:2];}}
    private String time(long millis){return millis>0?new SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(millis)):"—";}
    Card[] cards(){
        boolean visualPreview=host.appearancePreviewActive();
        if(!visualPreview){refresh(false);configureMedia();spotify.enabled(enabled("spotify"));}
        ArrayList<Card> rows=new ArrayList<>();
        for(String id:visibleIds()){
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
                case "spotify":
                    if(visualPreview){rows.add(new Card(id,label(id),"Spotify","После применения","Предпросмотр"));break;}
                    SpotifySessions.Snapshot now=spotifySnapshot();
                    rows.add(new Card(id,label(id),now.status.equals("ready")?(now.title.isEmpty()?"Трек не указан":now.title):spotifyStatus(now.status),now.status.equals("ready")?(now.artist.isEmpty()?playback(now.state):now.artist):now.status.equals("not_installed")?"Установите приложение":"Открыть Spotify",now.status.equals("ready")?playback(now.state):""));break;
                case "media":
                    if(visualPreview){rows.add(new Card(id,label(id),"YouTube и LAMPA","После применения","Предпросмотр"));break;}
                    rows.add(new Card(id,label(id),media.firstTitle(),media.summary(),""));break;
                case "vpn":
                    rows.add(new Card(id,label(id),host.quickControls().vpnStatus(),host.quickControls().vpnActionLabel(),""));break;
                case "news":
                    JSONArray news=d.optJSONArray("items");JSONObject item=news!=null&&news.length()>0?news.optJSONObject(0):null;
                    rows.add(new Card(id,label(id),item!=null?DashboardPolicy.limit(item.optString("title"),120):"—","Хабр · последние новости",status(id,d,6*60*MINUTE)));break;
            }
        }
        return rows.toArray(new Card[0]);
    }
    void refresh(boolean forced) {refreshOne("weather",forced);refreshOne("rates",forced);refreshOne("news",forced);}
    private void refreshOne(String id,boolean forced) {
        if(host.appearancePreviewActive()||closed||(!enabled(id)&&!(id.equals("weather")&&centerWeatherActive())&&!forced))return;
        int n=id.equals("weather")?0:id.equals("rates")?1:2;
        long now=System.currentTimeMillis();
        synchronized(this){
            if(closed)return;
            long interval=n==0?15*MINUTE:n==1?30*MINUTE:20*MINUTE;
            // Avoid touching/parsing provider payloads while the existing
            // request or refresh throttle already settles eligibility.
            if(running[n] || now-lastAttempt[n]<(forced?15_000:interval))return;
            JSONObject previous=cached(id);
            if(!forced && !DashboardPolicy.stale(now,previous.optLong("received"),interval))return;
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
        rows.add(row("Живой предпросмотр",host.appearancePreviewActive()?"Не сохранено":"","preview:begin"));
        if(page.equals("widgets")){
            rows.add(row("Положение часов",CLOCK_POS_LABELS[clockPosition()],"widget:clock"));
            rows.add(row("Стиль часов",CLOCK_STYLES[clockStyle()],"widget:clockStyle"));
            rows.add(row("Размер часов",CLOCK_SIZES[clockSize()],"widget:clockSize"));
            rows.add(row("Погода рядом с часами",centerWeather()?"Вкл.":"Выкл.","widget:clockWeather"));
            for(String id:DashboardPolicy.order(order()))rows.add(row(label(id),widgetState(id),"page:widgets-"+id));
            rows.add(row("Порядок карточек",visibleIds().size()+" / 4","page:widgets-order"));
            rows.add(row("Выравнивание виджетов",WIDGET_ALIGNMENT[widgetAlignment()],"widget:align"));
            rows.add(row("Материал виджетов",GLASS_STYLES[widgetGlassStyle()],"widget:glassStyle"));
            rows.add(row("Цвет текста виджетов",WIDGET_INK_MODES[widgetInkMode()],"widget:inkMode"));
            rows.add(row("Дата рядом с часами",showClockDate()?"Вкл.":"Выкл.","widget:clockDate"));
        }else if(page.equals("widgets-order")){
            int index=0;rows.add(row("На главном — первые 4 включённых", "", ""));for(String id:DashboardPolicy.order(order()))rows.add(row(label(id),String.valueOf(++index)+" · "+widgetState(id),"widget:move:"+id));
        }else{
            String id=page.substring("widgets-".length());if(!DashboardPolicy.IDS.contains(id))return new DeviceSettings.Row[]{row("Недоступно","","")};
            if(id.equals("vpn")){
                rows.add(row("Размещение",VPN_PLACEMENTS[vpnPlacement()],"widget:vpnPlacement"));
                rows.add(row("Размер карточки",DashboardPolicy.widgetSizeLabel(cardSize(id)),"widget:size:"+id));
                rows.add(row("Состояние",host.quickControls().vpnStatus(),""));
                rows.add(row("Открыть приложение VPN",host.quickControls().vpnClientName(),"vpn:app"));
                rows.add(row("Выбрать VPN-клиент","","page:vpn-clients"));
                if(vpnPlacement()==2&&!visibleIds().contains(id))rows.add(row("Порядок карточек","Вне первых 4","page:widgets-order"));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            rows.add(row(id.equals("weather")?"Отдельная карточка":"На главном экране",widgetState(id),"widget:show:"+id));
            rows.add(row("Размер карточки",DashboardPolicy.widgetSizeLabel(cardSize(id)),"widget:size:"+id));
            if(enabled(id)&&!visibleIds().contains(id)&&!(id.equals("weather")&&centerWeatherActive())) rows.add(row("Порядок карточек","Вне первых 4","page:widgets-order"));
            if(id.equals("weather")&&centerWeatherActive())rows.add(row("Сейчас погода","У часов",""));
            if(id.equals("spotify")){
                if(host.appearancePreviewActive())return rows.toArray(new DeviceSettings.Row[0]);
                SpotifySessions.Snapshot now=spotifySnapshot();
                rows.add(row("Доступ к активной медиасессии",now.status.equals("permission_required")?"Нужен доступ":now.status.equals("ready")?"Есть":"",enabled(id)&&!now.status.equals("not_installed")?"widget:spotify:permission":""));
                rows.add(row("Уведомления не читаются и не сохраняются","", ""));
                if(now.status.equals("ready")){
                    rows.add(row(now.title.isEmpty()?"Трек не указан":now.title,now.artist,""));
                    rows.add(row("Состояние",playback(now.state),""));
                    rows.add(row("Предыдущий",now.canPrevious?"":"Недоступно",now.canPrevious?"widget:spotify:previous":""));
                    rows.add(row(now.state.equals("playing")?"Пауза":"Воспроизвести",now.canPlayPause?"":"Недоступно",now.canPlayPause?"widget:spotify:toggle":""));
                    rows.add(row("Следующий",now.canNext?"":"Недоступно",now.canNext?"widget:spotify:next":""));
                } else rows.add(row("Состояние",spotifyStatus(now.status),""));
                rows.add(row("Открыть Spotify","",enabled(id)&&!now.status.equals("not_installed")?"widget:spotify:open":""));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            if(id.equals("media")){
                if(host.appearancePreviewActive())return rows.toArray(new DeviceSettings.Row[0]);
                configureMedia();
                java.util.Collections.addAll(rows,media.rows(mediaConsent()));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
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
        if(host.appearancePreviewActive()&&!PreviewValues.actionAllowed(action))return false;
        if(action.startsWith("widget:spotify:")){
            spotify.enabled(enabled("spotify"));String result=spotify.action(action.substring(15));
            return result.equals("sent")||result.equals("ready");
        }
        if(action.equals("widget:mediaConsent")){
            if(!enabled("media")&&!mediaConsent())return false;
            prefs.edit().putBoolean("media_consent",!mediaConsent()).apply();configureMedia();
            if(mediaConsent()&&host.checkSelfPermission(MediaShelf.PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED)media.apply("permission");
            else if(mediaConsent())media.refresh(true);
            return true;
        }
        if(action.equals("widget:mediaPermission")){configureMedia();return media.apply("permission");}
        if(action.equals("widget:mediaRefresh")){configureMedia();return media.apply("refresh");}
        if(action.startsWith("widget:mediaOpen:")){configureMedia();return media.apply("open:"+action.substring(17));}
        if(action.startsWith("widget:mediaCard:")){configureMedia();return media.apply("card:"+action.substring(17));}
        if(action.equals("widget:vpnPlacement")){host.appearance().put(true,"vpn_placement",DashboardPolicy.nextVpnPlacement(vpnPlacement(),direction));return true;}
        if(action.equals("widget:clock"))return changeClockPosition(direction);
        if(action.equals("widget:align")){host.appearance().put(true,"widget_alignment",DashboardPolicy.nextAlignment(widgetAlignment(),direction));return true;}
        if(action.equals("widget:glassStyle")){host.appearance().put(true,"widget_glass_style",DashboardPolicy.nextGlassStyle(widgetGlassStyle(),direction));return true;}
        if(action.startsWith("widget:size:")){String id=action.substring(12);if(!DashboardPolicy.canSize(id))return false;host.appearance().put(true,"widget_size_"+id,DashboardPolicy.nextWidgetSize(cardSize(id),direction));return true;}
        if(action.equals("widget:clockStyle")){host.appearance().put(true,"clock_style",DashboardPolicy.nextClockStyle(clockStyle(),direction));return true;}
        if(action.equals("widget:inkMode")){host.appearance().put(true,"widget_ink_mode",DashboardPolicy.nextWidgetInkMode(widgetInkMode(),direction));return true;}
        if(action.equals("widget:clockSize")){host.appearance().put(true,"clock_size",DashboardPolicy.nextClockSize(clockSize(),direction));return true;}
        if(action.equals("widget:clockDate")){host.appearance().put(true,"show_clock_date",!showClockDate());return true;}
        if(action.equals("widget:clockWeather")){host.appearance().put(true,"center_weather",!centerWeather());if(!host.appearancePreviewActive())refresh(false);return true;}
        if(action.equals("widget:notePreview")){host.appearance().put(true,"note_preview",!notePreview());return true;}
        if(action.startsWith("widget:show:")){String id=action.substring(12);if(!DashboardPolicy.IDS.contains(id)||id.equals("vpn"))return false;host.appearance().put(true,"show_"+id,!enabled(id));if(!host.appearancePreviewActive()){spotify.enabled(enabled("spotify"));configureMedia();}return true;}
        if(action.startsWith("widget:move:")){String id=action.substring(12);if(!DashboardPolicy.IDS.contains(id)||direction==0)return false;host.appearance().put(true,"order",DashboardPolicy.move(order(),id,direction));return true;}
        if(action.startsWith("widget:refresh:")){String id=action.substring(15);if(!java.util.Arrays.asList("weather","rates","news").contains(id))return false;refreshOne(id,true);return true;}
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
    synchronized void close(){closed=true;spotify.enabled(false);spotify.foreground(false);media.close();worker.shutdownNow();}
}
