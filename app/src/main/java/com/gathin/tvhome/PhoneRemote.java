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
    private volatile Session active;
    PhoneRemote(Activity a,Consumer<String> command){activity=a;this.command=command;}
    private static final class Session {
        final ServerSocket server; final String token; final long expires;
        Session(ServerSocket s,String t){server=s;token=t;expires=SystemClock.elapsedRealtime()+30*60_000L;}
        boolean valid(){return !server.isClosed()&&SystemClock.elapsedRealtime()<expires;}
    }
    void pair(){
        stop();
        new AlertDialog.Builder(activity).setTitle("Пульт с телефона")
            .setMessage("Подключите телефон к той же доверенной сети Wi-Fi. Соединение локальное, HTTP без шифрования. Ссылка действует 30 минут или до ухода из оболочки. Не передавайте её другим.")
            .setPositiveButton("Начать",(d,n)->start()).setNegativeButton("Отмена",null).show();
    }
    private void start(){
        try{
            InetAddress local=localAddress();
            if(local==null)throw new IOException("No LAN address");
            ServerSocket socket=new ServerSocket();socket.setReuseAddress(true);socket.bind(new InetSocketAddress(local,0));socket.setSoTimeout(1000);
            byte[] secret=new byte[16];new SecureRandom().nextBytes(secret);
            StringBuilder token=new StringBuilder();for(byte b:secret)token.append(String.format(Locale.ROOT,"%02x",b&255));
            Session session=new Session(socket,token.toString());active=session;
            String address="http://"+local.getHostAddress()+":"+socket.getLocalPort()+"/#"+session.token;
            new Thread(()->serve(session),"unvrsl-phone-remote").start();
            new AlertDialog.Builder(activity).setTitle("Подключение телефона").setMessage(address+"\n\nОткройте ссылку в браузере телефона. Сеанс завершится через 30 минут или при открытии другого приложения.")
                .setPositiveButton("Готово",null).setNeutralButton("Отключить",(d,n)->stop()).show();
        }catch(Exception e){stop();Toast.makeText(activity,"Не удалось открыть локальный пульт",Toast.LENGTH_LONG).show();}
    }
    void stop(){Session s=active;active=null;if(s!=null)try{s.server.close();}catch(IOException ignored){}}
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
                    peer.setSoTimeout(1500);
                    if(!peer.getInetAddress().isSiteLocalAddress())continue;
                    handle(s,peer);
                }catch(SocketTimeoutException ignored){}catch(IOException ignored){}
            }
        }finally{try{s.server.close();}catch(IOException ignored){}if(active==s)active=null;}
    }
    private static String line(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        while(out.size()<2048){
            int c=in.read();if(c==-1)throw new EOFException();if(c=='\n')return out.toString("UTF-8").replace("\r","");
            out.write(c);
        }
        throw new IOException("Line too long");
    }
    private void handle(Session s,Socket peer)throws IOException{
        InputStream in=new BufferedInputStream(peer.getInputStream());String[] req=line(in).split(" ");
        if(req.length!=3)return;
        String auth="",origin="",host="";int length=0;
        for(int i=0;i<32;i++){
            String h=line(in);if(h.isEmpty())break;if(i==31)return;
            int colon=h.indexOf(':');if(colon<1)return;
            String key=h.substring(0,colon).toLowerCase(Locale.ROOT),value=h.substring(colon+1).trim();
            if("x-unvrsl-token".equals(key))auth=value;
            if("origin".equals(key))origin=value;
            if("host".equals(key))host=value;
            if("transfer-encoding".equals(key))return;
            if("content-length".equals(key)){try{length=Integer.parseInt(value);}catch(NumberFormatException e){return;}}
        }
        String expected=s.server.getInetAddress().getHostAddress()+":"+s.server.getLocalPort();
        if(!expected.equals(host)){reply(peer,403,"text/plain","Forbidden");return;}
        if("GET".equals(req[0])&&"/".equals(req[1])){reply(peer,200,"text/html; charset=utf-8",PAGE);return;}
        if(!"POST".equals(req[0])||!"/key".equals(req[1])||length<1||length>16||!s.valid()||active!=s
                ||!java.security.MessageDigest.isEqual(s.token.getBytes(StandardCharsets.UTF_8),auth.getBytes(StandardCharsets.UTF_8))
                ||!origin.equals("http://"+expected)){reply(peer,403,"text/plain","Forbidden");return;}
        byte[] body=new byte[length];new DataInputStream(in).readFully(body);
        String key=new String(body,StandardCharsets.UTF_8);
        if(!java.util.Arrays.asList("up","down","left","right","ok","back","home","hub").contains(key)){reply(peer,400,"text/plain","Unknown key");return;}
        activity.runOnUiThread(()->{if(active==s&&s.valid()&&!activity.isFinishing()&&activity.hasWindowFocus())command.accept(key);});
        reply(peer,200,"text/plain","OK");
    }
    private static void reply(Socket peer,int status,String type,String body)throws IOException{
        byte[] b=body.getBytes(StandardCharsets.UTF_8);
        String h="HTTP/1.1 "+status+(status==200?" OK":" Error")+"\r\nContent-Type: "+type+"\r\nContent-Length: "+b.length+"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'\r\nConnection: close\r\n\r\n";
        OutputStream out=peer.getOutputStream();out.write(h.getBytes(StandardCharsets.UTF_8));out.write(b);out.flush();
    }
    private static final String PAGE="<!doctype html><html lang='ru'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>UNVRSL TV</title><style>body{background:#121820;color:#fff;font:18px system-ui;margin:0;padding:24px;text-align:center}h1{font-size:24px;letter-spacing:2px}.pad{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;max-width:380px;margin:32px auto}button{background:#2c3947;color:#fff;border:1px solid #536474;border-radius:22px;font:inherit;min-height:76px;touch-action:manipulation}button:active{background:#5b7183}.wide{grid-column:span 3}small{color:#b4c1ce}</style><h1>UNVRSL TV</h1><small>Локальный пульт оболочки</small><div class='pad'><span></span><button data-key='up'>▲</button><span></span><button data-key='left'>◀</button><button data-key='ok'>OK</button><button data-key='right'>▶</button><span></span><button data-key='down'>▼</button><span></span><button data-key='back'>Назад</button><button data-key='home'>Домой</button><button data-key='hub'>Панель</button></div><p id='status'>Готово</p><script>const token=location.hash.slice(1),status=document.getElementById('status');let busy=false;document.querySelectorAll('button').forEach(b=>b.onclick=async()=>{if(busy)return;busy=true;try{const r=await fetch('/key',{method:'POST',headers:{'X-UNVRSL-Token':token},body:b.dataset.key});status.textContent=r.ok?'Команда отправлена':'Сеанс завершён или ссылка неверна'}catch(e){status.textContent='Нет связи с телевизором'}finally{busy=false}})</script></html>";
}