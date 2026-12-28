package com.altvos;

import android.content.pm.PackageManager;
import android.os.CancellationSignal;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A separate, opt-in native media section. Provider metadata stays only in memory. */
final class MediaShelfPanel {
    static final int REQUEST_MEDIA = 46;
    private static final long REFRESH_MS = 60_000L;
    private final LauncherActivity host;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private boolean foreground, optedIn, enabled, closed;
    private long checkedAt = -1;
    private int generation;
    private CancellationSignal running;
    private MediaShelf.Result youtube, lampa;
    private DashboardWidgets.Card cachedCard;
    private int cachedGeneration=-1, cachedMode=-1;
    private String cachedState="";
    MediaShelfPanel(LauncherActivity host) { this.host=host; }
    synchronized void configure(boolean visible,boolean consent,boolean active) {
        if(enabled==visible && optedIn==consent && foreground==active)return;
        enabled=visible;optedIn=consent;foreground=active;
        if(!permitted()) clear();
    }
    private boolean permitted(){return !closed&&foreground&&enabled&&optedIn&&host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;}
    private void clear(){if(running!=null)running.cancel();running=null;youtube=null;lampa=null;checkedAt=-1;generation++;cachedCard=null;cachedState="";}
    synchronized void refresh(boolean forced) {
        if(!permitted()){if(youtube!=null||lampa!=null||running!=null||cachedCard!=null)clear();return;}
        long now=SystemClock.elapsedRealtime();
        if(running!=null||checkedAt>=0&&now-checkedAt<(forced?3000:REFRESH_MS))return;
        CancellationSignal signal=new CancellationSignal();running=signal;checkedAt=now;
        worker.execute(()->{
            MediaShelf.Result y=null,l=null;
            try{y=MediaShelf.query(host,MediaShelf.YOUTUBE,signal);l=MediaShelf.query(host,MediaShelf.LAMPA,signal);}
            catch(RuntimeException unavailable){}finally{
                synchronized(this){
                    if(running==signal){running=null;
                        if(permitted()&&!signal.isCanceled()){youtube=y;lampa=l;generation++;cachedCard=null;}
                    }
                }
            }
        });
    }
    private static final String[] MODES={"Подборка","Продолжить просмотр","YouTube","LAMPA"};
    private int mode(){return Math.max(0,Math.min(MODES.length-1,host.getSharedPreferences("unvrsl_dashboard_v1",0).getInt("media_widget_mode",0)));}
    synchronized boolean changeMode(int direction){
        host.getSharedPreferences("unvrsl_dashboard_v1",0).edit().putInt("media_widget_mode",
            Math.floorMod(mode()+(direction<0?-1:1),MODES.length)).apply();
        return true;
    }
    synchronized String heading(){return MODES[mode()];}
    private ArrayList<MediaShelf.Card> selection(int choice){
        ArrayList<MediaShelf.Card> cards=new ArrayList<>();
        if(!permitted())return cards;
        // Alternate both sources instead of allowing one app to consume the widget.
        for(MediaShelf.Kind kind:new MediaShelf.Kind[]{MediaShelf.Kind.CONTINUE,MediaShelf.Kind.RECOMMENDATION}){
            if(choice==1&&kind!=MediaShelf.Kind.CONTINUE)continue;
            ArrayList<MediaShelf.Card> y=new ArrayList<>(),l=new ArrayList<>();
            if(choice!=3&&youtube!=null)for(MediaShelf.Card c:youtube.cards)if(c.kind==kind)y.add(c);
            if(choice!=2&&lampa!=null)for(MediaShelf.Card c:lampa.cards)if(c.kind==kind)l.add(c);
            for(int i=0;i<Math.max(y.size(),l.size());i++){
                if(i<y.size())cards.add(y.get(i));
                if(i<l.size())cards.add(l.get(i));
            }
        }
        return cards;
    }
    private static String source(MediaShelf.Card c){return MediaShelf.YOUTUBE.equals(c.packageName)?"YouTube":"LAMPA";}
    /** Snapshot once per provider generation and mode. Never retain a personal
     * card after revocation, backgrounding, hiding, or a new provider result. */
    synchronized DashboardWidgets.Card snapshot() {
        refresh(false);
        int choice=mode();
        boolean allowed=permitted();
        String state=!enabled||!optedIn?"Настроить доступ":
            !allowed?(foreground?"Нужен доступ Android":"Открыть медиа"):
            running!=null&&youtube==null&&lampa==null?"Загрузка…":"";
        if(allowed&&cachedCard!=null&&cachedGeneration==generation&&cachedMode==choice&&cachedState.equals(state))
            return cachedCard;
        ArrayList<MediaShelf.Card> cards=allowed?selection(choice):new ArrayList<>();
        String value=choice==2?"YouTube":choice==3?"LAMPA":"YouTube и LAMPA";
        String detail=state;
        ArrayList<String> lines=new ArrayList<>();
        if(!cards.isEmpty()){
            MediaShelf.Card first=cards.get(0);
            value=DashboardPolicy.limit(first.title,120);
            detail=(first.kind==MediaShelf.Kind.CONTINUE?"Продолжить · ":"")+source(first)+" · OK";
            // The first title has its own prominent line; additional cards
            // belong to the expanded presentation, not a duplicate title.
            for(int i=1;i<Math.min(3,cards.size());i++){
                MediaShelf.Card c=cards.get(i);
                lines.add(source(c)+" · "+DashboardPolicy.limit(c.title,72));
            }
        } else if(detail.isEmpty()){
            detail=choice==1?"Нет доступных просмотров":"Нет опубликованных карточек";
        }
        DashboardWidgets.Card card=new DashboardWidgets.Card("media",MODES[choice],value,detail,"",
            String.join("\n",lines),1,0,0);
        if(allowed){cachedCard=card;cachedGeneration=generation;cachedMode=choice;cachedState=state;}
        return card;
    }
    private static String label(MediaShelf.Result r){
        if(r==null)return "Проверяем…";
        switch(r.status){
            case AVAILABLE:return r.cards.length+" карточек";
            case NOT_INSTALLED:return "Не установлено";
            case PERMISSION_REQUIRED:return "Нужен доступ";
            case EMPTY:return "Нет доступных карточек";
            default:return "Недоступно на ТВ";
        }
    }
    synchronized DeviceSettings.Row[] rows(boolean consent) {
        refresh(false);
        boolean granted=host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;
        ArrayList<DeviceSettings.Row> rows=new ArrayList<>();
        rows.add(new DeviceSettings.Row("Что показывать",MODES[mode()],"widget:mediaMode"));
        rows.add(new DeviceSettings.Row("Доступ к рекомендациям",consent?(granted?"Вкл.":"Нужен доступ"):"Выкл.","widget:mediaConsent"));
        rows.add(new DeviceSettings.Row("Только опубликованные карточки Android TV","", ""));
        rows.add(new DeviceSettings.Row("Персональная лента YouTube недоступна","", ""));
        if(consent&&!granted)rows.add(new DeviceSettings.Row("Разрешить доступ Android","","widget:mediaPermission"));
        if(permitted())rows.add(new DeviceSettings.Row("Обновить",running!=null?"Загрузка…":"","widget:mediaRefresh"));
        append(rows,"YouTube",MediaShelf.YOUTUBE,permitted()?youtube:null);
        append(rows,"LAMPA",MediaShelf.LAMPA,permitted()?lampa:null);
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    private void append(ArrayList<DeviceSettings.Row> rows,String app,String pkg,MediaShelf.Result result){
        boolean installed;
        try{host.getPackageManager().getApplicationInfo(pkg,0);installed=true;}catch(Exception e){installed=false;}
        String status=!installed?"Не установлено":!permitted()?"Открыть приложение":label(result);
        rows.add(new DeviceSettings.Row(app,status,installed?"widget:mediaOpen:"+pkg:""));
        if(result==null||!permitted()||(mode()==2&&!pkg.equals(MediaShelf.YOUTUBE))||(mode()==3&&!pkg.equals(MediaShelf.LAMPA)))return;
        for(MediaShelf.Kind kind:new MediaShelf.Kind[]{MediaShelf.Kind.CONTINUE,MediaShelf.Kind.RECOMMENDATION}){
            if(mode()==1&&kind!=MediaShelf.Kind.CONTINUE)continue;
            for(int i=0;i<result.cards.length;i++){
            MediaShelf.Card c=result.cards[i];
            if(c.kind!=kind)continue;
            String secondary=c.kind==MediaShelf.Kind.CONTINUE?"Продолжить · карточка":DashboardPolicy.limit(c.section,40);
            if(!c.detail.isEmpty())secondary+=" · "+c.detail;
            rows.add(new DeviceSettings.Row(c.title,secondary,"widget:mediaCard:"+generation+":"+pkg+":"+i));
            }
        }
    }
    synchronized boolean apply(String action) {
        if(action.equals("refresh")){refresh(true);return permitted();}
        if(action.equals("permission")){
            if(!enabled||!optedIn||!foreground)return false;
            host.runOnUiThread(()->{if(!host.isFinishing()&&!host.isDestroyed()&&host.checkSelfPermission(MediaShelf.PERMISSION)!=PackageManager.PERMISSION_GRANTED)
                host.requestPermissions(new String[]{MediaShelf.PERMISSION},REQUEST_MEDIA);});return true;
        }
        if(action.startsWith("open:"))return MediaShelf.openApp(host,action.substring(5));
        if(action.startsWith("card:")&&permitted()){
            try {
                String[] parts=action.substring(5).split(":",-1);
                if(parts.length!=3||Integer.parseInt(parts[0])!=generation)return false;
                MediaShelf.Result r=parts[1].equals(MediaShelf.YOUTUBE)?youtube:parts[1].equals(MediaShelf.LAMPA)?lampa:null;
                int i=Integer.parseInt(parts[2]);
                return r!=null&&i>=0&&i<r.cards.length&&MediaShelf.openCard(host,r.cards[i]);
            }catch(RuntimeException invalid){return false;}
        }
        return false;
    }
    synchronized void close(){closed=true;clear();worker.shutdownNow();}
}
