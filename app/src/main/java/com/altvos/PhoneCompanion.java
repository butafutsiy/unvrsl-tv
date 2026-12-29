package com.altvos;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import io.nayuki.qrcodegen.QrCode;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Explicit, revocable, local-only access to the launcher. No external controls or OS injection. */
final class PhoneCompanion {
    private final LauncherActivity host;
    private final AtomicInteger command = new AtomicInteger(0);
    private final AtomicBoolean opened = new AtomicBoolean();
    private volatile Listener listener;
    private volatile boolean resumed, homeReady;
    private AlertDialog pairDialog;
    private volatile long lastCommand, lastUpload;
    // One bounded, authenticated render-thread request at a time. HTTP workers
    // never mutate catalogue order/favorites or touch native UI objects.
    private CatalogueRequest catalogue;
    private long catalogueSequence;
    private final class CatalogueRequest {
        final long id=++catalogueSequence, deadline=now()+3500;
        final Listener owner; final boolean write; final String draft;
        final CountDownLatch ready=new CountDownLatch(1);
        boolean claimed,committed,finished;
        int code=409;String result="request cancelled";
        CatalogueRequest(Listener owner,boolean write,String draft){
            this.owner=owner;this.write=write;this.draft=draft;
        }
    }
    private boolean catalogueAllowed(Listener owner){
        return owner!=null&&owner==listener&&owner.state.paired()&&owner.active()
                &&homeReady&&eligibleForeground()&&!host.appearancePreviewActive();
    }
    private void finishCatalogue(CatalogueRequest request,int code,String result){
        if(request==null||request.finished)return;
        request.finished=true;request.code=code;request.result=result==null?"":result;
        if(catalogue==request)catalogue=null;
        request.ready.countDown();
    }
    private void cancelCatalogue(){
        if(catalogue!=null)finishCatalogue(catalogue,409,"request cancelled");
    }
    private boolean catalogueValid(CatalogueRequest request){
        return request!=null&&!request.finished&&now()<request.deadline&&catalogueAllowed(request.owner);
    }
    synchronized String takeCatalogue(){
        CatalogueRequest request=catalogue;
        if(!catalogueValid(request)){cancelCatalogue();return "";}
        if(request.claimed)return "";
        request.claimed=true;
        return request.id+"\n"+(request.write?"W":"R")+"\n"+request.draft;
    }
    // Called ONLY by the native render thread after validating the exact
    // authoritative revision and a complete visible-package permutation.
    synchronized int commitCatalogue(long id,String order,String favorites){
        CatalogueRequest request=catalogue;
        if(!catalogueValid(request)||request.id!=id||!request.claimed||!request.write||request.committed)return 409;
        try{
            host.saveCatalogue(order,favorites); // canonical atomic order/favorites commit
            request.committed=true; return 200;
        }catch(RuntimeException failure){return 500;}
    }
    synchronized void completeCatalogue(long id,int code,String response){
        CatalogueRequest request=catalogue;
        if(request==null||request.id!=id||!request.claimed)return;
        if(!request.committed&&!catalogueValid(request)){
            finishCatalogue(request,409,"request cancelled");return;
        }
        if(request.write&&code==200&&!request.committed){
            finishCatalogue(request,500,"not committed");return;
        }
        finishCatalogue(request,code,response);
    }
    private void catalogueHttp(Listener owner,OutputStream out,boolean write,String draft)throws IOException {
        final CatalogueRequest request;
        synchronized(this){
            if(!catalogueAllowed(owner))throw new PhoneProtocol.BadRequest(409);
            if(catalogue!=null||command.get()!=0)throw new PhoneProtocol.BadRequest(429);
            request=new CatalogueRequest(owner,write,draft);
            catalogue=request;
        }
        // Crucially, release the lock while waiting for the native renderer.
        boolean finished=false;
        try {finished=request.ready.await(4,TimeUnit.SECONDS);}
        catch(InterruptedException stopped){Thread.currentThread().interrupt();}
        int code;String result;
        synchronized(this){
            if(!finished&&!request.finished)finishCatalogue(request,409,"request timed out; reload");
            code=request.code;result=request.result;
        }
        text(out,code,result);
    }

