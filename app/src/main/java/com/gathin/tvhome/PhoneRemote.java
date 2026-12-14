package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Enumeration;
import java.util.function.Consumer;

/** User-started, ephemeral LAN session. No global input injection, ADB, or background service. */
final class PhoneRemote {
    private final Activity activity;
    private final Consumer<String> command;
    private final Runnable appearanceChanged;
    private final PhoneSettings settings;
    private final java.util.Set<String> excludedApps;
    private volatile Session active;
    private volatile boolean foreground=true;
    void resume(){foreground=true;}
    void pause(){
        foreground=false;Session s=active;
        if(s==null)return;
        if(!s.keepPaired)stop();
        else{Socket peer=s.peer;if(peer!=null)try{peer.close();}catch(IOException ignored){}}
    }
    private boolean ready(){return foreground&&activity.hasWindowFocus()&&!activity.isFinishing();}
    private org.json.JSONObject connection(Session s)throws Exception{
        return new org.json.JSONObject().put("homeReady",ready()).put("keepPaired",s.keepPaired)
            .put("seconds",Math.max(0,(s.expires-SystemClock.elapsedRealtime())/1000));
    }
    PhoneRemote(Activity a,Consumer<String> command,Runnable appearanceChanged,java.util.Set<String> excludedApps,Config config){
        activity=a;this.command=command;this.appearanceChanged=appearanceChanged;settings=new PhoneSettings(a,config);this.excludedApps=new java.util.HashSet<>(excludedApps);
    }
    private static final class Session {
        final ServerSocket server; final String token; final long expires;final boolean keepPaired;
        volatile Socket peer;
        PhoneApps apps;
        void close(){
            try{server.close();}catch(IOException ignored){}
            Socket p=peer;if(p!=null)try{p.close();}catch(IOException ignored){}
        }
        Session(ServerSocket s,String t,boolean keep){server=s;token=t;keepPaired=keep;expires=SystemClock.elapsedRealtime()+30*60_000L;}
        boolean valid(){return !server.isClosed()&&SystemClock.elapsedRealtime()<expires;}
    }
    void pair(){
        Session existing=active;
        if(existing!=null&&existing.valid()){
            new AlertDialog.Builder(activity).setTitle("Мобильный пульт подключён")
                .setMessage("Сеанс активен. Можно завершить его или создать новую ссылку.")
                .setPositiveButton("Новая ссылка",(d,n)->{stop();start(existing.keepPaired);})
                .setNeutralButton("Завершить сеанс",(d,n)->stop())
                .setNegativeButton("Назад",null).show();return;
        }
        stop();
        new AlertDialog.Builder(activity).setTitle("Пульт с телефона")
            .setMessage("Телефон и ТВ должны быть в доверенной локальной сети. HTTP без шифрования. Ссылка действует 30 минут. При сохранении сеанса связь сохраняется, пока Android не закроет UNVRSL TV; вне оболочки доступны только громкость, VPN и статус.")
            .setPositiveButton("Подключить",(d,n)->start(true)).setNeutralButton("Только на главном",(d,n)->start(false)).setNegativeButton("Отмена",null).show();
    }
    private void start(boolean keep){
        try{
            InetAddress local=localAddress();
            if(local==null)throw new IOException("No LAN address");
            ServerSocket socket=new ServerSocket();socket.setReuseAddress(true);socket.bind(new InetSocketAddress(local,0));socket.setSoTimeout(1000);
            byte[] secret=new byte[16];new SecureRandom().nextBytes(secret);
            StringBuilder token=new StringBuilder();for(byte b:secret)token.append(String.format(Locale.ROOT,"%02x",b&255));
            Session session=new Session(socket,token.toString(),keep);active=session;
            String address="http://"+local.getHostAddress()+":"+socket.getLocalPort()+"/#"+session.token;
            new Thread(()->serve(session),"unvrsl-phone-remote").start();
            android.widget.LinearLayout box=new android.widget.LinearLayout(activity);
            box.setOrientation(android.widget.LinearLayout.VERTICAL);box.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            float density=activity.getResources().getDisplayMetrics().density;
            int pad=Math.round(16*density);box.setPadding(pad,pad,pad,pad);
            try{
                com.google.zxing.common.BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(address,com.google.zxing.BarcodeFormat.QR_CODE,320,320);
                int[] pixels=new int[320*320];
                for(int y=0;y<320;y++)for(int x=0;x<320;x++)pixels[y*320+x]=matrix.get(x,y)?0xff000000:0xffffffff;
                android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(pixels,320,320,android.graphics.Bitmap.Config.ARGB_8888);
                android.widget.ImageView image=new android.widget.ImageView(activity);
                image.setImageBitmap(bitmap);image.setContentDescription("QR-код подключения");
                int edge=Math.round(164*density);box.addView(image,new android.widget.LinearLayout.LayoutParams(edge,edge));
            }catch(Exception ignored){}
            android.widget.TextView label=new android.widget.TextView(activity);
            label.setText("Отсканируйте QR-код камерой телефона. Затем нажмите «Готово».\n\n"+address);
            label.setTextSize(15);label.setPadding(0,pad,0,0);box.addView(label,new android.widget.LinearLayout.LayoutParams(-1,-2));
            new AlertDialog.Builder(activity).setTitle("Подключение телефона").setView(box)
                .setPositiveButton("Готово",null).setNeutralButton("Отключить",(d,n)->stop()).show();
        }catch(Exception e){stop();Toast.makeText(activity,"Не удалось открыть локальный пульт",Toast.LENGTH_LONG).show();}
    }
    synchronized void stop(){Session s=active;active=null;if(s!=null)s.close();}
    private synchronized void finishSession(Session s){if(active==s)active=null;s.close();}
    private static InetAddress localAddress()throws SocketException{
        Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
        if(all==null)return null;
        while(all.hasMoreElements()){
            NetworkInterface n=all.nextElement();
            String name=n.getName().toLowerCase(Locale.ROOT);
            if(!n.isUp()||n.isLoopback()||!(name.startsWith("wlan")||name.startsWith("eth")||name.startsWith("wifi")||name.startsWith("en")))continue;
            Enumeration<InetAddress> addresses=n.getInetAddresses();
            while(addresses.hasMoreElements()){
                InetAddress a=addresses.nextElement();if(a instanceof Inet4Address&&a.isSiteLocalAddress())return a;
            }
        }
        return null;
    }
    private void serve(Session s){
        try{
            while(active==s&&s.valid()){
                try(Socket peer=s.server.accept()){
                    s.peer=peer;
                    if(active!=s||!s.valid())continue;
                    peer.setSoTimeout(1500);
                    if(!peer.getInetAddress().isSiteLocalAddress())continue;
                    handle(s,peer);
                }catch(SocketTimeoutException ignored){}catch(IOException ignored){}finally{s.peer=null;}
            }
        }finally{finishSession(s);}
    }
    private static String line(InputStream in,long deadline)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        while(out.size()<2048){
            if(SystemClock.elapsedRealtime()>deadline)throw new SocketTimeoutException("Header deadline");
            int c=in.read();if(c==-1)throw new EOFException();if(c=='\n')return out.toString("UTF-8").replace("\r","");
            out.write(c);
        }
        throw new IOException("Line too long");
    }
    private void handle(Session s,Socket peer)throws IOException{
        long deadline=SystemClock.elapsedRealtime()+5000L;
        InputStream in=new BufferedInputStream(peer.getInputStream());String[] req=line(in,deadline).split(" ");
        if(req.length!=3)return;
        String auth="",origin="",host="";int length=0;boolean lengthSeen=false;
        for(int i=0;i<32;i++){
            String h=line(in,deadline);if(h.isEmpty())break;if(i==31)return;
            int colon=h.indexOf(':');if(colon<1)return;
            String key=h.substring(0,colon).toLowerCase(Locale.ROOT),value=h.substring(colon+1).trim();
            if("x-unvrsl-token".equals(key))auth=value;
            if("origin".equals(key))origin=value;
            if("host".equals(key))host=value;
            if("transfer-encoding".equals(key))return;
            if("content-length".equals(key)){
                if(lengthSeen)return;lengthSeen=true;
                try{length=Integer.parseInt(value);}catch(NumberFormatException e){return;}
            }
        }
        String expected=s.server.getInetAddress().getHostAddress()+":"+s.server.getLocalPort();
        if(!expected.equals(host)){reply(peer,403,"text/plain","Forbidden");return;}
        if("GET".equals(req[0])&&"/".equals(req[1])){
            try(InputStream asset=activity.getAssets().open("unvrsl_remote.html");ByteArrayOutputStream page=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;while((n=asset.read(buffer))!=-1)page.write(buffer,0,n);
                reply(peer,200,"text/html; charset=utf-8",new String(page.toByteArray(),StandardCharsets.UTF_8));
            }return;
        }
        if("GET".equals(req[0])&&"/font/doto.ttf".equals(req[1])&&s.valid()&&active==s){
            try(InputStream asset=activity.getAssets().open("fonts/Doto.ttf");ByteArrayOutputStream font=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int n;while((n=asset.read(buffer))!=-1)font.write(buffer,0,n);
                replyBytes(peer,200,"font/ttf",font.toByteArray());
            }return;
        }
        if(!"POST".equals(req[0])||!PhoneRequestRules.postPath(req[1])||!PhoneRequestRules.length(req[1],length)||!s.valid()||active!=s
                ||!java.security.MessageDigest.isEqual(s.token.getBytes(StandardCharsets.UTF_8),auth.getBytes(StandardCharsets.UTF_8))
                ||!PhoneRequestRules.origin(expected,host,origin)){reply(peer,403,"text/plain","Forbidden");return;}
        if(PhoneRequestRules.upload(req[1])){
            if(!foreground){reply(peer,409,"text/plain","Return to UNVRSL TV");return;}
            try{
                peer.setSoTimeout(5000);
                if("/upload-depth".equals(req[1])){
                    byte[] pack=new byte[length];int offset=0;long until=SystemClock.elapsedRealtime()+90_000L;
                    while(offset<length){if(active!=s||!s.valid()||!foreground||SystemClock.elapsedRealtime()>until)throw new IOException("Session expired");int count=in.read(pack,offset,Math.min(32768,length-offset));if(count<0)throw new EOFException();offset+=count;}
                    DepthPackImport.install(activity,new ByteArrayInputStream(pack),()->active==s&&s.valid()&&foreground);
                    activity.runOnUiThread(()->{if(activity instanceof MainActivity&&active==s&&s.valid()&&foreground)((MainActivity)activity).depthCollectionChanged();});
                    reply(peer,200,"application/json; charset=utf-8","{\"ok\":true}");return;
                }
                PhoneTransfer.receive(activity,in,length,"/upload-apk".equals(req[1]),()->active==s&&s.valid()&&foreground);
                if("/upload-wallpaper".equals(req[1])&&activity instanceof MainActivity){
                    File photo=PhoneTransfer.takePhoneWallpaper(activity);
                    java.util.concurrent.CompletableFuture<Boolean> applied=new java.util.concurrent.CompletableFuture<>();
                    java.util.concurrent.atomic.AtomicBoolean permit=new java.util.concurrent.atomic.AtomicBoolean(true);
                    activity.runOnUiThread(()->{
                        if(!ready()||active!=s||!s.valid()||!permit.get()){applied.complete(false);return;}
                        ((MainActivity)activity).phoneSetWallpaper(photo,()->permit.get()&&active==s&&s.valid()&&foreground,applied::complete);
                    });
                    boolean ok=false;
                    try{ok=applied.get(20,java.util.concurrent.TimeUnit.SECONDS);}
                    catch(Exception failure){permit.set(false);}
                    if(!ok){permit.set(false);reply(peer,409,"text/plain","Photo saved to library; return to Home and select it in wallpaper settings");return;}
                    reply(peer,200,"application/json; charset=utf-8","{\"ok\":true,\"applied\":true}");
                }else reply(peer,200,"application/json; charset=utf-8","{\"ok\":true}");
            }catch(Exception|OutOfMemoryError e){reply(peer,400,"text/plain","Invalid file or transfer failed");}
            return;
        }
        byte[] body=new byte[length];new DataInputStream(in).readFully(body);
        final String payload=new String(body,StandardCharsets.UTF_8),path=req[1];
        if("/network-health".equals(path)){
            try{
                org.json.JSONObject data=NetworkHealth.check(activity);
                if(active!=s||!s.valid())throw new IOException("Session expired");
                reply(peer,200,"application/json; charset=utf-8",data.toString());
            }catch(Exception e){reply(peer,400,"text/plain","Network check failed");}
            return;
        }
        if("/screen".equals(path)){
            try{
                if(!foreground)throw new IOException("TV not ready");
                java.util.concurrent.CompletableFuture<android.graphics.Bitmap> shot=new java.util.concurrent.CompletableFuture<>();
                activity.runOnUiThread(()->{
                    if(active!=s||!s.valid()||!ready()){shot.completeExceptionally(new IOException("TV not ready"));return;}
                    try{
                        ViewScreenshot.capture(activity,shot);
                    }catch(RuntimeException|OutOfMemoryError e){shot.completeExceptionally(e);}
                });
                android.graphics.Bitmap picture;
                try{picture=shot.get(5,java.util.concurrent.TimeUnit.SECONDS);}
                catch(Exception e){if(!shot.cancel(false)){android.graphics.Bitmap late=shot.getNow(null);if(late!=null)late.recycle();}throw e;}
                try(java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                    if(active!=s||!s.valid()||!foreground)throw new IOException("Session expired");
                    if(!picture.compress(android.graphics.Bitmap.CompressFormat.JPEG,75,out)||out.size()>512*1024)throw new IOException("Screen");
                    reply(peer,200,"application/json; charset=utf-8",new org.json.JSONObject().put("image",android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP)).toString());
                }finally{picture.recycle();}
            }catch(Exception|OutOfMemoryError e){reply(peer,400,"text/plain","Screen unavailable");}
            return;
        }
        if("/depth-gallery".equals(path)||"/depth-apply".equals(path)){
            try{
                if(!foreground||!(activity instanceof MainActivity))throw new IOException("TV not ready");
                MainActivity home=(MainActivity)activity;
                java.util.List<File> choices=BuiltinWallpapers.gallery(activity);
                if("/depth-gallery".equals(path)){
                    java.util.concurrent.FutureTask<File> current=new java.util.concurrent.FutureTask<>(home::phoneWallpaper);
                    activity.runOnUiThread(current);
                    File selected=current.get(2,java.util.concurrent.TimeUnit.SECONDS);
                    org.json.JSONArray items=new org.json.JSONArray();
                    for(File file:choices){
                        if(active!=s||!s.valid()||!foreground)throw new IOException("Session expired");
                        items.put(new org.json.JSONObject().put("id",file.getName()).put("name",BuiltinWallpapers.label(activity,file)).put("image",PhonePreview.thumbnail(file)).put("selected",file.equals(selected)));
                    }
                    reply(peer,200,"application/json; charset=utf-8",new org.json.JSONObject().put("modern",BuiltinWallpapers.modernAvailable(activity)).put("items",items).toString());
                }else{
                    String id=new org.json.JSONObject(payload).getString("id");
                    File file=null;for(File choice:choices)if(choice.getName().equals(id)){file=choice;break;}
                    if(file==null)throw new IOException("Unknown wallpaper");
                    final File selected=file;
                    java.util.concurrent.CompletableFuture<Boolean> applied=new java.util.concurrent.CompletableFuture<>();
                    java.util.concurrent.atomic.AtomicBoolean permit=new java.util.concurrent.atomic.AtomicBoolean(true);
                    activity.runOnUiThread(()->{
                        if(!ready()||active!=s||!s.valid()||!permit.get()){applied.complete(false);return;}
                        home.phoneSetWallpaper(selected,()->permit.get()&&active==s&&s.valid()&&foreground,ok->{
                            if(ok){appearanceChanged.run();home.depthCollectionChanged();}
                            applied.complete(ok);
                        });
                    });
                    boolean ok=false;
                    try{ok=applied.get(12,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){permit.set(false);}
                    if(!ok){permit.set(false);reply(peer,409,"text/plain","TV busy");return;}
                    reply(peer,200,"application/json; charset=utf-8","{\"ok\":true}");
                }
            }catch(Exception|OutOfMemoryError e){reply(peer,400,"text/plain","Wallpaper unavailable");}
            return;
        }
        if("/preview".equals(path)){
            try{
                if(!foreground||!(activity instanceof MainActivity))throw new IOException("TV not ready");
                java.util.concurrent.FutureTask<File> file=new java.util.concurrent.FutureTask<>(()->((MainActivity)activity).phoneWallpaper());
                activity.runOnUiThread(file);
                File f=file.get(2,java.util.concurrent.TimeUnit.SECONDS);
                String picture=PhonePreview.jpeg(f);
                if(active!=s||!s.valid()||!foreground)throw new IOException("Session expired");
                reply(peer,200,"application/json; charset=utf-8",new org.json.JSONObject().put("image",picture).toString());
            }catch(Exception|OutOfMemoryError e){reply(peer,400,"text/plain","Preview unavailable");}
            return;
        }
        if("/restart".equals(path)){
            try{
                java.util.concurrent.FutureTask<Boolean> task=new java.util.concurrent.FutureTask<>(()->active==s&&s.valid()&&ready()&&settings.restartPending());
                activity.runOnUiThread(task);
                if(!task.get(2,java.util.concurrent.TimeUnit.SECONDS)){reply(peer,409,"text/plain","Restart unavailable");return;}
                reply(peer,200,"application/json; charset=utf-8","{\"ok\":true}");
                activity.runOnUiThread(()->{if(active==s&&s.valid()&&ready())activity.recreate();});
            }catch(Exception e){reply(peer,400,"text/plain","Restart failed");}
            return;
        }
        if("/apps".equals(path)||"/launch".equals(path)){
            try{
                if(s.apps==null||"/apps".equals(path))s.apps=PhoneApps.load(activity,excludedApps);
                if(!s.valid()||active!=s){reply(peer,403,"text/plain","Session expired");return;}
                if("/apps".equals(path)){reply(peer,200,"application/json; charset=utf-8",s.apps.json(activity));return;}
                if(payload.length()>255){reply(peer,400,"text/plain","Invalid package");return;}
                android.content.Intent intent=s.apps.intent(activity,payload);
                if(intent==null){reply(peer,400,"text/plain","App unavailable");return;}
                java.util.concurrent.FutureTask<Boolean> ready=new java.util.concurrent.FutureTask<>(()->active==s&&s.valid()&&activity.hasWindowFocus()&&!activity.isFinishing());
                activity.runOnUiThread(ready);
                if(!ready.get(2,java.util.concurrent.TimeUnit.SECONDS)){reply(peer,409,"text/plain","TV not ready");return;}
                reply(peer,200,"application/json; charset=utf-8","{\"ok\":true}");
                activity.runOnUiThread(()->{
                    if(active!=s||!s.valid()||!activity.hasWindowFocus()||activity.isFinishing())return;
                    SmartVpn.before(activity,payload,()->active==s&&s.valid()&&foreground,()->{
                        try{activity.startActivity(intent);RecentHistory.record(activity,payload);}
                        catch(Exception e){Toast.makeText(activity,"Приложение недоступно",Toast.LENGTH_SHORT).show();}
                    });
                });
            }catch(Exception e){reply(peer,400,"text/plain","Application request failed");}
            return;
        }
        java.util.concurrent.FutureTask<String> task=new java.util.concurrent.FutureTask<>(()->{
            if(active!=s||!s.valid()||activity.isFinishing())throw new IllegalStateException("TV not ready");
            if("/status".equals(path))return connection(s).toString();
            if("/state".equals(path))return settings.state().put("connection",connection(s)).toString();
            if("/vpn-status".equals(path))return new HubNetwork(activity).status().toString();
            if("/text".equals(path)||"/clipboard".equals(path)){
                org.json.JSONObject input=new org.json.JSONObject(payload);Object raw=input.get("text");
                if(!(raw instanceof String)||!PhoneKeyboard.validText((String)raw))throw new IllegalArgumentException("Text");
                String value=(String)raw;boolean ok;
                if("/text".equals(path))ok=PhoneKeyboard.send(value);
                else{
                    if(!ready())throw new IllegalStateException("Return to Home");
                    android.content.ClipboardManager clipboard=(android.content.ClipboardManager)activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    if(clipboard==null)throw new IllegalStateException("Clipboard");
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("UNVRSL",value));ok=true;
                }
                return new org.json.JSONObject().put("ok",ok).toString();
            }
            if("/key".equals(path)&&PhoneRequestRules.volume(payload)){
                if(foreground&&!activity.hasWindowFocus())throw new IllegalStateException("TV not ready");
                android.media.AudioManager audio=(android.media.AudioManager)activity.getSystemService(android.content.Context.AUDIO_SERVICE);
                if(audio==null)throw new IllegalStateException("Audio unavailable");
                if(foreground&&activity instanceof MainActivity&&((MainActivity)activity).remoteVolume(payload))return "{\"ok\":true}";
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,"mute".equals(payload)?android.media.AudioManager.ADJUST_TOGGLE_MUTE:"volume_up".equals(payload)?android.media.AudioManager.ADJUST_RAISE:android.media.AudioManager.ADJUST_LOWER,android.media.AudioManager.FLAG_SHOW_UI);
                return "{\"ok\":true}";
            }
            if(!"/vpn-toggle".equals(path)&&!ready()||"/vpn-toggle".equals(path)&&foreground&&!activity.hasWindowFocus())throw new IllegalStateException("TV not ready");
            if("/vpn-toggle".equals(path)){
                HubNetwork net=new HubNetwork(activity);String error=net.sendQuick();
                return net.status().put("sent",error.isEmpty()).put("message",error).toString();
            }
            if("/todo".equals(path)){
                HubData data=new HubData(activity);int profile=data.profile();
                org.json.JSONObject o=new org.json.JSONObject(payload);
                if(o.has("lists")){
                    Object p=o.get("profile"),rev=o.get("revision");
                    if(!(p instanceof Integer)||(Integer)p!=profile||!(rev instanceof String)||!TodoLists.revision(TodoLists.load(data,profile)).equals(rev))
                        return TodoLists.state(data,profile).put("conflict",true).toString();
                    TodoLists.save(data,profile,o.getJSONArray("lists"));appearanceChanged.run();
                }
                return TodoLists.state(data,profile).toString();
            }
            if("/news".equals(path)){
                org.json.JSONObject o=new org.json.JSONObject(payload);
                if(o.has("source"))NewsFeed.select(activity,o.getString("source"));
                return NewsFeed.state(activity).toString();
            }
            if("/favorite".equals(path)){
                if(!(activity instanceof MainActivity)||s.apps==null)throw new IllegalStateException("Load apps first");
                org.json.JSONObject o=new org.json.JSONObject(payload);
                Object pkg=o.get("package"),value=o.get("favorite");
                if(!(pkg instanceof String)||!(value instanceof Boolean)||!s.apps.contains((String)pkg))throw new IllegalArgumentException("App");
                ((MainActivity)activity).phoneSetFavorite((String)pkg,(Boolean)value);
                return s.apps.json(activity);
            }
            if("/order".equals(path)){
                if(!(activity instanceof MainActivity))throw new IllegalStateException("TV not ready");
                MainActivity home=(MainActivity)activity;
                org.json.JSONObject o=new org.json.JSONObject(payload);
                if(o.has("keys"))home.phoneApplyOrder(o.getJSONArray("keys"));
                return home.phoneOrder().toString();
            }
            if("/settings".equals(path)){
                settings.apply(new org.json.JSONObject(payload));appearanceChanged.run();return settings.state().put("connection",connection(s)).toString();
            }
            if("/profile".equals(path)){
                org.json.JSONObject o=new org.json.JSONObject(payload);Object p=o.get("profile");
                if(!(p instanceof Integer))throw new IllegalArgumentException("profile");
                settings.selectProfile((Integer)p);appearanceChanged.run();return settings.state().put("connection",connection(s)).toString();
            }
            if(!PhoneRequestRules.key(payload))throw new IllegalArgumentException("key");
            command.accept(payload);return "{\"ok\":true}";
        });
        activity.runOnUiThread(task);
        try{reply(peer,200,"application/json; charset=utf-8",task.get(2,java.util.concurrent.TimeUnit.SECONDS));}
        catch(java.util.concurrent.TimeoutException e){task.cancel(false);reply(peer,503,"text/plain","TV busy");}
        catch(Exception e){task.cancel(false);reply(peer,400,"text/plain","Invalid command or TV not ready");}
    }
    private static void reply(Socket peer,int status,String type,String body)throws IOException{
        replyBytes(peer,status,type,body.getBytes(StandardCharsets.UTF_8));
    }
    private static void replyBytes(Socket peer,int status,String type,byte[] b)throws IOException{
        String h="HTTP/1.1 "+status+(status==200?" OK":" Error")+"\r\nContent-Type: "+type+"\r\nContent-Length: "+b.length+"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob: data:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'\r\nConnection: close\r\n\r\n";
        OutputStream out=peer.getOutputStream();out.write(h.getBytes(StandardCharsets.UTF_8));out.write(b);out.flush();
    }
}
