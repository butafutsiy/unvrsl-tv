package com.altvos;

import android.content.pm.PackageManager;
import android.os.CancellationSignal;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ArrayBlockingQueue;

/** Native media desktop and opt-in Android TV metadata for the shelf and widget. */
final class MediaShelfPanel {
    static final int REQUEST_MEDIA = 46;
    private static final long REFRESH_MS = 60_000L;
    private static final int PROVIDERS=MediaShelf.PACKAGES.length, CARDS_PER_ROW=2;
    private final LauncherActivity host;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(1),new ThreadPoolExecutor.DiscardOldestPolicy());
    // Bound artwork decoding to two workers; one slow CDN cannot block every service.
    private final java.util.concurrent.ExecutorService otherCovers=java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean foreground, optedIn, enabled, desktop, closed, lastGrant, sourcesReady;
    private long checkedAt = -1;
    private int generation, desktopRevision;
    private CancellationSignal running;
    private MediaShelf.Result[] results=new MediaShelf.Result[PROVIDERS];
    private boolean[] installed=new boolean[PROVIDERS];
    private String[] packages=MediaShelf.PACKAGES.clone();
    private int[][] logos=new int[PROVIDERS][];
    private int[][] art=new int[PROVIDERS*CARDS_PER_ROW][];
    // Only covers from the bounded editorial catalogue survive a foreground change.
    private final java.util.Map<String,int[]> collectionArt=new java.util.HashMap<>();
    private MediaShelf.Card widgetThumb;
    private int[] widgetArt;
    private DashboardWidgets.Card cachedCard;
    private int cachedGeneration=-1, cachedMode=-1;
    private String cachedState="";
    /** Fixed 4x3 geometry: provider shortcut + max two real provider entries. */
    static final class DesktopEntry {
        final String title,detail,action;
        final int[] pixels;
        final int imageKey;
        DesktopEntry(String title,String detail,String action,int[] pixels){
            this.title=title;this.detail=detail;this.action=action;this.pixels=pixels;this.imageKey=pixels==null?0:System.identityHashCode(pixels);
        }
    }
    MediaShelfPanel(LauncherActivity host) { this.host=host; }
    private int pinned;
    synchronized void configure(boolean visible,boolean consent,boolean active,boolean mediaDesktop,int mask) {
        boolean grant=host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;
        if(pinned==mask&&enabled==visible && optedIn==consent && foreground==active && desktop==mediaDesktop && lastGrant==grant)return;
        if(lastGrant!=grant||optedIn!=consent)java.util.Arrays.fill(offsets,0);
        pinned=mask;enabled=visible;optedIn=consent;foreground=active;desktop=mediaDesktop;lastGrant=grant;
        clear();
    }
    private boolean permitted(){return !closed&&foreground&&enabled&&optedIn&&host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;}
    private void clear(){coversPending=false;if(running!=null)running.cancel();running=null;worker.getQueue().clear();
        sourcesReady=false;results=new MediaShelf.Result[PROVIDERS];installed=new boolean[PROVIDERS];packages=MediaShelf.PACKAGES.clone();logos=new int[PROVIDERS][];
        art=new int[PROVIDERS*CARDS_PER_ROW][];widgetThumb=null;widgetArt=null;checkedAt=-1;generation++;desktopRevision++;cachedCard=null;cachedState="";}
    synchronized void refresh(boolean forced) {
        boolean grant=host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;
        if(lastGrant!=grant){java.util.Arrays.fill(offsets,0);lastGrant=grant;clear();}
        if(closed||!foreground||!enabled||(!desktop&&pinned==0&&mode()==1&&!permitted()))return;
        long now=SystemClock.elapsedRealtime();
        if(running!=null||checkedAt>=0&&now-checkedAt<(forced?3000:REFRESH_MS))return;
        int policy=sourcePolicy();
        CancellationSignal signal=new CancellationSignal();running=signal;checkedAt=now;
        boolean readMetadata=permitted(),showArt=desktop;int requested=pinned;
        MediaShelf.Result[] previous=results;int[][] previousArt=art.clone();
        int[][] priorSlots=new int[PROVIDERS][];
        for(int p=0;p<PROVIDERS;p++)priorSlots[p]=displayIndices(previous[p]);
        MediaShelf.Card previousThumb=widgetThumb;int[] previousWidgetArt=widgetArt;int widgetChoice=mode();
        worker.execute(()->{
            MediaShelf.Result[] loaded=new MediaShelf.Result[PROVIDERS];
            boolean[] apps=new boolean[PROVIDERS];int[][] icons=new int[PROVIDERS][];String[] actual=MediaShelf.PACKAGES.clone();
            try{
                for(int i=0;i<PROVIDERS&&!signal.isCanceled();i++){
                    String pkg=MediaShelf.installedPackage(host,i);actual[i]=pkg;apps[i]=MediaShelf.installed(host,pkg);
                    if(showArt&&apps[i])icons[i]=MediaDesktopArtwork.icon(host,pkg);
                    if(!readMetadata&&policy!=2&&apps[i]&&(showArt||(requested&(1<<i))!=0||widgetChoice!=1))loaded[i]=MediaShelf.withCollection(host,pkg,null);
                }
                if(readMetadata){
                    for(int i=0;i<PROVIDERS&&!signal.isCanceled();i++){
                        MediaShelf.Result published=MediaShelf.query(host,actual[i],signal);
                        boolean include=policy==1||(policy==0&&published.cards.length==0);
                        loaded[i]=include&&apps[i]&&(showArt||(requested&(1<<i))!=0||widgetChoice!=1)
                            ?MediaShelf.withCollection(host,actual[i],published):published;
                    }
                }
                ArrayList<MediaShelf.Card> widgetCards=!showArt?selectionFrom(loaded,widgetChoice):new ArrayList<>();
                MediaShelf.Card newThumb=widgetCards.isEmpty()?null:widgetCards.get(0);
                synchronized(this){
                    if(running!=signal||signal.isCanceled()||!foreground||readMetadata&&!permitted())return;
                    for(int p=0;p<PROVIDERS;p++)offsets[p]=loaded[p]==null?0:Math.min(offsets[p],Math.max(0,loaded[p].cards.length-CARDS_PER_ROW));
                    results=loaded;installed=apps;packages=actual;logos=icons;sourcesReady=true;art=new int[PROVIDERS*CARDS_PER_ROW][];
                    widgetThumb=newThumb;widgetArt=newThumb!=null&&previousThumb!=null&&newThumb.stableKey().equals(previousThumb.stableKey())&&sameArtwork(newThumb,previousThumb)?previousWidgetArt:null;
                    if(showArt||requested!=0)for(int p=0;p<PROVIDERS;p++){
                        int[] oldIndices=priorSlots[p],newIndices=displayIndices(loaded[p]);
                        for(int j=0;j<CARDS_PER_ROW;j++)if(newIndices[j]>=0){
                            MediaShelf.Card next=loaded[p].cards[newIndices[j]];
                            if(next.kind==MediaShelf.Kind.COLLECTION)
                                art[p*CARDS_PER_ROW+j]=collectionArt.get(next.artworkUri);
                            for(int k=0;k<CARDS_PER_ROW;k++)if(oldIndices[k]>=0){
                                MediaShelf.Card before=previous[p].cards[oldIndices[k]];
                                if(previousArt[p*CARDS_PER_ROW+k]!=null&&before.stableKey().equals(next.stableKey())&&sameArtwork(before,next))art[p*CARDS_PER_ROW+j]=previousArt[p*CARDS_PER_ROW+k];
                            }
                        }
                    }
                    generation++;desktopRevision++;cachedCard=null;
                }
                if(!showArt&&newThumb!=null){
                    boolean needed;
                    synchronized(this){needed=running==signal&&canShow(newThumb)&&widgetArt==null;}
                    if(needed){int[] pixels=MediaDesktopArtwork.thumbnail(host,newThumb,signal);
                        synchronized(this){if(running==signal&&canShow(newThumb)&&!signal.isCanceled()&&pixels!=null)widgetArt=pixels;}}
                }
                if(showArt||requested!=0)loadVisible(signal);
            }catch(RuntimeException unavailable){}finally{
                finish(signal);
            }
        });
    }
    private static boolean sameArtwork(MediaShelf.Card first,MediaShelf.Card second){
        return first.artworkUri.equals(second.artworkUri)
                &&first.alternateArtworkUri.equals(second.alternateArtworkUri);
    }
    private static final String[] SOURCES={"Из приложений в приоритете","Приложения и подборки","Только из приложений"};
    private int sourcePolicy(){return Math.floorMod(host.getSharedPreferences("unvrsl_dashboard_v1",0).getInt("media_sources",0),SOURCES.length);}
    synchronized boolean changeSources(int direction){
        host.getSharedPreferences("unvrsl_dashboard_v1",0).edit().putInt("media_sources",
                Math.floorMod(sourcePolicy()+(direction<0?-1:1),SOURCES.length)).apply();
        java.util.Arrays.fill(offsets,0);
        clear();refresh(false);return true;
    }
    private static final String[] MODES={"Подборка","Продолжить просмотр","YouTube","LAMPA","VK Видео","RUTUBE"};
    private int mode(){return Math.max(0,Math.min(MODES.length-1,host.getSharedPreferences("unvrsl_dashboard_v1",0).getInt("media_widget_mode",0)));}
    synchronized boolean changeMode(int direction){
        host.getSharedPreferences("unvrsl_dashboard_v1",0).edit().putInt("media_widget_mode",
            Math.floorMod(mode()+(direction<0?-1:1),MODES.length)).apply();
        if(!desktop){clear();refresh(false);}
        return true;
    }
    synchronized String heading(){return MODES[mode()];}
    private boolean canShow(MediaShelf.Card item){
        return item!=null&&foreground&&enabled&&!closed&&(item.kind==MediaShelf.Kind.COLLECTION||permitted());
    }
    private ArrayList<MediaShelf.Card> selection(int choice){
        ArrayList<MediaShelf.Card> list=selectionFrom(results,choice);
        list.removeIf(item->!canShow(item));
        return list;
    }
    private static ArrayList<MediaShelf.Card> selectionFrom(MediaShelf.Result[] loaded,int choice){
        ArrayList<MediaShelf.Card> cards=new ArrayList<>();
        // Provider-specific selection leads with its recommendations. The
        // dedicated Continue mode includes only actually published Watch Next.
        MediaShelf.Kind[] order=choice>=2?new MediaShelf.Kind[]{MediaShelf.Kind.RECOMMENDATION,MediaShelf.Kind.CONTINUE,MediaShelf.Kind.COLLECTION}:new MediaShelf.Kind[]{MediaShelf.Kind.CONTINUE,MediaShelf.Kind.RECOMMENDATION,MediaShelf.Kind.COLLECTION};
        for(MediaShelf.Kind kind:order){
            if(choice==1&&kind!=MediaShelf.Kind.CONTINUE)continue;
            for(int index=0;index<12;index++)for(int p=0;p<PROVIDERS;p++){
                if(choice>=2&&choice-2!=p||loaded[p]==null)continue;
                int matched=0;for(MediaShelf.Card c:loaded[p].cards)if(c.kind==kind&&matched++==index){cards.add(c);break;}
            }
        }
        return cards;
    }
    private static String source(MediaShelf.Card c){return MediaShelf.name(c.packageName);}
    synchronized DashboardWidgets.Card snapshot() {
        refresh(false);
        int choice=mode();boolean allowed=permitted();
        String state=!enabled||!optedIn?"Настроить доступ":
            !allowed?(foreground?"Нужен доступ Android":"Открыть медиа"):
            running!=null&&results[0]==null?"Загрузка…":"";
        if(allowed&&cachedCard!=null&&cachedGeneration==generation&&cachedMode==choice&&cachedState.equals(state))return cachedCard;
        ArrayList<MediaShelf.Card> cards=selection(choice);
        String value=choice>=2?MODES[choice]:"YouTube и LAMPA";
        String detail=state;ArrayList<String> lines=new ArrayList<>();
        if(!cards.isEmpty()){
            MediaShelf.Card first=cards.get(0);value=DashboardPolicy.limit(first.title,120);
            detail=(first.kind==MediaShelf.Kind.CONTINUE?"Продолжить · ":first.kind==MediaShelf.Kind.COLLECTION?"Подборка · ":"")+source(first)+" · OK";
            for(int i=1;i<Math.min(3,cards.size());i++){
                MediaShelf.Card c=cards.get(i);lines.add(source(c)+" · "+DashboardPolicy.limit(c.title,72));
            }
        } else if(detail.isEmpty())detail=choice==1?"Нет доступных просмотров":"Нет опубликованных карточек";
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
    private final int[] offsets=new int[PROVIDERS];
    private boolean coversPending;
    private synchronized int[] displayIndices(MediaShelf.Result result){
        if(result==null)return new int[]{-1,-1};
        int provider=MediaShelf.providerIndex(result.packageName);
        int rec=-1, next=-1;
        for(int i=0;i<result.cards.length;i++){
            MediaShelf.Kind kind=result.cards[i].kind;
            if(rec<0&&kind==MediaShelf.Kind.RECOMMENDATION)rec=i;
            if(next<0&&kind==MediaShelf.Kind.CONTINUE)next=i;
        }
        return MediaWindow.visible(result.cards.length,offsets[provider],rec,next);
    }
    synchronized boolean scroll(int provider,int step){
        if(!desktop||!enabled||!foreground||closed||provider<0||provider>=PROVIDERS
                ||(step!=-1&&step!=1)||results[provider]==null||!sourcesReady)return false;
        MediaShelf.Result row=results[provider];
        int max=Math.max(0,row.cards.length-CARDS_PER_ROW);
        int start=Math.min(offsets[provider],max);
        if(start+step<0||start+step>max)return false;
        int from=provider*CARDS_PER_ROW;
        offsets[provider]=start+step;
        int entering=step>0?1:0;
        art[from+1-entering]=art[from+entering];
        MediaShelf.Card item=row.cards[displayIndices(row)[entering]];
        art[from+entering]=item.kind==MediaShelf.Kind.COLLECTION?collectionArt.get(item.artworkUri):null;
        desktopRevision++;
        if(art[from+entering]==null){
            coversPending=true;
            if(running==null)startCovers();
        }
        return true;
    }
    private void startCovers(){
        CancellationSignal signal=new CancellationSignal();
        running=signal;
        worker.execute(()->{try{loadVisible(signal);}finally{finish(signal);}});
    }
    private synchronized void finish(CancellationSignal signal){
        if(running!=signal)return;
        running=null;desktopRevision++;
        if(coversPending&&desktop&&foreground&&!closed)startCovers();
    }
    private void loadVisible(CancellationSignal signal){
        synchronized(this){if(signal!=running)return;coversPending=false;}
        java.util.concurrent.Future<?> other=otherCovers.submit(()->loadRange(signal,2,PROVIDERS));
        try {
            loadRange(signal,0,2);
            other.get();
        } catch(InterruptedException stopped){Thread.currentThread().interrupt();}
        catch(java.util.concurrent.ExecutionException unavailable){/* keep partial results */}
        finally{if(!other.isDone())other.cancel(true);}
    }
    private void loadRange(CancellationSignal signal,int from,int end){
        for(int j=0;j<CARDS_PER_ROW;j++)for(int p=from;p<end;p++){
            MediaShelf.Card card;
            int slot=p*CARDS_PER_ROW+j;
            synchronized(this){
                if(signal!=running||signal.isCanceled())return;
                if(!desktop&&(j!=0||(pinned&(1<<p))==0))continue;
                int index=displayIndices(results[p])[j];
                if(index<0||art[slot]!=null)continue;
                card=results[p].cards[index];
                if(!canShow(card))continue;
            }
            int[] pixels=MediaDesktopArtwork.thumbnail(host,card,signal);
            synchronized(this){
                if(signal!=running||signal.isCanceled())return;
                if(pixels==null||!canShow(card))continue;
                if(card.kind==MediaShelf.Kind.COLLECTION)collectionArt.put(card.artworkUri,pixels);
                int[] visible=displayIndices(results[p]);
                for(int k=0;k<visible.length;k++)if(visible[k]>=0&&results[p].cards[visible[k]]==card){
                    art[p*CARDS_PER_ROW+k]=pixels;
                    desktopRevision++;
                }
            }
        }
    }
    private MediaShelf.Card firstVisible(int p){
        int index=displayIndices(results[p])[0];
        return index<0?null:results[p].cards[index];
    }
    synchronized DashboardWidgets.Card providerCard(String id,int p){
        refresh(false);
        MediaShelf.Card card=firstVisible(p);
        if(!canShow(card))return new DashboardWidgets.Card(id,MediaShelf.NAMES[p],
                !sourcesReady?"Загрузка…":installed[p]?"Открыть сервис":"Не установлено",
                installed[p]?"Открыть приложение":"Настройки","","",1,0,0);
        String detail=card.kind==MediaShelf.Kind.CONTINUE?"Продолжить просмотр":
                card.kind==MediaShelf.Kind.COLLECTION?"Подборка · "+card.section:card.section;
        DashboardWidgets.Card row=new DashboardWidgets.Card(id,MediaShelf.NAMES[p],card.title,detail,"","",1,0,0);
        row.providerArt=art[p*CARDS_PER_ROW];
        row.providerKey=System.identityHashCode(row.providerArt);
        return row;
    }
    synchronized boolean openProvider(int p){
        refresh(false);
        if(!foreground||closed||desktop||(pinned&(1<<p))==0)return false;
        MediaShelf.Card card=firstVisible(p);
        return canShow(card)?MediaShelf.openCard(host,card):installed[p]&&MediaShelf.openApp(host,packages[p]);
    }
    synchronized boolean openSelectedWidget(){
        if(desktop)return false;
        ArrayList<MediaShelf.Card> cards=selection(mode());
        return !cards.isEmpty()&&MediaShelf.openCard(host,cards.get(0));
    }
    synchronized String widgetArtKey(){refresh(false);return canShow(widgetThumb)&&!desktop&&widgetArt!=null?Integer.toString(System.identityHashCode(widgetArt)):"";}
    synchronized int[] widgetArtPixels(){return canShow(widgetThumb)&&!desktop?widgetArt:null;}
    // Low bit enables a short-lived UI timer only while media work is pending.
    synchronized int desktopRevision(){
        refresh(false);
        return ((desktopRevision & 0x3fffffff)<<1) | (running==null?0:1);
    }
    synchronized DesktopEntry[] desktopRows(){
        refresh(false);
        if(!desktop||!foreground||closed)return new DesktopEntry[0];
        DesktopEntry[] rows=new DesktopEntry[PROVIDERS*(CARDS_PER_ROW+1)];
        for(int p=0;p<PROVIDERS;p++){
            int offset=p*(CARDS_PER_ROW+1);String pkg=packages[p];
            MediaShelf.Result result=results[p];
            String status=!sourcesReady?"Загрузка…":!installed[p]?"Не установлено":
                result==null||result.cards.length==0?"Открыть сервис ›":
                result.cards[0].kind==MediaShelf.Kind.COLLECTION?"Подборка":"Из приложения";
            if(result!=null&&result.cards.length>2){
                int first=Math.min(offsets[p],result.cards.length-2)+1;
                status=(result.cards[first-1].kind==MediaShelf.Kind.COLLECTION?"Подборка":"Из ТВ")+" · "+result.cards.length;
            }
            String action=installed[p]&&(result==null||result.cards.length==0)
                    ?"widget:mediaOpen:"+pkg:"media:collection:"+p;
            rows[offset]=new DesktopEntry(MediaShelf.NAMES[p],status,action,logos[p]);
            int[] indices=displayIndices(result);
            for(int j=0;j<CARDS_PER_ROW;j++){
                int index=indices[j];
                if(result!=null&&index>=0){
                    MediaShelf.Card c=result.cards[index];
                    String detail=c.kind==MediaShelf.Kind.CONTINUE?(c.detail.isEmpty()?"Продолжить":"Продолжить · "+c.detail):
                        c.kind==MediaShelf.Kind.COLLECTION?"Подборка · "+c.detail:"Из приложения · "+c.section;
                    rows[offset+j+1]=new DesktopEntry(c.title,detail,"widget:mediaCard:"+generation+":"+pkg+":"+index,art[p*CARDS_PER_ROW+j]);
                }else rows[offset+j+1]=new DesktopEntry("","","",null);
            }
        }
        return rows;
    }
    synchronized DeviceSettings.Row[] collectionRows(int provider) {
        refresh(false);
        if (!desktop || !foreground || closed) return new DeviceSettings.Row[0];
        ArrayList<DeviceSettings.Row> rows = new ArrayList<>();
        String pkg = packages[provider];
        if (!installed[provider]) {
            rows.add(new DeviceSettings.Row(MediaShelf.NAMES[provider], sourcesReady ? "Не установлено" : "Загрузка…", ""));
            return rows.toArray(new DeviceSettings.Row[0]);
        }
        rows.add(new DeviceSettings.Row("Открыть " + MediaShelf.NAMES[provider], "", "widget:mediaOpen:" + pkg));
        MediaShelf.Result result = results[provider];
        if (result == null) return rows.toArray(new DeviceSettings.Row[0]);
        boolean privateCards = permitted();
        for (int i = 0; i < result.cards.length; i++) {
            MediaShelf.Card card = result.cards[i];
            if (card.kind != MediaShelf.Kind.COLLECTION && !privateCards) continue;
            String group = card.kind == MediaShelf.Kind.CONTINUE ? "Продолжить" : card.section;
            if (!card.detail.isEmpty()) group += " · " + card.detail;
            rows.add(new DeviceSettings.Row(card.title, group, "widget:mediaCard:" + generation + ":" + pkg + ":" + i));
        }
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    synchronized DeviceSettings.Row[] rows(boolean consent) {
        refresh(false);
        boolean granted=host.checkSelfPermission(MediaShelf.PERMISSION)==PackageManager.PERMISSION_GRANTED;
        ArrayList<DeviceSettings.Row> rows=new ArrayList<>();
        if(!desktop)rows.add(new DeviceSettings.Row("Что показывать · источник",MODES[mode()],"widget:mediaMode"));
        rows.add(new DeviceSettings.Row(desktop?"Карточки Android TV":"Доступ к рекомендациям",consent?(granted?"Вкл.":"Нужен доступ"):"Выкл.","widget:mediaConsent"));
        if (desktop) rows.add(new DeviceSettings.Row("Источники",SOURCES[sourcePolicy()], "widget:mediaSources"));
        else rows.add(new DeviceSettings.Row("Персональная лента YouTube","В приложении", ""));
        if(consent&&!granted)rows.add(new DeviceSettings.Row("Разрешить доступ Android","","widget:mediaPermission"));
        if(desktop||permitted())rows.add(new DeviceSettings.Row("Обновить",running!=null?"Загрузка…":"","widget:mediaRefresh"));
        for (int p = 0; p < PROVIDERS; p++) {
            if (desktop) {
                int count=0;
                if(permitted()&&results[p]!=null)for(MediaShelf.Card item:results[p].cards)
                    if(item.kind!=MediaShelf.Kind.COLLECTION)count++;
                String label=!sourcesReady?"Загрузка…":!installed[p]?"Не установлено":count>0?"Из приложения · "+count:
                    !permitted()?"Нет доступа к Android TV":"Нет карточек от приложения";
                rows.add(new DeviceSettings.Row(MediaShelf.NAMES[p],label,"page:widgets-media-"+p));
            }
            else append(rows, p, permitted() ? results[p] : null);
        }
        return rows.toArray(new DeviceSettings.Row[0]);
    }
    private void append(ArrayList<DeviceSettings.Row> rows,int p,MediaShelf.Result result){
        String pkg=MediaShelf.installedPackage(host,p);boolean appInstalled=MediaShelf.installed(host,pkg);
        String status=!appInstalled?"Не установлено":!permitted()?"Открыть приложение":label(result);
        rows.add(new DeviceSettings.Row(MediaShelf.NAMES[p],status,appInstalled?"widget:mediaOpen:"+pkg:""));
        if(result==null||!pkg.equals(result.packageName)||!permitted()||!desktop&&mode()>=2&&p!=mode()-2)return;
        for(int i=0;i<result.cards.length;i++){
            MediaShelf.Card c=result.cards[i];if(!desktop&&mode()==1&&c.kind!=MediaShelf.Kind.CONTINUE)continue;
            String secondary=c.kind==MediaShelf.Kind.CONTINUE?"Продолжить · карточка":DashboardPolicy.limit(c.section,40);
            if(!c.detail.isEmpty())secondary+=" · "+c.detail;
            rows.add(new DeviceSettings.Row(c.title,secondary,"widget:mediaCard:"+generation+":"+pkg+":"+i));
        }
    }
    synchronized boolean apply(String action) {
        if(action.equals("refresh")){refresh(true);return enabled&&foreground;}
        if(action.equals("permission")){
            if(!enabled||!optedIn||!foreground)return false;
            host.runOnUiThread(()->{if(!host.isFinishing()&&!host.isDestroyed()&&host.checkSelfPermission(MediaShelf.PERMISSION)!=PackageManager.PERMISSION_GRANTED)
                host.requestPermissions(new String[]{MediaShelf.PERMISSION},REQUEST_MEDIA);});return true;
        }
        if(action.startsWith("open:"))return MediaShelf.openApp(host,action.substring(5));
        if(action.startsWith("card:")&&foreground&&enabled&&(desktop||permitted())){
            try {
                String[] parts=action.substring(5).split(":",-1);
                if(parts.length!=3||Integer.parseInt(parts[0])!=generation)return false;
                int p=MediaShelf.providerIndex(parts[1]);MediaShelf.Result r=p>=0?results[p]:null;
                int i=Integer.parseInt(parts[2]);return r!=null&&r.packageName.equals(parts[1])&&i>=0&&i<r.cards.length
                    &&(r.cards[i].kind==MediaShelf.Kind.COLLECTION||permitted())
                    &&MediaShelf.openCard(host,r.cards[i]);
            }catch(RuntimeException invalid){return false;}
        }
        return false;
    }
    synchronized void close(){closed=true;clear();worker.shutdownNow();otherCovers.shutdownNow();}
}
