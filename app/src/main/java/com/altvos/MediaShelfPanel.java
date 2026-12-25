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
    MediaShelfPanel(LauncherActivity host) { this.host=host; }
    synchronized void configure(boolean visible,boolean consent,boolean active) {
        if(enabled==visible && optedIn==consent && foreground==active)return;
        enabled=visible;optedIn=consent;foreground=active;
        if(!permitted()) clear();
    }
    private boolean permitted(){return !closed&&foreground&&enabled&&optedIn&&host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;}
    private void clear(){if(running!=null)running.cancel();running=null;youtube=null;lampa=null;checkedAt=-1;generation++;}
    synchronized void refresh(boolean forced) {
        if(!permitted()){if(youtube!=null||lampa!=null||running!=null)clear();return;}
        long now=SystemClock.elapsedRealtime();
        if(running!=null||checkedAt>=0&&now-checkedAt<(forced?3000:REFRESH_MS))return;
        CancellationSignal signal=new CancellationSignal();running=signal;checkedAt=now;
        worker.execute(()->{
            MediaShelf.Result y=null,l=null;
            try{y=MediaShelf.query(host,MediaShelf.YOUTUBE,signal);l=MediaShelf.query(host,MediaShelf.LAMPA,signal);}
            catch(RuntimeException unavailable){}finally{
                synchronized(this){
                    if(running==signal){running=null;
                        if(permitted()&&!signal.isCanceled()){youtube=y;lampa=l;generation++;}
                    }
                }
            }
        });
    }
    synchronized String firstTitle() {
        refresh(false);
        if(!permitted())return "YouTube и LAMPA";
        for(MediaShelf.Result r:new MediaShelf.Result[]{youtube,lampa})if(r!=null&&r.cards.length>0)return DashboardPolicy.limit(r.cards[0].title,120);
        return "YouTube и LAMPA";
    }
    synchronized String summary() {
        if(!enabled||!optedIn)return "Открыть медиа";
        if(host.checkSelfPermission(MediaShelf.PERMISSION)!=PackageManager.PERMISSION_GRANTED)return "Нужен доступ";
        if(running!=null&&youtube==null&&lampa==null)return "Загрузка…";
        if(!permitted())return "Открыть медиа";
        int count=(youtube==null?0:youtube.cards.length)+(lampa==null?0:lampa.cards.length);
        return count>0?count+" карточек · OK":"Нет доступных карточек";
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
        if(result==null||!permitted())return;
        for(int i=0;i<result.cards.length;i++){
            MediaShelf.Card c=result.cards[i];
            String secondary=c.kind==MediaShelf.Kind.CONTINUE?"Продолжить · карточка":DashboardPolicy.limit(c.section,40);
            if(!c.detail.isEmpty())secondary+=" · "+c.detail;
            rows.add(new DeviceSettings.Row(c.title,secondary,"widget:mediaCard:"+generation+":"+pkg+":"+i));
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
