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
import java.time.LocalDate;
import java.time.ZoneOffset;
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
    private static final String[] NEWS=DashboardPolicy.NEWS_FEEDS;
    private static final String[] SOURCES=DashboardPolicy.NEWS_SOURCES;
    private int source(){return DashboardPolicy.newsSource(prefs.getInt("news_source",0));}
    private synchronized boolean changeSource(int direction){
        if(host.appearancePreviewActive())return false;
        int old=source(),next=DashboardPolicy.nextNewsSource(old,direction);
        // Preserve the last bounded cache of each feed, never show old-feed
        // headlines or artwork under the newly selected source.
        String previous=prefs.getString("data_news","{}");
        boolean error=prefs.getBoolean("error_news",false);
        SharedPreferences.Editor edit=prefs.edit().putInt("news_source",next)
            .putString("data_news_"+old,previous).putBoolean("error_news_"+old,error);
        edit.putString("data_news",prefs.getString("data_news_"+next,"{}"))
            .putBoolean("error_news",prefs.getBoolean("error_news_"+next,false)).apply();
        newsGeneration++;
        newsArt=null;
        artAttemptKey="";
        lastAttempt[2]=0;
        refreshOne("news",true);
        return true;
    }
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
    // One small decoded preview in memory, separate from the provider worker
    // so a slow image never blocks weather, exchange rates or the RSS list.
    private final ExecutorService newsImages=Executors.newSingleThreadExecutor();
    private static final int NEWS_ART_W=192,NEWS_ART_H=108,NEWS_ART_MAGIC=0x55564e31;
    private long newsGeneration;
    private String artAttemptKey="";
    private long artAttemptAt;
    private boolean artRunning;
    private static final class NewsArt {
        final String key; final int[] pixels;
        NewsArt(String key,int[] pixels){this.key=key;this.pixels=pixels;}
    }
    private volatile NewsArt newsArt;
    private volatile boolean closed;
    // Java field names are JNI contract. No mutable user/provider object reaches Slint.
    static final class Card {
        final String id,title,value,detail,status,lines,compactLines;
        String adaptiveHourly="",hourlyTimeline="",adaptiveWeekly="",adaptiveRates="",rateTrend="",weatherPlace="",weatherFeels="",calendarWeek="";
        float playbackFraction=-1;
        String nextTrack="";
        int[] providerArt;
        int providerKey;
        final int format,noteAlign,noteSize,lineCount,controls,weatherMark;
        Card(String id,String title,String value,String detail,String status) {
            this(id,title,value,detail,status,"",0,0,0);
        }
        Card(String id,String title,String value,String detail,String status,String lines,int format,int noteAlign,int noteSize) {
            this(id,title,value,detail,status,lines,format,noteAlign,noteSize,0);
        }
        Card(String id,String title,String value,String detail,String status,String lines,int format,int noteAlign,int noteSize,int controls) {
            this(id,title,value,detail,status,lines,format,noteAlign,noteSize,controls,0);
        }
        Card(String id,String title,String value,String detail,String status,String lines,int format,int noteAlign,int noteSize,int controls,int weatherMark) {
            this.id=id;this.title=title;this.value=value;this.detail=detail;this.status=status;
            this.weatherMark=weatherMark;
            this.controls=controls;
            this.lines=DashboardPolicy.limit(lines,1000);
            this.format=format;this.noteAlign=noteAlign;this.noteSize=noteSize;
            this.lineCount=this.lines.isEmpty()?0:this.lines.split("\n",-1).length;
            String compact="rates".equals(id)&&format==0
                ? (this.lines.isEmpty()?value:value+"\n"+this.lines) : this.lines;
            int firstBreak=compact.indexOf('\n');
            int secondBreak=firstBreak<0?-1:compact.indexOf('\n',firstBreak+1);
            this.compactLines=secondBreak<0?compact:compact.substring(0,secondBreak);
        }
    }
    DashboardWidgets(LauncherActivity host) {
        this.host=host;
        prefs=host.getSharedPreferences("unvrsl_dashboard_v1",0);
        launcherPrefs=host.getSharedPreferences("unvrsl_altvos_v040",0);
        spotify=new SpotifySessions(host);media=new MediaShelfPanel(host);
    }
    void previewStarted(){spotify.enabled(false);media.configure(false,false,false,false,0);}
    void foreground(boolean active){foreground=active;spotify.foreground(active);configureMedia();}
    private boolean mediaConsent(){return prefs.getBoolean("media_consent",false);}
    private boolean mediaDesktop(){return host.desktop!=null&&host.desktop.current()==4;}
    static final List<String> PROVIDER_IDS=java.util.Arrays.asList("youtube","lampa","vkvideo","rutube");
    private int providerMask(){
        int mask=0;
        for(String id:visibleIds()){
            int p=PROVIDER_IDS.indexOf(id);
            if(p>=0)mask|=1<<p;
        }
        return mask;
    }
    private boolean mediaVisible(){return enabled("media")||mediaDesktop()||providerMask()!=0;}
    boolean openProviderWidget(String id){
        int p=PROVIDER_IDS.indexOf(id);
        if(p<0||host.appearancePreviewActive()||!foreground||!visibleIds().contains(id))return false;
        configureMedia();
        return media.openProvider(p);
    }
    private void configureMedia(){boolean active=foreground&&!host.appearancePreviewActive();int mask=active&&!mediaDesktop()?providerMask():0;
        media.configure(active&&(mask!=0||enabled("media")||mediaDesktop()),mediaConsent(),active,mediaDesktop()&&active,mask);}
    boolean openMediaWidget(){if(host.appearancePreviewActive()||!foreground||!visibleIds().contains("media"))return false;configureMedia();return media.openSelectedWidget();}
    String mediaWidgetArtKey(){if(host.appearancePreviewActive()||!foreground||!visibleIds().contains("media"))return "";configureMedia();return media.widgetArtKey();}
    int[] mediaWidgetArtPixels(){if(host.appearancePreviewActive()||!foreground||!visibleIds().contains("media"))return null;return media.widgetArtPixels();}
    boolean scrollMedia(int provider,int step){configureMedia();return media.scroll(provider,step);}
    int mediaDesktopRevision(){configureMedia();return media.desktopRevision();}
    MediaShelfPanel.DesktopEntry[] mediaDesktopRows(){configureMedia();return media.desktopRows();}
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
    private JSONObject firstNews(){
        JSONArray rows=cached("news").optJSONArray("items");
        return rows==null?null:rows.optJSONObject(0);
    }
    private static String newsKey(int feed,JSONObject item){
        if(item==null)return "";
        String link=item.optString("link"),image=DashboardPolicy.newsImage(item.optString("image"),feed);
        return image.isEmpty()||!DashboardPolicy.allowedNewsLink(link,feed)?"":feed+"|"+link+"|"+image;
    }
    private String visibleNewsKey(){
        if(host.appearancePreviewActive()||!foreground||!visibleIds().contains("news"))return "";
        return newsKey(source(),firstNews());
    }
    String newsArtKey(){
        NewsArt art=newsArt;
        return art!=null&&art.key.equals(visibleNewsKey())?art.key:"";
    }
    int[] newsArtPixels(String key){
        NewsArt art=newsArt;
        return art!=null&&art.key.equals(key)&&key.equals(visibleNewsKey())?art.pixels:null;
    }
    private synchronized void ensureNewsArt(int feed,JSONObject item){
        if(closed||!foreground||host.appearancePreviewActive()||feed!=source())return;
        String key=newsKey(feed,item);
        if(key.isEmpty()){newsArt=null;return;}
        if(newsArt!=null&&newsArt.key.equals(key))return;
        newsArt=null;
        long now=System.currentTimeMillis();
        if(artRunning||key.equals(artAttemptKey)&&now-artAttemptAt<20*MINUTE)return;
        artAttemptKey=key;artAttemptAt=now;artRunning=true;
        long generation=newsGeneration;
        String address=DashboardPolicy.newsImage(item.optString("image"),feed);
        newsImages.execute(()->{
            try{
                int[] cachedPixels=readStoredNewsArt(key);
                int[] pixels=cachedPixels!=null?cachedPixels:readNewsArt(address,feed);
                boolean accepted;
                synchronized(DashboardWidgets.this){
                    accepted=!closed&&feed==source()&&generation==newsGeneration
                            &&key.equals(newsKey(feed,firstNews()));
                    if(accepted)newsArt=new NewsArt(key,pixels);
                }
                // Cache only the exact displayed article in private storage.
                // One atomic file (~82 KiB), no accumulating pictures/history,
                // read/written only by the background artwork worker.
                if(accepted&&cachedPixels==null)storeNewsArt(key,pixels);
            }catch(Exception|OutOfMemoryError unavailable){/* keep authentic text-only card */}
            finally{synchronized(DashboardWidgets.this){artRunning=false;}}
        });
    }
    private android.util.AtomicFile newsArtFile(){
        return new android.util.AtomicFile(new java.io.File(host.getFilesDir(),"news-preview-v1.bin"));
    }
    private int[] readStoredNewsArt(String key){
        try(java.io.DataInputStream in=new java.io.DataInputStream(newsArtFile().openRead())){
            if(in.readInt()!=NEWS_ART_MAGIC||!key.equals(in.readUTF()))return null;
            int[] out=new int[NEWS_ART_W*NEWS_ART_H];
            for(int i=0;i<out.length;i++)out[i]=in.readInt();
            return in.read()==-1?out:null;
        }catch(IOException|RuntimeException invalid){return null;}
    }
    private void storeNewsArt(String key,int[] pixels){
        if(pixels.length!=NEWS_ART_W*NEWS_ART_H)return;
        android.util.AtomicFile file=newsArtFile();
        java.io.FileOutputStream raw=null;
        try{
            raw=file.startWrite();
            java.io.DataOutputStream out=new java.io.DataOutputStream(new java.io.BufferedOutputStream(raw));
            out.writeInt(NEWS_ART_MAGIC);out.writeUTF(key);
            for(int pixel:pixels)out.writeInt(pixel);
            out.flush();file.finishWrite(raw);
        }catch(IOException|RuntimeException failed){if(raw!=null)file.failWrite(raw);}
    }
    private static int[] readNewsArt(String address,int feed)throws Exception{
        String trusted=DashboardPolicy.newsImage(address,feed);
        if(trusted.isEmpty())throw new IOException("Untrusted news artwork");
        byte[] bytes=read(trusted,new URL(trusted).getHost(),1024*1024,true);
        android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        if(options.outWidth<48||options.outHeight<32||options.outWidth>8192||options.outHeight>8192)
            throw new IOException("Invalid artwork dimensions");
        options.inJustDecodeBounds=false;
        options.inPreferredConfig=android.graphics.Bitmap.Config.ARGB_8888;
        options.inSampleSize=1;
        while(options.outWidth/options.inSampleSize>512||options.outHeight/options.inSampleSize>512)
            options.inSampleSize*=2;
        android.graphics.Bitmap b=null,scaled=null;
        try{
            b=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            if(b==null||b.getWidth()<1||b.getHeight()<1)throw new IOException("Invalid artwork");
            // Crop to the real article image, never generate substitute artwork.
            int w=b.getWidth(),h=b.getHeight();
            int cw=Math.min(w,Math.max(1,h*NEWS_ART_W/NEWS_ART_H));
            int ch=Math.min(h,Math.max(1,w*NEWS_ART_H/NEWS_ART_W));
            scaled=android.graphics.Bitmap.createBitmap(NEWS_ART_W,NEWS_ART_H,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(scaled);
            canvas.drawColor(android.graphics.Color.BLACK);
            canvas.drawBitmap(b,new android.graphics.Rect((w-cw)/2,(h-ch)/2,(w-cw)/2+cw,(h-ch)/2+ch),
                new android.graphics.Rect(0,0,NEWS_ART_W,NEWS_ART_H),new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            int[] out=new int[NEWS_ART_W*NEWS_ART_H];
            scaled.getPixels(out,0,NEWS_ART_W,0,0,NEWS_ART_W,NEWS_ART_H);
            return out;
        }finally{if(scaled!=null)scaled.recycle();if(b!=null)b.recycle();}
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
    private static final String[] MATERIALS={"Классическое","Матовое","Графит","Кристалл"};
    int glassMaterial(){return Math.floorMod(host.appearance().integer(true,"glass_material",0),MATERIALS.length);}
    int widgetGlassStyle(){return DashboardPolicy.glassStyle(host.appearance().integer(true,"widget_glass_style",0));}
    int cardSize(String id){
        if(!DashboardPolicy.canSize(id))return 0;
        int legacy=DashboardPolicy.canWide(id)&&host.appearance().bool(true,"wide_"+id,false)?1:0;
        return DashboardPolicy.widgetSize(host.appearance().integer(true,"widget_size_"+id,legacy));
    }
    int sizeCode(){return sizeCode(visibleIds());}
    private int sizeCode(List<String> visible){
        int code=0;
        for(int index=0;index<visible.size();index++){
            code|=cardSize(visible.get(index))<<(2*index);
        }
        return code;
    }
    int gridPreset(){return DashboardGrid.preset(host.appearance().integer(true,"grid_preset",0));}
    boolean gridActive(){return gridPreset()!=0;}
    String gridCells(){return host.appearance().string(true,"grid_cells","");}
    String gridPresetLabel(){return DashboardGrid.PRESETS[gridPreset()];}
    int gridCell(String id){
        java.util.Map<String,Integer> cells=DashboardGrid.resolve(visibleIds(),gridCells());
        return cells==null||!cells.containsKey(id)?0:cells.get(id);
    }
    // Guarded by the appearance lock. Match the effective preview values as well
    // as saved preferences so resize, cancellation and reordering update at once.
    private String packedGridSpec;
    private List<String> packedGridIds;
    private int[] packedGridSlots;
    private static final int[] EMPTY_GRID_SLOTS=new int[5];

    private int[] packedGrid(List<String> visible,String spec){
        if(packedGridSlots==null||!spec.equals(packedGridSpec)||!visible.equals(packedGridIds)){
            packedGridSlots=DashboardGrid.packed(visible,spec);
            packedGridIds=new ArrayList<>(visible);
            packedGridSpec=spec;
        }
        return packedGridSlots;
    }

    int[] appearanceSnapshot(){
        // Preserve the first eight fields exactly. Extra fields are only a
        // typed geometry model, independent of provider/thread lifetimes.
        synchronized(host.appearance()){
            int minutes=0;
            int style=clockStyle();
            if(style==9){
                java.util.Calendar now=java.util.Calendar.getInstance();
                minutes=60*now.get(java.util.Calendar.HOUR)+now.get(java.util.Calendar.MINUTE);
            }
            int preset=gridPreset();
            List<String> visible=visibleIds();
            int[] slots=preset==0?EMPTY_GRID_SLOTS:packedGrid(visible,gridCells());
            return new int[]{widgetInkMode(),vpnPlacement(),clockSize(),style,clockPosition(),widgetAlignment(),widgetGlassStyle(),sizeCode(visible),
                preset,slots[0],slots[1],slots[2],slots[3],minutes,host.desks.saver(),host.desks.delay(),host.desktop.current(),host.desktop.titleEnabled()?1:0,slots[4],host.desktop.pageDirection(),glassMaterial()};
        }
    }
    // Keep the user's classic layout and custom grid independently.
    // Switching templates previews only a staged overlay; returning to
    // Classic restores the exact former flags/order/clock, not a factory reset.
    /** Visual-only saved layouts: never store source photos, note bodies,
     * installed-app lists or provider/account data. */
    private static final String[] COPY_MOTION_KEYS={MotionPolicy.SIZE,MotionPolicy.GAP,MotionPolicy.OFFSET,
        MotionPolicy.ICONS,MotionPolicy.LABELS,MotionPolicy.ZOOM,MotionPolicy.MODE,MotionPolicy.QUALITY,
        MotionPolicy.AVATAR,MotionPolicy.SHAPE};
    private static final String[] COPY_FLAGS={"glass","zoom","shelf","youtube"};
    String layoutSnapshot(){
        AppearancePreview stage=host.appearance();
        try{
            JSONObject out=new JSONObject();
            for(String key:COPY_MOTION_KEYS)
                out.put(key,MotionPolicy.value(key,stage.integer(false,key,MotionPolicy.defaultValue(key))));
            for(String key:COPY_FLAGS)out.put(key,stage.bool(false,key,true));
            out.put("preset",gridPreset()).put("widget_alignment",widgetAlignment());
            out.put("desktop_layout",host.desktop.current()).put("desktop_dock_title",host.desktop.titleEnabled());
            out.put("glass_material",glassMaterial());
            out.put("dim",stage.integer(false,"dim",0)).put("note_preview",notePreview());
            for(String id:DashboardPolicy.IDS)if(DashboardPolicy.canSize(id))out.put("widget_size_"+id,cardSize(id));
            for(String key:DashboardContent.VISUAL_KEYS){
                if(key.equals("rates_selection"))out.put(key,String.join(",",ratesSelection()));
                else out.put(key,contentChoice(key,DashboardContent.formatCount(key)));
            }
            out.put("widget_glass_style",widgetGlassStyle()).put("widget_ink_mode",widgetInkMode());
            out.put("clock",stage.bool(false,"clock",true));
            out.put("center_clock",centerClock());
            out.put("clock_position",stage.integer(true,"clock_position",-1));
            out.put("clock_style",clockStyle()).put("clock_size",clockSize());
            out.put("center_weather",centerWeather()).put("show_clock_date",showClockDate());
            out.put("order",String.join(",",DashboardPolicy.order(order())));
            out.put("vpn_placement",vpnPlacement()).put("grid_cells",DashboardGrid.encode(DashboardGrid.parse(gridCells())));
            for(String id:DashboardPolicy.IDS)if(!id.equals("vpn"))out.put("show_"+id,enabled(id));
            return out.toString();
        }catch(Exception invalid){return "";}
    }
    private boolean restoreLayoutSnapshot(String raw){
        if(raw==null||raw.isEmpty()||raw.length()>2048)return false;
        try{
            JSONObject o=new JSONObject(raw);AppearancePreview stage=host.appearance();
            if(!o.has("clock")||!o.has("order"))return false;
            if(o.has("desktop_layout"))stage.put(true,"desktop_layout",DesktopLayouts.validMode(o.optInt("desktop_layout")));
            if(o.has("desktop_dock_title"))stage.put(true,"desktop_dock_title",o.optBoolean("desktop_dock_title"));
            if(o.has("glass_material"))stage.put(true,"glass_material",Math.max(0,Math.min(MATERIALS.length-1,o.optInt("glass_material"))));
            for(String key:COPY_FLAGS)if(o.has(key))stage.put(false,key,o.optBoolean(key,true));
            if(o.has("dim"))stage.put(false,"dim",Math.max(0,Math.min(5,o.optInt("dim"))));
            if(o.has("note_preview"))stage.put(true,"note_preview",o.optBoolean("note_preview"));
            for(String key:COPY_MOTION_KEYS)
                if(o.has(key))stage.put(false,key,MotionPolicy.value(key,o.optInt(key,MotionPolicy.defaultValue(key))));
            if(o.has("widget_alignment"))stage.put(true,"widget_alignment",DashboardPolicy.alignment(o.optInt("widget_alignment")));
            for(String id:DashboardPolicy.IDS)if(DashboardPolicy.canSize(id)&&o.has("widget_size_"+id))
                stage.put(true,"widget_size_"+id,DashboardPolicy.widgetSize(o.optInt("widget_size_"+id)));
            for(String key:DashboardContent.VISUAL_KEYS)if(o.has(key)){
                if(key.equals("rates_selection"))stage.put(true,key,String.join(",",DashboardContent.selection(o.optString(key))));
                else stage.put(true,key,DashboardContent.choice(o.optInt(key),DashboardContent.formatCount(key)));
            }
            if(o.has("widget_glass_style"))stage.put(true,"widget_glass_style",DashboardPolicy.glassStyle(o.optInt("widget_glass_style")));
            if(o.has("widget_ink_mode"))stage.put(true,"widget_ink_mode",DashboardPolicy.widgetInkMode(o.optInt("widget_ink_mode")));
            stage.put(false,"clock",o.optBoolean("clock",true));
            stage.put(true,"center_clock",o.optBoolean("center_clock",true));
            int position=o.optInt("clock_position",-1);
            stage.put(true,"clock_position",position>=-1&&position<=10?position:-1);
            stage.put(true,"clock_style",DashboardPolicy.clockStyle(o.optInt("clock_style",0)));
            stage.put(true,"clock_size",DashboardPolicy.clockSize(o.optInt("clock_size",2)));
            stage.put(true,"center_weather",o.optBoolean("center_weather",true));
            stage.put(true,"show_clock_date",o.optBoolean("show_clock_date",true));
            stage.put(true,"order",String.join(",",DashboardPolicy.order(o.optString("order",""))));
            stage.put(true,"vpn_placement",DashboardPolicy.vpnPlacement(o.optInt("vpn_placement",0)));
            stage.put(true,"grid_cells",DashboardGrid.encode(DashboardGrid.parse(o.optString("grid_cells",""))));
            for(String id:DashboardPolicy.IDS)if(!id.equals("vpn"))stage.put(true,"show_"+id,o.optBoolean("show_"+id,DashboardPolicy.defaultEnabled(id)));
            return true;
        }catch(Exception malformed){return false;}
    }
    // Called with the appearance transaction locked. Only visual geometry
    // and localized labels cross the network, never widget payloads.
    String phoneLayout(long revision){
        List<String> ids=visibleIds();
        java.util.Map<String,Integer> cells=DashboardGrid.resolve(ids,gridCells());
        StringBuilder out=new StringBuilder().append(revision).append(',').append(gridPreset())
            .append(',').append(clockPosition()).append(',').append(clockSize());
        int saved=0;
        for(int i=1;i<=3;i++)if(!host.appearance().string(true,"grid_slot_"+i,"").isEmpty())saved|=1<<(i-1);
        out.append(',').append(saved).append(',').append(host.desks.selected());
        for(String id:ids)out.append("\n").append(id).append(',').append(cells.get(id)).append(',').append(label(id));
        for(String id:DashboardPolicy.IDS){
            boolean inline=id.equals("weather")&&centerWeatherActive();
            out.append("\n+").append(id).append(',').append(inline?2:enabled(id)?1:0).append(',').append(label(id));
        }
        appendOptions(out,"weatherFormat",DashboardContent.WEATHER_FORMATS,contentChoice("weather_format",DashboardContent.WEATHER_FORMATS.length));
        out.append("\n@symbols,").append(String.join(" ",ratesSelection())).append(',').append(String.join(" ",DashboardContent.SYMBOLS));
        appendOptions(out,"ratesFormat",DashboardContent.RATES_FORMATS,contentChoice("rates_format",DashboardContent.RATES_FORMATS.length));
        appendOptions(out,"newsFormat",DashboardContent.NEWS_FORMATS,contentChoice("news_format",DashboardContent.NEWS_FORMATS.length));
        appendOptions(out,"noteSize",DashboardContent.NOTE_SIZES,contentChoice("note_size",3));
        appendOptions(out,"noteAlign",DashboardContent.NOTE_ALIGNMENTS,contentChoice("note_align",3));
        appendOptions(out,"glassStyle",GLASS_STYLES,widgetGlassStyle());
        appendOptions(out,"clockStyle",CLOCK_STYLES,clockStyle());
        for(String name:new String[]{"icons","dockSize","dockGap","dockOffset"}){
            String key=MotionPolicy.key("motion:"+name);
            out.append("\n@").append(name).append(',').append(MotionPolicy.label(key,host.settings().motionValue(key)));
        }
        return out.toString();
    }
    private static void appendOptions(StringBuilder out,String name,String[] labels,int index){
        out.append("\n@").append(name).append(',').append(labels[index]);
    }
    boolean editPhoneLayout(String op){
        AppearancePreview stage=host.appearance();
        if(!stage.active())return false;
        if(op.equals("next")||op.equals("previous"))return selectGridPreset(op.equals("next")?1:-1);
        if(op.equals("reset")){host.desks.discard();return stage.reset();}
        if(op.matches("desk:[0-7]"))return host.desks.preview(Integer.parseInt(op.substring(5)));
        if(op.matches("(save|load)Layout:[1-3]"))return layoutSlot("widget:"+op);
        if(op.startsWith("toggle:"))return previewWidgetAction("preview:widgetToggle:"+op.substring(7));
        if(op.matches("rate:[A-Z]{3,4}:[012]")){
            String[] fields=op.split(":");
            return apply("widget:rate:"+fields[1],Integer.parseInt(fields[2])-1);
        }
        if(op.matches("icons|dockSize|dockGap|dockOffset"))return host.settings().apply("motion:"+op,1);
        if(op.matches("weatherFormat|ratesFormat|newsFormat|noteSize|noteAlign|glassStyle|clockStyle"))
            return apply("widget:"+op,1);
        if(op.matches("clock:(?:[0-9]|10):[0-4]")){
            String[] fields=op.split(":");
            int pos=Integer.parseInt(fields[1]);
            stage.put(false,"clock",pos!=2);
            stage.put(true,"center_clock",DashboardPolicy.largeClock(pos));
            stage.put(true,"clock_position",pos);
            stage.put(true,"clock_size",Integer.parseInt(fields[2]));
            return true;
        }
        if(!op.matches("[a-z]{3,8}:[0-9]{1,2}"))return false;
        String[] parts=op.split(":");
        String next=DashboardGrid.moveTo(visibleIds(),gridCells(),parts[0],Integer.parseInt(parts[1]));
        if(next==null)return false;
        if(!gridActive())stage.put(true,"grid_legacy",layoutSnapshot());
        stage.put(true,"grid_cells",next);
        stage.put(true,"grid_preset",5);
        return true;
    }
    private boolean layoutSlot(String action){
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(stage.active())return stageLayoutSlot(stage,action);
            stage.begin();
            try{
                return stageLayoutSlot(stage,action)&&stage.apply();
            }finally{
                if(stage.active())stage.cancel();
            }
        }
    }

    private boolean stageLayoutSlot(AppearancePreview stage,String action){
        String key="grid_slot_"+action.charAt(action.length()-1);
        if(action.startsWith("widget:save")){
            String snapshot=layoutSnapshot();
            if(snapshot.isEmpty())return false;
            try{
                JSONObject saved=new JSONObject(snapshot);
                saved.put("saved_at",System.currentTimeMillis());
                String prior=stage.string(true,key,"");
                if(!prior.isEmpty())try {
                    String name=DashboardGrid.copyName(new JSONObject(prior).optString("name",""));
                    if(!name.isEmpty())saved.put("name",name);
                }catch(org.json.JSONException ignored){}
                stage.put(true,key,saved.toString());
                return true;
            }catch(Exception invalid){return false;}
        }
        String saved=stage.string(true,key,"");
        int preset;
        try{preset=DashboardGrid.preset(new JSONObject(saved).getInt("preset"));}
        catch(Exception invalid){return false;}
        int old=gridPreset();
        String original=layoutSnapshot();
        if(!restoreLayoutSnapshot(saved))return false;
        if(old==0&&preset!=0)stage.put(true,"grid_legacy",original);
        if(old==5)stage.put(true,"grid_custom",original);
        stage.put(true,"grid_preset",preset);
        return true;
    }
    boolean restoreScene(JSONObject o){
        if(!restoreLayoutSnapshot(o.toString()))return false;
        host.appearance().put(true,"grid_preset",DashboardGrid.preset(o.optInt("preset",0)));
        return true;
    }
    private boolean restoreTemplateSnapshot(String raw){
        if(raw==null||raw.isEmpty()||raw.length()>2048)return false;
        try{return restoreLayoutSnapshot(DesktopLayouts.desktopOnly(new JSONObject(raw)).toString());}
        catch(Exception malformed){return false;}
    }
    private boolean selectGridPreset(int direction){
        return useTemplate(DashboardGrid.nextPreset(gridPreset(),direction));
    }
    boolean useTemplate(int next){
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!stage.active())return false;
            int current=gridPreset();
            if(current==0)stage.put(true,"grid_legacy",layoutSnapshot());
            if(current==5)stage.put(true,"grid_custom",layoutSnapshot());
            stage.put(true,"grid_preset",next);
            if(next==0){
                int oldMode=host.desktop.current();
                restoreTemplateSnapshot(stage.string(true,"grid_legacy",""));
                stage.put(true,"desktop_layout",oldMode);return true;
            }
            if(next==5){
                int mode=host.desktop.current();
                if(!restoreTemplateSnapshot(stage.string(true,"grid_custom","")))
                    restoreTemplateSnapshot(stage.string(true,"grid_legacy",""));
                stage.put(true,"desktop_layout",mode);
                return true;
            }
            String selected=next==2?"weather,rates,news":next==3?"media,spotify,news":"";
            // Templates explicitly change the visible Home selection; note
            // text, media consent and real provider cache are never touched.
            for(String id:DashboardPolicy.IDS){
                if(id.equals("vpn"))continue;
                stage.put(true,"show_"+id,java.util.Arrays.asList(selected.split(",")).contains(id));
            }
            if(vpnPlacement()==2)stage.put(true,"vpn_placement",0);
            stage.put(true,"order",String.join(",",DashboardPolicy.order(selected)));
            stage.put(true,"center_weather",false);
            stage.put(true,"grid_cells",DashboardGrid.presetCells(next));
            int position=next==4?7:next==1?0:8;
            stage.put(false,"clock",true);
            stage.put(true,"center_clock",DashboardPolicy.largeClock(position));
            stage.put(true,"clock_position",position);
            return true;
        }
    }
    private boolean editGrid(String action,int direction){
        String[] parts=action.split(":",-1);
        if(parts.length!=3||!DashboardPolicy.IDS.contains(parts[2]))return false;
        String axis=parts[1].equals("gridX")?"x":parts[1].equals("gridY")?"y":parts[1].equals("gridSize")?"size":"";
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!gridActive())return false;
            String next=DashboardGrid.edit(visibleIds(),gridCells(),parts[2],axis,direction);
            if(next==null)return false;
            stage.put(true,"grid_cells",next);stage.put(true,"grid_preset",5);
            return true;
        }
    }
    private void gridRows(ArrayList<DeviceSettings.Row> rows,String id){
        if(!gridActive())return;
        if(!visibleIds().contains(id)){
            rows.add(row("Размер и положение в сетке","Сначала покажите карточку",""));return;
        }
        int cell=gridCell(id);
        rows.add(row("Размер в сетке",DashboardGrid.label(cell),"widget:gridSize:"+id));
        rows.add(row("Столбец",(DashboardGrid.x(cell)+1)+" / 4","widget:gridX:"+id));
        rows.add(row("Ряд",(DashboardGrid.y(cell)+1)+" / 2","widget:gridY:"+id));
    }
    private static String slotName(String raw,int slot){
        try{
            String name=DashboardGrid.copyName(new JSONObject(raw).optString("name",""));
            if(!name.isEmpty())return name;
        }catch(org.json.JSONException ignored){}
        return "Копия "+slot;
    }
    /** Rename an existing snapshot without applying or modifying its visual state. */
    private boolean renameSlot(int slot){
        AppearancePreview stage=host.appearance();
        final String key="grid_slot_"+slot;
        final String raw=stage.string(true,key,"");
        if(stage.active()||raw.isEmpty())return false;
        host.runOnUiThread(()->{
            if(host.isFinishing()||host.isDestroyed())return;
            android.widget.EditText name=new android.widget.EditText(host);
            name.setSingleLine(true);
            name.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
            name.setText(slotName(raw,slot));
            name.selectAll();
            android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(host)
                .setTitle("Название макета").setView(name)
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Сохранить",(d,w)->{
                    synchronized(stage){
                        if(stage.active()||!raw.equals(stage.string(true,key,"")))return;
                        try{
                            JSONObject copy=new JSONObject(raw);
                            String label=DashboardGrid.copyName(name.getText().toString());
                            if(label.isEmpty())copy.remove("name");else copy.put("name",label);
                            stage.begin();
                            stage.put(true,key,copy.toString());
                            stage.apply();
                        }catch(org.json.JSONException ignored){}
                        finally{if(stage.active())stage.cancel();}
                    }
                }).create();
            dialog.setOnShowListener(d->{
                name.requestFocus();
                name.selectAll();
                if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            });
            dialog.show();
        });
        return true;
    }
    private static String slotSummary(String raw){
        if(raw.isEmpty())return "Пусто";
        try{
            JSONObject copy=new JSONObject(raw);
            String mode=copy.has("desktop_layout")?DesktopLayouts.NAMES[DesktopLayouts.validMode(copy.optInt("desktop_layout"))]:DashboardGrid.PRESETS[DashboardGrid.preset(copy.optInt("preset"))];
            long timestamp=copy.optLong("saved_at",0L);
            return mode+(timestamp>0?" · "+new java.text.SimpleDateFormat("dd.MM HH:mm",java.util.Locale.getDefault()).format(new java.util.Date(timestamp)):"");
        }catch(Exception malformed){return "Повреждённая копия";}
    }
    private static final String[] CLOCK_POS_LABELS={"Центр","Справа вверху","Скрыты","Слева","Справа","Слева вверху","Центр ниже","Во весь экран","Сверху по центру","Слева ниже","Справа ниже"};
    private static final String[] WIDGET_ALIGNMENT={"Слева","По центру","Справа"};
    private static final String[] GLASS_STYLES={"Стандартный","Выразительный","Мягкий"};
    int clockStyle(){return DashboardPolicy.clockStyle(host.appearance().integer(true,"clock_style",0));}
    int widgetInkMode(){return DashboardPolicy.widgetInkMode(host.appearance().integer(true,"widget_ink_mode",0));}
    private static final String[] WIDGET_INK_MODES={"Авто","Белый","Тёмный"};
    int clockSize(){return DashboardPolicy.clockSize(host.appearance().integer(true,"clock_size",2));}
    private static final String[] CLOCK_SIZES={"Очень маленький","Маленький","Средний","Большой","Очень большой"};
    private static final String[] CLOCK_STYLES={"Классический","Тонкий","Жирный","Узкий","Моноширинный","Разреженный","Широкий","Мягкий","Табло","Стрелочные"};
    boolean showClockDate(){return host.appearance().bool(true,"show_clock_date",true);}
    boolean centerWeather(){return host.appearance().bool(true,"center_weather",true);}
    private boolean centerWeatherActive(){if(host.desktop.current()!=0)return centerWeather()&&host.appearance().bool(false,"clock",true);return DashboardPolicy.inlineWeather(host.appearance().bool(false,"clock",true),centerClock(),centerWeather());}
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
    List<String> visibleIds(){
        int mode=host.desktop.current();
        if(mode==1||mode==3)return new ArrayList<>();
        if(mode!=2)return DashboardPolicy.visible(order(),enabledIds(),centerWeatherActive());
        List<String> items=DashboardPolicy.active(order(),enabledIds(),false);
        return new ArrayList<>(items.subList(0,Math.min(gridActive()?5:4,items.size())));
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
            return label(id)+"\n"+state+"\n"+(position<0?"—":(position+1)+" / "+active.size())+"\n"+visible+"\n"+(gridActive()&&visible>=0?DashboardGrid.label(gridCell(id)):DashboardPolicy.widgetSizeLabel(cardSize(id)))+"\n"+(gridActive()&&visible>=0?DashboardGrid.coordinate(gridCell(id)):"—");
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
                if(gridActive())stage.put(true,"grid_preset",5);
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
            if(gridActive())stage.put(true,"grid_preset",5);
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
    static String label(String id){int p=PROVIDER_IDS.indexOf(id);if(p>=0)return MediaShelf.NAMES[p];switch(id){case "notes":return "Заметки";case "weather":return "Погода";case "rates":return "Курсы";case "news":return "Новости";case "vpn":return "VPN";case "spotify":return "Spotify";case "media":return "Медиа";case "calendar":return "Календарь";case "worldclock":return "Часы · карточка";default:return "";}}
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
    private int contentChoice(String key,int count){return DashboardContent.choice(host.appearance().integer(true,key,DashboardContent.defaultFormat(key)),count);}
    private List<String> ratesSelection(){return DashboardContent.selection(host.appearance().string(true,"rates_selection",DashboardContent.DEFAULT_RATES));}
    private String weatherLines(JSONObject d,int format){
        if(!d.has("temperature")||!city().equals(d.optString("query")))return "";
        ArrayList<String> out=new ArrayList<>();
        if(format==1){
            JSONArray rows=d.optJSONArray("hourly");
            if(rows!=null)for(int i=0;i<rows.length()&&i<24;i+=4){JSONObject r=rows.optJSONObject(i);if(r!=null)out.add(r.optString("hour")+"  "+DashboardContent.signTemp(r.optDouble("temperature"))+"  ·  "+DashboardPolicy.weather(r.optInt("code",-1)));}
        }else if(format>=2){
            JSONArray rows=d.optJSONArray("daily");int max=format==2?3:7;
            if(rows!=null)for(int i=0;i<Math.min(max,rows.length());i++){JSONObject r=rows.optJSONObject(i);if(r!=null)out.add(DashboardContent.shortDate(r.optString("day"))+"  "+DashboardContent.signTemp(r.optDouble("min"))+" / "+DashboardContent.signTemp(r.optDouble("max"))+"  ·  "+DashboardPolicy.weather(r.optInt("code",-1)));}
        }else{
            out.add("Ощущается  "+DashboardContent.signTemp(d.optDouble("feels")));
            if(d.has("wind"))out.add("Ветер  "+DashboardPolicy.number(d.optDouble("wind"),1)+" км/ч");
            if(d.has("precip"))out.add("Осадки  "+DashboardPolicy.number(d.optDouble("precip"),1)+" мм");
        }
        if(out.isEmpty()&&format!=0)return "Прогноз пока недоступен";
        return String.join("\n",out);
    }
    private String forecastCells(JSONArray rows,boolean daily,int step,int limit){
        if(rows==null)return "";
        ArrayList<String> out=new ArrayList<>();
        for(int i=0;i<Math.min(rows.length(),daily?7:24)&&out.size()<limit;i+=step){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String cell=DashboardContent.forecastVisual(daily?DashboardContent.shortDate(row.optString("day")):row.optString("hour"),row.optDouble(daily?"min":"temperature"),row.optDouble("max"),daily,DashboardPolicy.weatherMark(DashboardPolicy.weather(row.optInt("code",-1))));
            if(!cell.isEmpty())out.add(cell);
        }
        return String.join("|",out);
    }
    private double[] weekValues(JSONObject d,String symbol){
        double[] out=new double[7];java.util.Arrays.fill(out,Double.NaN);
        JSONObject history=d.optJSONObject("history"),series=history==null?null:history.optJSONObject(symbol);
        if(series!=null){LocalDate today=LocalDate.now(ZoneOffset.UTC);for(int i=0;i<7;i++)out[i]=series.optDouble(today.minusDays(6-i).toString(),Double.NaN);}
        return out;
    }
    private String ratePrice(JSONObject d,String symbol){
        String price=DashboardContent.price(symbol,d.optDouble(symbol,Double.NaN));
        if(d.has(symbol)){
            boolean crypto=DashboardContent.CRYPTO.contains(symbol);
            JSONObject dates=d.optJSONObject(crypto?"crypto_seen":"fiat_seen");
            long seen=dates==null?d.optLong(crypto?"crypto_received":"received",0):dates.optLong(symbol,0);
            if(DashboardPolicy.stale(System.currentTimeMillis(),seen,crypto?60*MINUTE:36*60*MINUTE))price+=" *";
        }
        return price;
    }
    private String ratesStatus(JSONObject d,List<String> selected){
        String state=status("rates",d,36*60*MINUTE);if(!state.isEmpty())return state;
        for(String symbol:selected)if(d.has(symbol)&&ratePrice(d,symbol).endsWith(" *"))return "Часть из кэша";
        for(String symbol:selected)if(!d.has(symbol))return "Часть недоступна";
        return "";
    }
    private String rateLines(JSONObject d,List<String> selected,int format){
        ArrayList<String> out=new ArrayList<>();
        for(int i=0;i<selected.size();i++){
            // Manual compact format never paints a partially clipped list;
            // additional quotes remain available in the full provider screen.
            if(format==0&&i>2)break;
            String symbol=selected.get(i);
            if(format==2)out.add(symbol+"  "+DashboardContent.sparkline(weekValues(d,symbol)));
            else if(format==1||i>0)out.add(ratePrice(d,symbol));
        }
        return String.join("\n",out);
    }
    private String newsLines(JSONArray items,int format){
        if(format!=1&&format!=2&&format!=DashboardContent.NEWS_AUTO)return "";
        ArrayList<String> out=new ArrayList<>();int limit=format==1?3:5;
        if(items!=null)for(int i=format==DashboardContent.NEWS_AUTO?1:0;i<Math.min(limit,items.length());i++){JSONObject r=items.optJSONObject(i);if(r!=null)out.add("• "+DashboardPolicy.limit(r.optString("title"),130));}
        return String.join("\n",out);
    }
    private static final java.time.format.DateTimeFormatter CLOCK_HOUR=java.time.format.DateTimeFormatter.ofPattern("HH:mm");
    private static final java.time.format.DateTimeFormatter CLOCK_DATE=java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM",Locale.forLanguageTag("ru"));
    private static final java.time.ZoneId MOSCOW=java.time.ZoneId.of("Europe/Moscow"), ISTANBUL=java.time.ZoneId.of("Europe/Istanbul");
    private Card worldClockCard(){
        java.time.ZonedDateTime local=java.time.ZonedDateTime.now();
        return new Card("worldclock",label("worldclock"),CLOCK_HOUR.format(local),CLOCK_DATE.format(local),
            CLOCK_HOUR.format(local.withZoneSameInstant(MOSCOW)),CLOCK_HOUR.format(local.withZoneSameInstant(ISTANBUL)),
            (local.getHour()%12)*60+local.getMinute(),0,0);
    }
    private LocalDate calendarCacheDate;
    private Card calendarCache;
    private synchronized Card calendarCard(){
        LocalDate local=LocalDate.now();
        if(local.equals(calendarCacheDate)&&calendarCache!=null)return calendarCache;
        Locale ru=Locale.forLanguageTag("ru");
        String month=local.getMonth().getDisplayName(java.time.format.TextStyle.FULL_STANDALONE,ru);
        String weekday=local.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL,ru);
        int offset=local.withDayOfMonth(1).getDayOfWeek().getValue()-1;
        int weeks=DashboardPolicy.calendarWeeks(local);
        calendarCache=new Card("calendar",month.toUpperCase(ru),Integer.toString(local.getDayOfMonth()),
            weekday,"",DashboardPolicy.calendarCells(local),weeks,(local.getDayOfMonth()+offset-1)/7,local.getDayOfWeek().getValue()-1);
        calendarCache.calendarWeek=DashboardPolicy.calendarWeek(local);
        calendarCacheDate=local;
        return calendarCache;
    }
    Card[] cards(){
        boolean visualPreview=host.appearancePreviewActive();
        if(!visualPreview){refresh(false);configureMedia();spotify.enabled(enabled("spotify"));}
        ArrayList<Card> rows=new ArrayList<>();
        for(String id:visibleIds()){
            JSONObject d=cached(id);
            switch(id){
                case "notes":
                    String note=note().trim();boolean revealed=!note.isEmpty()&&notePreview();
                    rows.add(new Card(id,label(id),note.isEmpty()?"Новая заметка":revealed?DashboardPolicy.limit(DashboardContent.noteText(note,true).split("\\n",2)[0],80):"Есть заметка",note.isEmpty()?"Нажмите OK":revealed?"На этом ТВ":"Просмотр скрыт","",revealed?DashboardContent.noteText(note,true):"",0,contentChoice("note_align",3),contentChoice("note_size",3)));break;
                case "weather":
                    boolean weather=d.has("temperature") && city().equals(d.optString("query"));
                    int weatherFormat=contentChoice("weather_format",DashboardContent.WEATHER_FORMATS.length);
                    Card forecastCard=new Card(id,label(id)+(weather&&weatherFormat>0?" · "+d.optInt("temperature")+"°":""),weather?d.optInt("temperature")+"°":"—",weather?d.optString("place")+" · "+d.optString("condition"):city(),status(id,d,60*MINUTE),weatherLines(d,weatherFormat==DashboardContent.WEATHER_AUTO?0:weatherFormat),weatherFormat,0,0,0,
                        weather?DashboardPolicy.weatherMark(d.optString("condition")):0);
                    if(weather){
                        forecastCard.weatherPlace=DashboardPolicy.limit(d.optString("place"),64);
                        double feels=d.optDouble("feels");
                        if(Double.isFinite(feels))forecastCard.weatherFeels="Ощущается как "+DashboardContent.signTemp(feels);
                    }
                    if(weather&&weatherFormat==DashboardContent.WEATHER_AUTO){
                        JSONArray hourly=d.optJSONArray("hourly");
                        forecastCard.adaptiveHourly=forecastCells(hourly,false,4,4);
                        forecastCard.hourlyTimeline=forecastCells(hourly,false,1,8);
                        forecastCard.adaptiveWeekly=forecastCells(d.optJSONArray("daily"),true,1,7);
                    }
                    rows.add(forecastCard);break;
                case "rates":
                    List<String> selected=ratesSelection();int ratesFormat=contentChoice("rates_format",DashboardContent.RATES_FORMATS.length);
                    String value=ratePrice(d,selected.get(0));
                    String detail=selected.size()>1?ratePrice(d,selected.get(1))+(selected.size()>2?"  ·  "+ratePrice(d,selected.get(2)):""):"Валюта и крипто";
                    // Preserve the familiar default symbols/format on an existing classic screen.
                    if(ratesFormat==0&&selected.equals(DashboardContent.selection(DashboardContent.DEFAULT_RATES))){
                        value=d.has("USD")?"$ "+DashboardPolicy.number(d.optDouble("USD"),2)+"  ₽":"—";
                        detail=d.has("EUR")?"€ "+DashboardPolicy.number(d.optDouble("EUR"),2)+"  ·  ¥ "+DashboardPolicy.number(d.optDouble("CNY"),2):"Валюта и крипто";
                    }
                    String rateStatus=ratesStatus(d,selected);
                    if(ratesFormat==0&&rateStatus.isEmpty()&&selected.size()>3)rateStatus="Ещё "+(selected.size()-3)+" · OK";
                    Card ratesCard=new Card(id,label(id),value,selected.size()>2?ratePrice(d,selected.get(2)):"",rateStatus,rateLines(d,selected,ratesFormat==DashboardContent.RATES_AUTO?1:ratesFormat),ratesFormat,0,0);
                    if(ratesFormat==DashboardContent.RATES_AUTO){
                        ratesCard.adaptiveRates=rateLines(d,selected,1).replace('\n','|');
                        ratesCard.rateTrend=DashboardContent.ratePlot(weekValues(d,selected.get(0)));
                    }
                    rows.add(ratesCard);break;
                case "spotify":
                    if(visualPreview){rows.add(new Card(id,label(id),"Spotify","После применения","Предпросмотр"));break;}
                    SpotifySessions.Snapshot now=spotifySnapshot();
                    boolean ready=now.status.equals("ready");
                    int controls=(now.canPlayPause?1:0)|(now.canPrevious?2:0)|(now.canNext?4:0)
                        |("playing".equals(now.state)?8:0);
                    Card spotifyCard=new Card(id,label(id),ready?(now.title.isEmpty()?"Трек не указан":now.title):spotifyStatus(now.status),ready?(now.artist.isEmpty()?playback(now.state):now.artist):now.status.equals("not_installed")?"Установите приложение":"Открыть Spotify",ready?playback(now.state):"",ready?now.progress:"",0,0,0,controls);
                    spotifyCard.playbackFraction=now.fraction;
                    spotifyCard.nextTrack=now.nextTrack;
                    rows.add(spotifyCard);break;
                case "calendar":
                    rows.add(calendarCard());break;
                case "worldclock":
                    rows.add(worldClockCard());break;
                case "youtube":case "lampa":case "vkvideo":case "rutube":
                    rows.add(visualPreview?new Card(id,label(id),"Подборка","После применения",""):media.providerCard(id,PROVIDER_IDS.indexOf(id)));
                    break;
                case "media":
                    if(visualPreview){rows.add(new Card(id,label(id),"YouTube и LAMPA","После применения","Предпросмотр"));break;}
                    rows.add(media.snapshot());break;
                case "vpn":
                    String vpnStatus=host.quickControls().vpnStatus(),vpnAction=host.quickControls().vpnActionLabel();
                    rows.add(new Card(id,label(id),vpnStatus,vpnAction,"","",0,0,0,
                        "Переключить VPN".equals(vpnAction)?1:0));break;
                case "news":
                    JSONArray news=d.optJSONArray("items");JSONObject item=news!=null&&news.length()>0?news.optJSONObject(0):null;
                    int newsFormat=contentChoice("news_format",DashboardContent.NEWS_FORMATS.length);
                    if(!visualPreview)ensureNewsArt(source(),item);
                    rows.add(new Card(id,label(id),item!=null?DashboardPolicy.limit(item.optString("title"),160):"—",SOURCES[source()]+" · RSS",status(id,d,6*60*MINUTE),newsLines(news,newsFormat),newsFormat,0,0));break;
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
            String requestCity=city();int feed=source();long generation=newsGeneration;
            worker.execute(()->{
                try{
                    JSONObject result=n==0?weather(requestCity):n==1?rates(previous):news(feed);
                    synchronized(DashboardWidgets.this){
                        if(n==2&&(feed!=source()||generation!=newsGeneration))return;
                        if(!closed&&(n!=0||requestCity.equals(city()))) {
                            result.put("received",System.currentTimeMillis());
                            prefs.edit().putString("data_"+id,result.toString()).putBoolean("error_"+id,false).apply();
                        }
                    }
                }catch(Exception error){
                    synchronized(DashboardWidgets.this){
                        if(!closed&&(n!=0||requestCity.equals(city()))&&(n!=2||feed==source()&&generation==newsGeneration))
                            prefs.edit().putBoolean("error_"+id,true).apply();
                    }
                }
                finally{synchronized(this){running[n]=false; if(n==0&&!requestCity.equals(city()))lastAttempt[n]=0;
                    if(n==2&&lastAttempt[n]==0)refreshOne("news",true);}}
            });
        }
    }
    private static byte[] read(String address,String host) throws Exception {
        return read(address,host,MAX_RESPONSE,false);
    }
    private static byte[] read(String address,String host,int limit,boolean image) throws Exception {
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol())||!host.equalsIgnoreCase(url.getHost())||url.getUserInfo()!=null||(url.getPort()!=-1&&url.getPort()!=443))throw new IOException("Untrusted source");
        HttpsURLConnection cn=(HttpsURLConnection)url.openConnection();
        try{
            cn.setInstanceFollowRedirects(false);cn.setConnectTimeout(7000);cn.setReadTimeout(7000);
            cn.setRequestProperty("User-Agent","UNVRSL-TV/3 dashboard (read-only)");
            cn.setRequestProperty("Accept-Encoding","identity");
            if(cn.getResponseCode()!=200||cn.getContentLengthLong()>limit)throw new IOException("Unavailable");
            if(image){
                String type=cn.getContentType();
                if(type==null||!java.util.Arrays.asList("image/jpeg","image/png","image/webp")
                        .contains(type.split(";",2)[0].trim().toLowerCase(Locale.ROOT)))throw new IOException("Unsupported artwork");
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=cn.getInputStream()){
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1){if(out.size()+count>limit)throw new IOException("Response limit");out.write(buffer,0,count);}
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
        String url=String.format(Locale.ROOT,"https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,weather_code,apparent_temperature,wind_speed_10m,precipitation&hourly=temperature_2m,weather_code,precipitation_probability,precipitation,wind_speed_10m&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,wind_speed_10m_max&timezone=auto&forecast_days=7",lat,lon);
        JSONObject response=json(url,"api.open-meteo.com");
        return DashboardProviderData.weather(response,query,place);
    }
    private static XmlPullParser xmlParser(byte[] data)throws Exception{
        // Never allow document declarations, entity expansion or external resources.
        String head=new String(data,StandardCharsets.ISO_8859_1).toUpperCase(Locale.ROOT);
        if(head.contains("<!DOCTYPE")||head.contains("<!ENTITY"))throw new IOException("Unsupported XML declaration");
        XmlPullParser p=Xml.newPullParser();if(p.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL))p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);p.setInput(new ByteArrayInputStream(data),null);return p;
    }
    private static double positive(double d)throws IOException{if(!Double.isFinite(d)||d<=0||d>1e10)throw new IOException("Invalid price");return d;}
    private JSONObject fiat()throws Exception{
        try{
            XmlPullParser p=xmlParser(read(CBR,"www.cbr.ru"));JSONObject out=new JSONObject();
            String code="",val="",date="";double nominal=0;boolean entry=false;
            for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT;event=p.next()){
                if(event==XmlPullParser.START_TAG){String tag=p.getName();if("ValCurs".equals(tag))date=p.getAttributeValue(null,"Date");else if("Valute".equals(tag)){entry=true;code="";val="";nominal=0;}
                    else if(entry&&"CharCode".equals(tag))code=p.nextText();else if(entry&&"Nominal".equals(tag))nominal=Double.parseDouble(p.nextText());else if(entry&&"Value".equals(tag))val=p.nextText();}
                if(event==XmlPullParser.END_TAG&&"Valute".equals(p.getName())){entry=false;if(DashboardContent.FIAT.contains(code))out.put(code,positive(Double.parseDouble(val.replace(',','.'))/positive(nominal)));}
            }
            if(!out.has("USD")||!out.has("EUR")||!out.has("CNY"))throw new IOException("Incomplete CBR");
            return out.put("fiat_source","Банк России").put("fiat_date",date);
        }catch(Exception unavailable){
            JSONObject raw=json(MIRROR,"www.cbr-xml-daily.ru"),values=raw.getJSONObject("Valute"),out=new JSONObject();
            for(String code:DashboardContent.FIAT){JSONObject row=values.optJSONObject(code);if(row==null){if(DashboardContent.DEFAULT_RATES.contains(code))throw new IOException("Incomplete CBR mirror");continue;}out.put(code,positive(row.getDouble("Value")/positive(row.getDouble("Nominal"))));}
            return out.put("fiat_source","Банк России · зеркало CBR XML Daily").put("fiat_date",raw.optString("Date",""));
        }
    }
    private JSONObject rates(JSONObject previous)throws Exception{
        JSONObject fiat=null,crypto=null;
        try{fiat=fiat();}catch(Exception unavailable){/* crypto can still refresh */}
        try{crypto=json(KRAKEN,"api.kraken.com");}catch(Exception unavailable){/* fiat can still refresh */}
        return DashboardProviderData.rates(fiat,crypto,previous,System.currentTimeMillis(),LocalDate.now(ZoneOffset.UTC));
    }
    private JSONObject news(int feed)throws Exception{
        return DashboardNewsData.parse(xmlParser(read(NEWS[feed],new URL(NEWS[feed]).getHost())),feed);
    }
    private DeviceSettings.Row row(String title,String value,String action){return new DeviceSettings.Row(title,value,action);}
    DeviceSettings.Row[] rows(String page){
        String mediaPrefix = "widgets-media-";
        if (page.startsWith(mediaPrefix) && page.length() == mediaPrefix.length() + 1) {
            int provider = page.charAt(mediaPrefix.length()) - '0';
            if (provider >= 0 && provider < MediaShelf.PACKAGES.length) {
                configureMedia();
                return media.collectionRows(provider);
            }
        }
        ArrayList<DeviceSettings.Row> rows=new ArrayList<>();
        if(page.matches("widgets-slot[1-3]")){
            int slot=Integer.parseInt(page.substring(page.length()-1));
            String raw=host.appearance().string(true,"grid_slot_"+slot,"");
            rows.add(row(slotName(raw,slot),slotSummary(raw),""));
            if(!raw.isEmpty()){
                rows.add(row("Применить копию","OK","widget:loadLayout:"+slot));
                rows.add(row("Перезаписать копию","OK","widget:saveLayout:"+slot));
                rows.add(row("Переименовать макет","OK","widget:renameLayout:"+slot));
            }else rows.add(row("Сохранить текущий макет","OK","widget:saveLayout:"+slot));
            rows.add(row("Размеры, часы, стекло и Dock","",""));
            rows.add(row("Текст заметок не меняется","",""));
            rows.add(row("Обои не заменяются","",""));
            rows.add(row("Избранное не меняется","",""));
        }else if(page.equals("widgets-glass")){
            rows.add(row("Стиль стекла",MATERIALS[glassMaterial()],"widget:material"));
            rows.add(row("Интенсивность стекла",GLASS_STYLES[widgetGlassStyle()],"widget:glassStyle"));
            rows.add(row("Стекло интерфейса",host.appearance().bool(false,"glass",true)?"Вкл.":"Выкл.","toggle:glass"));
        }else if(page.equals("widgets")){
            rows.add(row("Положение часов",CLOCK_POS_LABELS[clockPosition()],"widget:clock"));
            rows.add(row("Стиль часов",CLOCK_STYLES[clockStyle()],"widget:clockStyle"));
            rows.add(row("Размер часов",CLOCK_SIZES[clockSize()],"widget:clockSize"));
            rows.add(row("Погода рядом с часами",centerWeather()?"Вкл.":"Выкл.","widget:clockWeather"));
            for(String id:DashboardPolicy.order(order()))rows.add(row(label(id),widgetState(id),"page:widgets-"+id));
            rows.add(row("Порядок карточек",visibleIds().size()+" / 4","page:widgets-order"));
            rows.add(row("Выравнивание виджетов",WIDGET_ALIGNMENT[widgetAlignment()],"widget:align"));
            rows.add(row("Стекло во всём интерфейсе","","page:widgets-glass"));
            rows.add(row("Цвет текста виджетов",WIDGET_INK_MODES[widgetInkMode()],"widget:inkMode"));
            rows.add(row("Дата рядом с часами",showClockDate()?"Вкл.":"Выкл.","widget:clockDate"));
            rows.add(row("Расположение и размеры виджетов",gridPresetLabel(),"page:widgets-layout"));
        }else if(page.equals("widgets-layout")){
            rows.add(row("Текущий макет",DesktopLayouts.NAMES[host.desktop.current()],""));
            rows.add(row("Редактировать рабочий стол","","editor:begin"));
            if(host.desktop.current()==2)rows.add(row("Компоновка сетки",gridPresetLabel(),"widget:gridPreset"));
            for(int slot=1;slot<=3;slot++){
                String saved=host.appearance().string(true,"grid_slot_"+slot,"");
                rows.add(row(slotName(saved,slot),slotSummary(saved),"page:widgets-slot"+slot));
            }
        }else if(page.equals("widgets-clock")){
            rows.add(row("Размер часов",DesktopLayouts.CLOCK_SIZES[Math.min(4,clockSize())],"desktop:clockSize"));
            rows.add(row("Стиль часов",CLOCK_STYLES[clockStyle()],"widget:clockStyle"));
            rows.add(row("Дата",showClockDate()?"Вкл.":"Выкл.","widget:clockDate"));
            rows.add(row("Погода у часов",centerWeather()?"Вкл.":"Выкл.","widget:clockWeather"));
            rows.add(row("Положение часов",CLOCK_POS_LABELS[clockPosition()],"widget:clock"));
            rows.add(row("Город и прогноз","","page:widgets-weather"));
            rows.add(row("Редактировать рабочий стол","","editor:begin"));
        }else if(page.equals("widgets-order")){
            int index=0;rows.add(row("На главном — первые 4 включённых", "", ""));for(String id:DashboardPolicy.order(order()))rows.add(row(label(id),String.valueOf(++index)+" · "+widgetState(id),"widget:move:"+id));
        }else{
            String id=page.substring("widgets-".length());if(!DashboardPolicy.IDS.contains(id))return new DeviceSettings.Row[]{row("Недоступно","","")};
            if(id.equals("vpn")){
                rows.add(row("Размещение",VPN_PLACEMENTS[vpnPlacement()],"widget:vpnPlacement"));
                if(gridActive())gridRows(rows,id);
            else rows.add(row("Размер карточки",DashboardPolicy.widgetSizeLabel(cardSize(id)),"widget:size:"+id));
                rows.add(row("Состояние",host.quickControls().vpnStatus(),""));
                rows.add(row("Открыть приложение VPN",host.quickControls().vpnClientName(),"vpn:app"));
                rows.add(row("Выбрать VPN-клиент","","page:vpn-clients"));
                if(vpnPlacement()==2&&!visibleIds().contains(id))rows.add(row("Порядок карточек","Вне первых 4","page:widgets-order"));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            rows.add(row(id.equals("weather")?"Отдельная карточка":"На главном экране",widgetState(id),"widget:show:"+id));
            if(gridActive())gridRows(rows,id);
            else rows.add(row("Размер карточки",DashboardPolicy.widgetSizeLabel(cardSize(id)),"widget:size:"+id));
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
                    if(!now.progress.isEmpty())rows.add(row("Позиция",now.progress,""));
                    rows.add(row("Предыдущий",now.canPrevious?"":"Недоступно",now.canPrevious?"widget:spotify:previous":""));
                    rows.add(row(now.state.equals("playing")?"Пауза":"Воспроизвести",now.canPlayPause?"":"Недоступно",now.canPlayPause?"widget:spotify:toggle":""));
                    rows.add(row("Следующий",now.canNext?"":"Недоступно",now.canNext?"widget:spotify:next":""));
                } else rows.add(row("Состояние",spotifyStatus(now.status),""));
                rows.add(row("Открыть Spotify","",enabled(id)&&!now.status.equals("not_installed")?"widget:spotify:open":""));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            if(PROVIDER_IDS.contains(id)){
                rows.add(row("Источник",label(id),""));
                rows.add(row("Подборки и доступ Android TV","","page:widgets-media"));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            if(id.equals("media")){
                if(host.appearancePreviewActive())return rows.toArray(new DeviceSettings.Row[0]);
                configureMedia();
                java.util.Collections.addAll(rows,media.rows(mediaConsent()));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            if(id.equals("worldclock")){
                rows.add(row("Часовой пояс","Местное время телевизора",""));
                rows.add(row("Во всю ширину","Местное время, Москва, Стамбул",""));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            if(id.equals("calendar")){
                rows.add(row("Источник","Дата телевизора",""));
                rows.add(row("Месяц","Пн – Вс",""));
                rows.add(row("События","Не подключены",""));
                return rows.toArray(new DeviceSettings.Row[0]);
            }
            if(id.equals("notes")){
                rows.add(row("Текст заметки",note().isEmpty()?"Пусто":"На этом ТВ","widget:note"));
                rows.add(row("Предпросмотр",notePreview()?"Вкл.":"Выкл.","widget:notePreview"));
                rows.add(row("Размер текста",DashboardContent.NOTE_SIZES[contentChoice("note_size",3)],"widget:noteSize"));
                rows.add(row("Выравнивание текста",DashboardContent.NOTE_ALIGNMENTS[contentChoice("note_align",3)],"widget:noteAlign"));
            }else if(id.equals("weather")){
                JSONObject d=cached(id);rows.add(row("Город",city(),"widget:city"));
                int format=contentChoice("weather_format",DashboardContent.WEATHER_FORMATS.length);rows.add(row("Формат карточки",DashboardContent.WEATHER_FORMATS[format],"widget:weatherFormat"));
                if(d.has("temperature")){rows.add(row(d.optString("place"),d.optInt("temperature")+"° · "+d.optString("condition"),""));rows.add(row("Ощущается как",d.optInt("feels")+"°",""));rows.add(row("Прогноз на",d.optString("observed"),""));}
                if(d.has("wind"))rows.add(row("Ветер",DashboardPolicy.number(d.optDouble("wind"),1)+" км/ч",""));
                if(d.has("precip"))rows.add(row("Осадки",DashboardPolicy.number(d.optDouble("precip"),1)+" мм",""));
                JSONArray forecast=d.optJSONArray(format==1?"hourly":"daily");
                if(format>0&&forecast!=null)for(int i=0;i<Math.min(format==1?24:format==2?3:7,forecast.length());i++){
                    JSONObject f=forecast.optJSONObject(i);if(f==null)continue;
                    String key=format==1?f.optString("hour"):DashboardContent.shortDate(f.optString("day"));
                    String temp=format==1?DashboardContent.signTemp(f.optDouble("temperature")):DashboardContent.signTemp(f.optDouble("min"))+" / "+DashboardContent.signTemp(f.optDouble("max"));
                    String detail=temp+" · "+DashboardPolicy.weather(f.optInt("code",-1));
                    if(f.has("probability"))detail+=" · "+f.optInt("probability")+"%";
                    if(f.has("precip"))detail+=" · "+DashboardPolicy.number(f.optDouble("precip"),1)+" мм";
                    rows.add(row(key,detail,""));
                }
                rows.add(row("Источник","Open-Meteo",""));rows.add(row("Обновлено",time(d.optLong("received")),""));rows.add(row("Состояние",detailStatus(id,d,60*MINUTE),""));rows.add(row("Обновить","","widget:refresh:weather"));
            }else if(id.equals("rates")){
                JSONObject d=cached(id);List<String> selection=ratesSelection();
                rows.add(row("Формат карточки",DashboardContent.RATES_FORMATS[contentChoice("rates_format",DashboardContent.RATES_FORMATS.length)],"widget:ratesFormat"));
                rows.add(row("Список курсов","OK — показать/скрыть · ← → — порядок",""));
                for(String symbol:DashboardContent.SYMBOLS){int pos=selection.indexOf(symbol);rows.add(row(symbol+"  ·  "+(pos<0?"Скрыт":"№ "+(pos+1)),ratePrice(d,symbol),"widget:rate:"+symbol));}
                rows.add(row("Дата курса",d.optString("fiat_date","—"),""));rows.add(row("Источник",d.optString("fiat_source","Банк России"),""));
                if(contentChoice("rates_format",DashboardContent.RATES_FORMATS.length)==2)rows.add(row("График","Фактические дневные котировки · до 7 дней",""));
                rows.add(row("*","Устаревшая котировка",""));
                rows.add(row("Крипто · Kraken",(DashboardPolicy.stale(System.currentTimeMillis(),d.optLong("crypto_received"),60*MINUTE)||d.optString("crypto_source").contains("сохранённые")?"Из кэша · ":"")+time(d.optLong("crypto_received")),""));rows.add(row("Состояние",detailStatus(id,d,36*60*MINUTE),""));rows.add(row("Обновить","","widget:refresh:rates"));
            }else if(id.equals("news")){
                JSONObject d=cached(id);rows.add(row("Формат карточки",DashboardContent.NEWS_FORMATS[contentChoice("news_format",DashboardContent.NEWS_FORMATS.length)],"widget:newsFormat"));
                // Keep source choice above dynamic headlines so the remote
                // selection never jumps to a different article when RSS refreshes.
                rows.add(row("Источник",SOURCES[source()]+" · RSS","widget:source"));
                JSONArray items=d.optJSONArray("items");if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);if(item!=null)rows.add(row(item.optString("title"),DashboardPolicy.limit(item.optString("pubDate"),25),"widget:news:"+i));}
                rows.add(row("Обновлено",time(d.optLong("received")),""));rows.add(row("Состояние",detailStatus(id,d,6*60*MINUTE),""));rows.add(row("Обновить","","widget:refresh:news"));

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
        if(action.equals("widget:mediaSources")){configureMedia();return media.changeSources(direction);}
        if(action.equals("widget:mediaMode")){configureMedia();return media.changeMode(direction);}
        if(action.equals("widget:mediaConsent")){
            if(!mediaVisible()&&!mediaConsent())return false;
            prefs.edit().putBoolean("media_consent",!mediaConsent()).apply();configureMedia();
            if(mediaConsent()&&host.checkSelfPermission(MediaShelf.PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED)media.apply("permission");
            else if(mediaConsent())media.refresh(true);
            return true;
        }
        if(action.equals("widget:mediaPermission")){configureMedia();return media.apply("permission");}
        if(action.equals("widget:mediaRefresh")){configureMedia();return media.apply("refresh");}
        if(action.startsWith("widget:mediaOpen:")){configureMedia();return media.apply("open:"+action.substring(17));}
        if(action.startsWith("widget:mediaCard:")){configureMedia();return media.apply("card:"+action.substring(17));}
        if(action.matches("widget:renameLayout:[1-3]"))return renameSlot(Integer.parseInt(action.substring(action.length()-1)));
        if(action.matches("widget:(save|load)Layout:[1-3]"))return layoutSlot(action);
        if(action.equals("widget:gridPreset")){
            return selectGridPreset(direction);
        }
        if(action.startsWith("widget:gridSize:")||action.startsWith("widget:gridX:")||action.startsWith("widget:gridY:"))return editGrid(action,direction);
        if(action.equals("widget:vpnPlacement")){host.appearance().put(true,"vpn_placement",DashboardPolicy.nextVpnPlacement(vpnPlacement(),direction));return true;}
        if(action.equals("widget:clock"))return changeClockPosition(direction);
        if(action.equals("widget:align")){host.appearance().put(true,"widget_alignment",DashboardPolicy.nextAlignment(widgetAlignment(),direction));return true;}
        if(action.equals("widget:material")){
            host.appearance().put(true,"glass_material",Math.floorMod(glassMaterial()+(direction<0?-1:1),MATERIALS.length));
            return true;
        }
        if(action.equals("widget:glassStyle")){host.appearance().put(true,"widget_glass_style",DashboardPolicy.nextGlassStyle(widgetGlassStyle(),direction));return true;}
        if(action.startsWith("widget:size:")){String id=action.substring(12);if(!DashboardPolicy.canSize(id))return false;host.appearance().put(true,"widget_size_"+id,DashboardPolicy.nextWidgetSize(cardSize(id),direction));return true;}
        if(action.equals("widget:clockStyle")){host.appearance().put(true,"clock_style",DashboardPolicy.nextClockStyle(clockStyle(),direction));return true;}
        if(action.equals("widget:inkMode")){host.appearance().put(true,"widget_ink_mode",DashboardPolicy.nextWidgetInkMode(widgetInkMode(),direction));return true;}
        if(action.equals("widget:clockSize")){host.appearance().put(true,"clock_size",DashboardPolicy.nextClockSize(clockSize(),direction));return true;}
        if(action.equals("widget:clockDate")){host.appearance().put(true,"show_clock_date",!showClockDate());return true;}
        if(action.equals("widget:clockWeather")){host.appearance().put(true,"center_weather",!centerWeather());if(!host.appearancePreviewActive())refresh(false);return true;}
        if(action.equals("widget:weatherFormat")){host.appearance().put(true,"weather_format",DashboardContent.next(contentChoice("weather_format",DashboardContent.WEATHER_FORMATS.length),direction,DashboardContent.WEATHER_FORMATS.length));return true;}
        if(action.equals("widget:ratesFormat")){host.appearance().put(true,"rates_format",DashboardContent.next(contentChoice("rates_format",DashboardContent.RATES_FORMATS.length),direction,DashboardContent.RATES_FORMATS.length));return true;}
        if(action.equals("widget:source"))return changeSource(direction);
        if(action.equals("widget:newsFormat")){host.appearance().put(true,"news_format",DashboardContent.next(contentChoice("news_format",DashboardContent.NEWS_FORMATS.length),direction,DashboardContent.NEWS_FORMATS.length));return true;}
        if(action.equals("widget:noteSize")){host.appearance().put(true,"note_size",DashboardContent.next(contentChoice("note_size",3),direction,3));return true;}
        if(action.equals("widget:noteAlign")){host.appearance().put(true,"note_align",DashboardContent.next(contentChoice("note_align",3),direction,3));return true;}
        if(action.startsWith("widget:rate:")){
            String symbol=action.substring(12);if(!DashboardContent.SYMBOLS.contains(symbol))return false;
            host.appearance().put(true,"rates_selection",DashboardContent.editSelection(String.join(",",ratesSelection()),symbol,direction));return true;
        }
        if(action.equals("widget:notePreview")){host.appearance().put(true,"note_preview",!notePreview());return true;}
        if(action.startsWith("widget:show:")){String id=action.substring(12);if(!DashboardPolicy.IDS.contains(id)||id.equals("vpn"))return false;host.appearance().put(true,"show_"+id,!enabled(id));if(gridActive())host.appearance().put(true,"grid_preset",5);if(!host.appearancePreviewActive()){spotify.enabled(enabled("spotify"));configureMedia();}return true;}
        if(action.startsWith("widget:move:")){String id=action.substring(12);if(!DashboardPolicy.IDS.contains(id)||direction==0)return false;host.appearance().put(true,"order",DashboardPolicy.move(order(),id,direction));if(gridActive())host.appearance().put(true,"grid_preset",5);return true;}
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
            try{int i=Integer.parseInt(action.substring(12));JSONObject item=cached("news").getJSONArray("items").getJSONObject(i);String url=item.getString("link"), title=item.optString("title"), date=item.optString("pubDate");int feed=source();if(!DashboardPolicy.allowedNewsLink(url,feed))return false;host.runOnUiThread(()->{
                if(host.isFinishing()||host.isDestroyed())return;
                new AlertDialog.Builder(host).setTitle(title).setMessage(SOURCES[feed]+"\n"+date)
                    .setPositiveButton("Открыть источник",(d,w)->{try{host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException e){new AlertDialog.Builder(host).setMessage("Браузер недоступен").setPositiveButton("OK",null).show();}}).setNegativeButton("Закрыть",null).show();
            });return true;}catch(Exception e){return false;}
        }
        return false;
    }
    synchronized void close(){closed=true;spotify.enabled(false);spotify.foreground(false);media.close();newsArt=null;newsImages.shutdownNow();worker.shutdownNow();}
}