    // A single short-lived draft bound to this paired listener. Every edit
    // consumes its revision, so a stale tab cannot commit another tab's work.
    private volatile Listener editor;
    private long revision,editUntil;
    private boolean layoutChanged;
    synchronized void cancelLayout(){
        if(editor!=null){
            editor=null;
            host.desks.discard();
            host.appearance().cancel();
            layoutChanged=true;
        }
    }
    private synchronized String layout(Listener owner,String raw)throws IOException{
        AppearancePreview stage=host.appearance();
        synchronized(stage){
            if(!homeReady||!foregroundReady()||owner!=listener||!owner.state.paired()||!owner.active()
                    ||catalogue!=null||command.get()!=0)throw new PhoneProtocol.BadRequest(409);
            if(raw.isEmpty()){
                if(stage.active()||editor!=null)throw new PhoneProtocol.BadRequest(409);
                host.desks.discard();
                stage.begin();
                editor=owner;
            }else{
                if(editor!=owner||!stage.active()||now()>=editUntil||!raw.startsWith(revision+" "))
                    throw new PhoneProtocol.BadRequest(412);
                String op=raw.substring(raw.indexOf(' ')+1);
                if(op.equals("apply")||op.equals("cancel")){
                    if(op.equals("apply")){if(!host.desks.commit())throw new PhoneProtocol.BadRequest(409);}
                    else {host.desks.discard();stage.cancel();}
                    editor=null;
                    layoutChanged=true;
                    return "done";
                }
                if(raw.length()>64||!host.dashboard().editPhoneLayout(op))throw new PhoneProtocol.BadRequest(400);
            }
            layoutChanged=true;
            editUntil=now()+120000;
            return host.dashboard().phoneLayout(++revision);
        }
    }
    private final Handler ui=new Handler(Looper.getMainLooper());
    private static long now(){ return SystemClock.elapsedRealtime(); }
    PhoneCompanion(LauncherActivity host){this.host=host;}
    String status(){
        Listener l=listener;
        if(l==null || l.state.expired(now()))return opened.get()?"Запуск…":"Выключено";
        return l.state.paired()?(resumed?"Подключено":"Ожидание главного экрана"):"Сопряжение";
    }
    boolean apply(String action){
        if("stop".equals(action)){host.runOnUiThread(this::stop);return true;}
        if(!"pair".equals(action))return false;
        host.runOnUiThread(this::startConsent);return true;
    }
    synchronized void foreground(boolean value){resumed=value;if(!value){cancelLayout();homeReady=false;command.set(0);cancelCatalogue();}}
    synchronized int takeCommand(boolean home){
        homeReady=home;
        if(editor!=null&&(!home||editor!=listener||now()>=editUntil||!editor.state.paired()
                ||editor.state.expired(now())||!foregroundReady()||!host.appearancePreviewActive()))cancelLayout();
        // Coalesce edits into one render-thread refresh without synthesizing input.
        if(home&&layoutChanged){layoutChanged=false;return 9;}
        Listener l=listener;
        if(l==null||l.state.expired(now())||!home||!eligibleForeground()){
            command.set(0);cancelCatalogue();
            // Negative sentinel is only a native polling cadence hint, not
            // a phone command. Pair/open remains responsive at 100ms.
            return (l==null&&!opened.get()||l!=null&&l.state.expired(now()))?-1:0;
        }
        int direct=command.getAndSet(0);
        if(direct!=0)return direct;
        if(catalogue!=null){
            if(!catalogueValid(catalogue)){cancelCatalogue();return 0;}
            if(!catalogue.claimed)return 8; // native catalogue mailbox, not an input event
        }
        return 0;
    }
    private boolean eligibleForeground(){return foregroundReady()&&!host.appearancePreviewActive();}
    private boolean foregroundReady(){
        return resumed && host.hasWindowFocus() && !host.isFinishing() && !host.isDestroyed()
                && host.getSystemService(PowerManager.class).isInteractive();
    }
    private void startConsent(){
        if(!resumed||host.isFinishing()||host.isDestroyed())return;
        Listener current=listener;
        if(current!=null&&!current.state.expired(now())){
            new AlertDialog.Builder(host).setTitle("Телефон")
                    .setMessage(status()+"\n\nРазорвать текущую сессию?")
                    .setNegativeButton("Назад",null).setPositiveButton("Отключить",(d,w)->stop()).show();
            return;
        }
        if(opened.get())return;
        new AlertDialog.Builder(host).setTitle("Управление с телефона")
            .setMessage("Только в доверенной общей сети Wi-Fi или Ethernet. Локальный HTTP без шифрования; не используйте гостевую или общественную сеть. Телефон не получает доступ к Android или другим устройствам. Сопряжение действует 2 минуты, сессия — до 20 минут.")
            .setNegativeButton("Отмена",null).setPositiveButton("Показать QR",(d,w)->begin()).show();
    }
    private void begin(){
        if(!opened.compareAndSet(false,true))return;
        new Thread(()->{
            Listener l=null;
            try {
                Binding b=Binding.find(host);
                if(b==null)throw new IOException("local network");
                l=new Listener(b);
                synchronized(this){
                    if(!opened.get()||!resumed){l.close();return;}
                    listener=l;lastCommand=lastUpload=0;
                }
                final Listener ready=l;
                host.runOnUiThread(()->showQr(ready));
                l.loop();
            } catch(IOException|RuntimeException error) {
                if(l==null)host.runOnUiThread(()->{
                    if(resumed&&!host.isDestroyed()) new AlertDialog.Builder(host).setTitle("Локальная сеть недоступна")
                    .setMessage("Подключите телевизор и телефон к одной частной сети Wi-Fi или Ethernet и повторите.").setPositiveButton("OK",null).show();
                });
            } finally {
                if(l!=null)l.close();
                synchronized(this){if(listener==l){cancelLayout();listener=null;opened.set(false);command.set(0);}else if(l==null)opened.set(false);}
                final Listener ended=l;
                host.runOnUiThread(()->{
                    if(listener==null && pairDialog!=null && ended!=null) {
                        pairDialog.dismiss(); pairDialog=null;
                    }
                });
            }
        },"unvrsl-phone-listener").start();
    }
    private int dp(int value){return (int)(host.getResources().getDisplayMetrics().density*value+0.5f);}
    private void showQr(Listener l){
        if(listener!=l||!resumed||host.isDestroyed()){stop();return;}
        LinearLayout layout=new LinearLayout(host);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24),dp(10),dp(24),dp(16)); layout.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView picture=new ImageView(host);picture.setImageBitmap(qr(l.url()+"#p="+l.state.pairingToken));
        picture.setContentDescription("QR для подключения телефона");
        layout.addView(picture,new LinearLayout.LayoutParams(dp(220),dp(220)));
        TextView caption=new TextView(host);caption.setText(l.url()+"\nСканируйте камерой телефона. Затем подтвердите запрос здесь.");
        caption.setGravity(Gravity.CENTER);caption.setTextSize(15);caption.setPadding(0,dp(8),0,0);
        layout.addView(caption);
        AlertDialog d=new AlertDialog.Builder(host).setTitle("UNVRSL TV · Телефон")
                .setView(layout).setNegativeButton("Отключить",(x,w)->stop())
                .setPositiveButton("Разрешить",null).create();
        pairDialog=d;d.setOnCancelListener(x->stop());d.setCanceledOnTouchOutside(false);d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(listener==l && l.state.approve(now())){
                pairDialog=null;d.dismiss();
                Toast.makeText(host,"Телефон разрешён. Вернитесь на главный экран для пульта.",Toast.LENGTH_LONG).show();
            }
        });
    }
    private void pairingRequested(Listener l){
        host.runOnUiThread(()->{
            if(listener==l && pairDialog!=null && l.state.pending() && resumed) {
                if(!pairDialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled()){
                    pairDialog.setTitle("Подтвердите подключение телефона");
                    Button button=pairDialog.getButton(AlertDialog.BUTTON_POSITIVE);
                    button.setEnabled(true);button.requestFocus();
                }
            }
        });
    }
    private static Bitmap qr(String value){
        QrCode code=QrCode.encodeText(value,QrCode.Ecc.MEDIUM);
        int n=(code.size+8)*6;
        Bitmap image=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.WHITE);
        Canvas canvas=new Canvas(image);Paint paint=new Paint();paint.setColor(Color.BLACK);paint.setAntiAlias(false);
        for(int y=0;y<code.size;y++)for(int x=0;x<code.size;x++)if(code.getModule(x,y))
            canvas.drawRect((x+4)*6,(y+4)*6,(x+5)*6,(y+5)*6,paint);
        return image;
    }
    synchronized void stop(){
        opened.set(false);command.set(0);cancelCatalogue();cancelLayout();
        Listener l=listener;listener=null;if(l!=null)l.close();
        if(pairDialog!=null){AlertDialog old=pairDialog;pairDialog=null;old.dismiss();}
    }
    void destroy(){stop();}

    /** Only an actual connected local Wi-Fi/Ethernet interface, RFC1918 IPv4. */
    private static final class Binding {
        final Inet4Address address;final int prefix;final Network network;
        Binding(Inet4Address a,int p,Network n){address=a;prefix=p;network=n;}
        private static boolean usable(NetworkCapabilities caps){
            return caps!=null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        }
        static Binding find(Context c){
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            Network active=cm.getActiveNetwork();Binding separate=null;
            for(Network n:cm.getAllNetworks()){
                if(!usable(cm.getNetworkCapabilities(n)))continue;
                LinkProperties props=cm.getLinkProperties(n);
                if(props==null)continue;
                for(LinkAddress a:props.getLinkAddresses()){
                    if(!PhoneProtocol.privateIpv4(a.getAddress())||a.getPrefixLength()<8||a.getPrefixLength()>30)continue;
                    Binding b=new Binding((Inet4Address)a.getAddress(),a.getPrefixLength(),n);
                    if(n.equals(active))return b;
                    if(separate!=null)return null; // ambiguous local interfaces
                    separate=b;
                }
            }
            return separate;
        }
        boolean current(Context c){
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            if(!usable(cm.getNetworkCapabilities(network)))return false;
            LinkProperties props=cm.getLinkProperties(network);
            if(props!=null)for(LinkAddress a:props.getLinkAddresses())
                if(address.equals(a.getAddress())&&prefix==a.getPrefixLength())return true;
            return false;
        }
    }

    private final class Listener {
        final Binding binding;final ServerSocket socket;
        final PhoneProtocol.Session state=new PhoneProtocol.Session(now());
        final Set<Socket> clients=ConcurrentHashMap.newKeySet();
        final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(4));
        final Map<String,long[]> ingress=new HashMap<>();
        final String authority;
        Listener(Binding b)throws IOException{
            binding=b;socket=new ServerSocket();
            try { socket.bind(new InetSocketAddress(b.address,0),4); socket.setSoTimeout(1000); }
            catch(IOException | RuntimeException error){try{socket.close();}catch(IOException ignored){}throw error;}
            authority=b.address.getHostAddress()+":"+socket.getLocalPort();
        }
        String url(){return "http://"+authority+"/";}
        boolean active(){return listener==this && opened.get()&&!state.expired(now())&&binding.current(host)
                && host.getSystemService(PowerManager.class).isInteractive();}
        boolean admit(String peer){
            long t=now();
            ingress.entrySet().removeIf(x->t-x.getValue()[0]>10000);
            long[] budget=ingress.get(peer);
            if(budget==null){
                if(ingress.size()>=16)return false;
                budget=new long[]{t,0};ingress.put(peer,budget);
            }
            return ++budget[1]<=70;
        }
        void loop()throws IOException{
            while(active()){
                try {
                    Socket c=socket.accept();String peer=c.getInetAddress().getHostAddress();
                    if(!PhoneProtocol.sameSubnet(binding.address,c.getInetAddress(),binding.prefix)||!admit(peer)){c.close();continue;}
                    c.setSoTimeout(2500);clients.add(c);
                    try{workers.execute(()->serve(c,peer));}
                    catch(RejectedExecutionException full){clients.remove(c);c.close();}
                } catch(SocketTimeoutException wait){ }
            }
        }
        void close(){
            synchronized(PhoneCompanion.this){
                if(editor==this)cancelLayout();
                state.revoke();
                if(catalogue!=null&&catalogue.owner==this)cancelCatalogue();
            }
            try{socket.close();}catch(IOException ignored){}
            for(Socket c:clients)try{c.close();}catch(IOException ignored){}
            clients.clear();workers.shutdownNow();
        }
        void serve(Socket client,String peer){
            try(Socket c=client){
                InputStream in=new BufferedInputStream(c.getInputStream());
                OutputStream out=c.getOutputStream();
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
                try {
                    if(!active())throw new PhoneProtocol.BadRequest(403);
                    PhoneProtocol.Request r=PhoneProtocol.read(in,deadline);r.verify(authority);
                    if("GET".equals(r.method)){
                        switch(r.path){
                            case "/": asset(out,"index.html","text/html; charset=utf-8");return;
                            case "/style.css": asset(out,"style.css","text/css; charset=utf-8");return;
                            case "/app.js": asset(out,"app.js","application/javascript; charset=utf-8");return;
                            default: throw new PhoneProtocol.BadRequest(404);
                        }
                    }
                    if("/api/pair".equals(r.path)){
                        if(r.length!=0 || !resumed || !state.rate(now()))throw new PhoneProtocol.BadRequest(403);
                        String answer=state.pair(peer,r.bearer(),now());
                        if(PhoneProtocol.DENIED.equals(answer))throw new PhoneProtocol.BadRequest(403);
                        if(PhoneProtocol.PENDING.equals(answer))pairingRequested(this);
                        text(out,200,answer);return;
                    }
                    if(!state.auth(peer,r.bearer(),now()))throw new PhoneProtocol.BadRequest(403);
                    if(!state.rate(now()))throw new PhoneProtocol.BadRequest(429);
                    if("/api/status".equals(r.path)){
                        if(r.length!=0)throw new PhoneProtocol.BadRequest(400);
                        text(out,200,foregroundReady()&&(editor==this||!host.appearancePreviewActive())?"ready":"wait");return;
                    }
                    if("/api/close".equals(r.path)){
                        if(r.length!=0)throw new PhoneProtocol.BadRequest(400);
                        synchronized(PhoneCompanion.this){
                            state.revoke();
                            if(catalogue!=null&&catalogue.owner==this)cancelCatalogue();
                        }
                        text(out,200,"closed");
                        host.runOnUiThread(()->{if(listener==this)stop();});
                        return;
                    }
                    if("/api/layout".equals(r.path)){
                        if(r.length>64||!isText(r.header("content-type")))throw new PhoneProtocol.BadRequest(400);
                        String raw=decode(PhoneProtocol.body(in,r.length,64,System.nanoTime()+TimeUnit.SECONDS.toNanos(5)));
                        text(out,200,layout(this,raw));return;
                    }
                    if(!eligibleForeground())throw new PhoneProtocol.BadRequest(409);
                    final boolean imageUpload=r.path.equals("/api/wallpaper")||r.path.equals("/api/avatar");
                    int limit=imageUpload?PhoneProtocol.MAX_IMAGE:
                            r.path.equals("/api/save-catalogue")?PhoneCataloguePolicy.MAX_BYTES:PhoneProtocol.MAX_TEXT;
                    byte[] data=PhoneProtocol.body(in,r.length,limit,
                            System.nanoTime()+TimeUnit.SECONDS.toNanos(imageUpload?18:5));
                    applyRequest(out,r,data);
                }catch(PhoneProtocol.BadRequest bad){text(out,bad.code,"request rejected");}
                catch(IOException|RuntimeException|OutOfMemoryError bad){text(out,400,"request rejected");}
            }catch(IOException ignored){}finally{clients.remove(client);}
        }
        void asset(OutputStream out,String name,String type)throws IOException{
            try(InputStream in=host.getAssets().open("phone/"+name)){
                ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;
                while((n=in.read(b))>0){data.write(b,0,n);if(data.size()>65536)throw new IOException();}
                send(out,200,type,data.toByteArray());
            }
        }
        void applyRequest(OutputStream out,PhoneProtocol.Request r,byte[] data)throws IOException{
            if(!active()||!eligibleForeground())throw new PhoneProtocol.BadRequest(409);
            if("/api/wallpaper".equals(r.path)||"/api/avatar".equals(r.path)){
                final boolean avatar="/api/avatar".equals(r.path);
                synchronized(PhoneCompanion.this){
                    if(avatar&&(!homeReady||host.appearancePreviewActive()))throw new PhoneProtocol.BadRequest(409);
                    if(now()-lastUpload<2500 && lastUpload!=0)throw new PhoneProtocol.BadRequest(429);
                    lastUpload=now();
                }
                File staged=avatar?PhoneImage.sanitizeAvatar(data,r.header("content-type"),host.getFilesDir())
                        :PhoneImage.sanitize(data,r.header("content-type"),host.getFilesDir());
                try {
                    synchronized(PhoneCompanion.this){
                        if(!active()||!eligibleForeground()||!state.paired()||(avatar&&!homeReady))throw new PhoneProtocol.BadRequest(409);
                        if(!(avatar?host.importPhoneAvatar(staged):host.walls.phoneImport(staged)))throw new PhoneProtocol.BadRequest(409);
                    }
                } finally{staged.delete();}
                text(out,200,"applied");return;
            }
            if(data.length!=0 && !isText(r.header("content-type")))throw new PhoneProtocol.BadRequest(415);
            String raw=decode(data);
            if("/api/catalogue".equals(r.path)||"/api/save-catalogue".equals(r.path)){
                boolean write="/api/save-catalogue".equals(r.path);
                if(write?!PhoneCataloguePolicy.validWrite(raw):data.length!=0)throw new PhoneProtocol.BadRequest(400);
                catalogueHttp(this,out,write,raw);return;
            }
            synchronized(PhoneCompanion.this){
                if(!active()||!eligibleForeground())throw new PhoneProtocol.BadRequest(409);
                switch(r.path){
                    case "/api/command":
                        if(!homeReady)throw new PhoneProtocol.BadRequest(409);
                        if(catalogue!=null)throw new PhoneProtocol.BadRequest(429);
                        if(!raw.matches("[1-7]"))throw new PhoneProtocol.BadRequest(400);
                        if(now()-lastCommand<140 && lastCommand!=0)throw new PhoneProtocol.BadRequest(429);
                        if(!command.compareAndSet(0,Integer.parseInt(raw)))throw new PhoneProtocol.BadRequest(429);
                        lastCommand=now();text(out,200,"queued");return;
                    case "/api/reset-avatar":
                        if(data.length!=0)throw new PhoneProtocol.BadRequest(400);
                        if(!homeReady||host.appearancePreviewActive()||!host.clearPhoneAvatar())throw new PhoneProtocol.BadRequest(409);
                        text(out,200,"reset");return;
                    case "/api/reset-wallpaper":
                        if(data.length!=0)throw new PhoneProtocol.BadRequest(400);
                        host.walls.phoneReset();text(out,200,"reset");return;
                    case "/api/note":
                        if(data.length!=0)throw new PhoneProtocol.BadRequest(400);
                        text(out,200,host.dashboard().note());return;
                    case "/api/save-note":
                        if(raw.length()>2000||raw.matches("(?s).*[\\x00-\\x08\\x0B-\\x1F].*"))throw new PhoneProtocol.BadRequest(400);
                        host.dashboard().setNote(raw);text(out,200,"saved");return;
                    case "/api/appearance":
                        if(data.length!=0)throw new PhoneProtocol.BadRequest(400);
                        android.content.SharedPreferences prefs=host.getSharedPreferences("unvrsl_altvos_v040",Context.MODE_PRIVATE);
                        StringBuilder s=new StringBuilder();for(String key:FLAGS){if(s.length()>0)s.append(',');s.append(key).append('=').append(prefs.getBoolean(key,true)?'1':'0');}
                        text(out,200,s.toString());return;
                    case "/api/save-appearance":
                        if(!raw.matches("(shelf|glass|zoom|clock|youtube)=[01]"))throw new PhoneProtocol.BadRequest(400);
                        String key=raw.substring(0,raw.length()-2);
                        host.getSharedPreferences("unvrsl_altvos_v040",Context.MODE_PRIVATE).edit().putBoolean(key,raw.endsWith("1")).apply();
                        host.walls.changed.set(true);text(out,200,"saved");return;
                    default:throw new PhoneProtocol.BadRequest(404);
                }
            }
        }
    }
    private static final String[] FLAGS={"shelf","glass","zoom","clock","youtube"};
    private static boolean isText(String mime){return mime!=null && ("text/plain".equalsIgnoreCase(mime)||"text/plain;charset=UTF-8".equalsIgnoreCase(mime)||"text/plain; charset=UTF-8".equalsIgnoreCase(mime));}
    private static String decode(byte[] data)throws IOException{
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
    }
    private static void text(OutputStream out,int code,String text)throws IOException{send(out,code,"text/plain; charset=utf-8",text.getBytes(StandardCharsets.UTF_8));}
    private static void send(OutputStream out,int code,String type,byte[] data)throws IOException{
        String head="HTTP/1.1 "+code+" "+(code==200?"OK":"Rejected")+"\r\n"
            +"Content-Type: "+type+"\r\nContent-Length: "+data.length+"\r\nConnection: close\r\nCache-Control: no-store\r\n"
            +"X-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"
            +"Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; connect-src 'self'; frame-ancestors 'none'; form-action 'none'; base-uri 'none'\r\n"
            +"X-Frame-Options: DENY\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));out.write(data);out.flush();
    }
}
