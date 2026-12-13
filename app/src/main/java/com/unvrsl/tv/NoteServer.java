package com.unvrsl.tv;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.function.Supplier;
import java.util.function.Consumer;

/** Short-lived, explicitly started LAN editor. No external resources or remote commands. */
final class NoteServer implements AutoCloseable {
    private final ServerSocket server;
    private final String path;
    private final String label;
    private final Supplier<String> read;
    private final Consumer<String> write;
    private Supplier<Map<String,String>> dashboardRead;
    private Consumer<Map<String,String>> dashboardWrite;
    private final Consumer<byte[]> wallpaper;
    private final String pin, sessionCookie; private int attempts; private boolean paired;
    private final java.util.function.BiConsumer<String,String> commands; private final File inbox; private final Consumer<File> apkReceived;
    private final long deadline=System.nanoTime()+15L*60*1_000_000_000L;
    private volatile Socket active;
    NoteServer(InetAddress address, Supplier<String> read, Consumer<String> write) throws IOException {
        this(address,read,write,"Заметка");
    }
    NoteServer(InetAddress address, Supplier<String> read, Consumer<String> write,String label) throws IOException {
        this(address,read,write,label,null,null,null,null,null,null);
    }
    NoteServer(InetAddress address,Supplier<Map<String,String>> read,Consumer<Map<String,String>> write,boolean dashboard)throws IOException{this(address,null,null,"Панель",read,write,null,null,null,null);}
    NoteServer(InetAddress address,Supplier<Map<String,String>> read,Consumer<Map<String,String>> write,Consumer<byte[]> wallpaper)throws IOException{this(address,null,null,"Панель",read,write,wallpaper,null,null,null);}
    NoteServer(InetAddress address,Supplier<Map<String,String>> read,Consumer<Map<String,String>> write,Consumer<byte[]> wallpaper,java.util.function.BiConsumer<String,String> commands,File inbox,Consumer<File> apkReceived)throws IOException{this(address,null,null,"Панель",read,write,wallpaper,commands,inbox,apkReceived);}
    private NoteServer(InetAddress address,Supplier<String> read,Consumer<String> write,String label,Supplier<Map<String,String>> dr,Consumer<Map<String,String>> dw,Consumer<byte[]> wallpaper,java.util.function.BiConsumer<String,String> commands,File inbox,Consumer<File> apkReceived)throws IOException{
        this.commands=commands;this.inbox=inbox;this.apkReceived=apkReceived;this.pin=commands==null?null:String.format(Locale.ROOT,"%06d",new SecureRandom().nextInt(1000000));this.sessionCookie=UUID.randomUUID().toString()+UUID.randomUUID().toString();
        this.read=read;this.write=write;this.label=label;this.dashboardRead=dr;this.dashboardWrite=dw;this.wallpaper=wallpaper;
        byte[] key=new byte[16];new SecureRandom().nextBytes(key);StringBuilder token=new StringBuilder();for(byte b:key)token.append(String.format(Locale.ROOT,"%02x",b&255));path="/"+token;
        server=new ServerSocket();server.bind(new InetSocketAddress(address,0));server.setSoTimeout(1000);
        Thread t=new Thread(this::loop,"note-lan");t.setDaemon(true);t.start();
    }
    String pin(){return pin;}
    String url(){return "http://"+server.getInetAddress().getHostAddress()+":"+server.getLocalPort()+path;}
    static InetAddress lanAddress() throws SocketException {
        Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
        if(all!=null)while(all.hasMoreElements()){
            NetworkInterface n=all.nextElement();if(!n.isUp()||n.isLoopback()||n.isPointToPoint()||n.getName().matches("(?i)(tun|tap|wg|ppp).*"))continue;
            Enumeration<InetAddress> addresses=n.getInetAddresses();while(addresses.hasMoreElements()){
                InetAddress a=addresses.nextElement();if(a instanceof Inet4Address && a.isSiteLocalAddress())return a;
            }
        }return null;
    }
    private void loop(){try{while(!server.isClosed()&&System.nanoTime()<deadline){try(Socket socket=server.accept()){
        active=socket;if(server.isClosed())break;socket.setSoTimeout(2000);handle(socket);
    }catch(IOException|RuntimeException ignored){}finally{active=null;}}}finally{close();}}
    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();int c;
        while((c=in.read())!=-1){if(c=='\n')break;if(b.size()>=4096)throw new IOException("line too long");if(c!='\r')b.write(c);}
        if(c==-1&&b.size()==0)return null;return b.toString("US-ASCII");
    }
    private void handle(Socket s) throws IOException {
        InputStream in=new BufferedInputStream(s.getInputStream());String first=line(in);if(first==null)return;String[] parts=first.split(" ");if(parts.length!=3)return;
        int length=0;String host="",origin="",type="",cookie="";boolean terminated=false;
        for(int i=0;i<32;i++){String h=line(in);if(h==null)return;if(h.isEmpty()){terminated=true;break;}int k=h.indexOf(':');if(k<=0)return;String name=h.substring(0,k).toLowerCase(Locale.ROOT),value=h.substring(k+1).trim();
            switch(name){case "content-length":length=Integer.parseInt(value);break;case "host":host=value;break;case "origin":origin=value;break;case "content-type":type=value;break;case "cookie":cookie=value;break;case "transfer-encoding":return;default:break;}}
        String expected=server.getInetAddress().getHostAddress()+":"+server.getLocalPort();
        boolean upload=wallpaper!=null&&parts[1].equals(path+"/wallpaper");
        boolean remote=commands!=null&&parts[1].equals(path+"/remote"),apk=apkReceived!=null&&parts[1].equals(path+"/apk");
        if(!terminated||!host.equals(expected)||(!parts[1].equals(path)&&!upload&&!remote&&!apk)){reply(s,404,"Not found","text/plain", "Not found");return;}
        if(pin!=null&&!authorized(cookie)){
            if(!paired&&parts[0].equals("POST")&&parts[1].equals(path)&&origin.equals("http://"+expected)&&type.startsWith("application/x-www-form-urlencoded")&&length>0&&length<=64){String body=new String(readBody(in,length),StandardCharsets.UTF_8);if(SmartPolicy.pin("pin="+pin,body)){paired=true;replyWithCookie(s,dashboardPage("Подключено"));return;}if(++attempts>=5){reply(s,403,"Forbidden","text/plain","Too many attempts. Reopen pairing on TV.");close();return;}}
            reply(s,403,"Forbidden","text/html","<meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><h2>UNVRSL TV · Подключение</h2><p>Введите код с экрана ТВ. Сессия на 15 минут.</p><form method=post action='"+path+"'><input name=pin inputmode=numeric maxlength=6 required><button>Подключиться</button></form>");return;
        }
        if(remote){if(parts[0].equals("GET")){reply(s,200,"OK","text/html",remotePage(""));return;}if(!parts[0].equals("POST")||!origin.equals("http://"+expected)||!type.startsWith("application/x-www-form-urlencoded")||length<1||length>24000){reply(s,403,"Forbidden","text/plain","Forbidden");return;}try{Map<String,String> fields=new HashMap<>();for(String f:new String(readBody(in,length),StandardCharsets.UTF_8).split("&")){int i=f.indexOf('=');if(i<1||fields.put(URLDecoder.decode(f.substring(0,i),"UTF-8"),URLDecoder.decode(f.substring(i+1),"UTF-8"))!=null)throw new IllegalArgumentException();}String key=fields.getOrDefault("cmd",""),text=fields.getOrDefault("text","");if(!SmartPolicy.command(key,text)||server.isClosed()||System.nanoTime()>=deadline)throw new IllegalArgumentException();commands.accept(key,text);reply(s,200,"OK","text/html",remotePage("Команда передана"));}catch(RuntimeException e){reply(s,400,"Bad Request","text/html",remotePage("Команда недоступна"));}return;}
        if(apk){if(!parts[0].equals("POST")||!origin.equals("http://"+expected)||!type.startsWith("multipart/form-data;")||length<1||length>128*1024*1024){reply(s,403,"Forbidden","text/plain","Forbidden");return;}File temp=null;try{temp=receiveApk(in,length,type,inbox);if(server.isClosed()||System.nanoTime()>=deadline)throw new IOException();apkReceived.accept(temp);temp=null;reply(s,200,"OK","text/html",remotePage("APK передан на ТВ. Откройте Файлы и подтвердите установку."));}catch(Exception e){reply(s,400,"Bad Request","text/html",remotePage("Не удалось принять APK"));}finally{if(temp!=null)temp.delete();}return;}
        if(upload){if(!parts[0].equals("POST")||!origin.equals("http://"+expected)||!type.startsWith("multipart/form-data;")||length<=0||length>8*1024*1024){reply(s,403,"Forbidden","text/plain","Forbidden");return;}try{byte[] body=readBody(in,length);byte[] image=extractImage(body,type);if(server.isClosed()||System.nanoTime()>=deadline)return;wallpaper.accept(image);reply(s,200,"OK","text/html","<meta charset=utf-8><p>Обои сохранены.</p><a href='"+path+"'>Назад к панели</a>");}catch(RuntimeException|IOException e){reply(s,400,"Bad Request","text/html","<meta charset=utf-8><p>Не удалось сохранить изображение (JPEG/PNG, до 8 МБ).</p><a href='"+path+"'>Назад</a>");}return;}
        if(parts[0].equals("GET")){reply(s,200,"OK","text/html",dashboardRead==null?page(read.get(),false):dashboardPage(""));return;}
        if(!parts[0].equals("POST")||!origin.equals("http://"+expected)||!type.startsWith("application/x-www-form-urlencoded")||length<0||length>(dashboardRead==null?30000:80000)){reply(s,403,"Forbidden","text/plain","Forbidden");return;}
        byte[] data=new byte[length];int pos=0;while(pos<length){int n=in.read(data,pos,length-pos);if(n<0)return;pos+=n;}
        String form=new String(data,StandardCharsets.UTF_8);
        if(dashboardRead!=null){try{Map<String,String> fields=new LinkedHashMap<>();for(String field:form.split("&")){int eq=field.indexOf('=');if(eq<1||fields.size()>100)throw new IllegalArgumentException();String key=URLDecoder.decode(field.substring(0,eq),"UTF-8"),val=URLDecoder.decode(field.substring(eq+1),"UTF-8");if(fields.put(key,val)!=null)throw new IllegalArgumentException();}Map<String,String> validated=Dashboard.validate(fields);if(server.isClosed()||System.nanoTime()>=deadline)return;dashboardWrite.accept(validated);reply(s,200,"OK","text/html",dashboardPage("Сохранено на ТВ."));}catch(RuntimeException e){reply(s,400,"Bad Request","text/html",dashboardPage("Не сохранено: проверьте даты, часовые пояса и длину полей."));}return;}
        if(!form.startsWith("note=")){reply(s,400,"Bad Request","text/plain","Bad Request");return;}
        String note=URLDecoder.decode(form.substring(5),"UTF-8");if(note.length()>2000){reply(s,413,"Too Large","text/plain","Max 2000 characters");return;}
        if(server.isClosed()||System.nanoTime()>=deadline)return;write.accept(note);reply(s,200,"OK","text/html",page(note,true));
    }
    private String dashboardPage(String status){String page=Dashboard.html(dashboardRead.get(),status);if(wallpaper==null)return page;String form="<section><h2>Загрузить обои с телефона</h2><p>JPEG или PNG, до 8 МБ. Изменения остальных полей сначала сохраните.</p><form method=post enctype='multipart/form-data' action='"+path+"/wallpaper'><input type=file name=image accept='image/jpeg,image/png' required><button>Установить обои</button></form></section>";return page.replace("</body>",form+(commands==null?"":"<section><a href='"+path+"/remote'>Пульт и передача APK</a></section>")+"</body>");}
    private boolean authorized(String cookies){if(!paired)return false;for(String c:cookies.split(";"))if(SmartPolicy.pin("unvrsl="+sessionCookie,c.trim()))return true;return false;}
    private void replyWithCookie(Socket s,String body)throws IOException{reply(s,200,"OK","text/html",body,"Set-Cookie: unvrsl="+sessionCookie+"; Path="+path+"; HttpOnly; SameSite=Strict; Max-Age=900\r\n");}
    private String remotePage(String message){StringBuilder b=new StringBuilder("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><style>body{background:#14181f;color:white;font:18px system-ui;max-width:480px;margin:auto;padding:20px}a{color:#e9edf3}form{margin:12px 0}button,input,textarea{padding:12px;margin:4px;background:#303740;color:white;border:1px solid #3a434f;border-radius:16px;font:inherit}button{min-width:80px}textarea{width:90%}</style><h2>UNVRSL · Пульт</h2><a href='"+path+"'>Панель и виджеты</a><p>"+escape(message)+"</p><p>Управление в открытом лаунчере</p><form method=post>");String[] keys={"up","left","ok","right","down","back","home","volup","voldown","mute","control","vpn"}, labels={"↑","←","OK","→","↓","Назад","Home","Громче","Тише","Mute","Центр","VPN"};for(int i=0;i<keys.length;i++)b.append("<button name=cmd value='").append(keys[i]).append("'>").append(labels[i]).append("</button>");b.append("</form><form method=post><textarea name=text maxlength=2000 placeholder='Текст с телефона'></textarea><button name=cmd value=text>Ввести</button><button name=cmd value=clipboard>В буфер ТВ</button></form><h3>Передать APK</h3><form method=post enctype='multipart/form-data' action='").append(path).append("/apk'><input type=file name=apk accept='.apk' required><button>Передать</button></form><p>До 128 МБ. Установка только с подтверждением на ТВ.</p>");return b.toString();}
    static File receiveApk(InputStream in,int length,String type,File dir)throws IOException{String boundary=null;for(String field:type.split(";")){String f=field.trim();if(f.startsWith("boundary="))boundary=f.substring(9).replace("\"","");}if(boundary==null||!boundary.matches("[A-Za-z0-9'()+_,./:=?-]{1,70}"))throw new IOException("Boundary");int consumed=0;String first=line(in);if(!("--"+boundary).equals(first))throw new IOException("Start");consumed=first.length()+2;boolean named=false,ended=false;for(int i=0;i<8;i++){String h=line(in);if(h==null)throw new EOFException();consumed+=h.length()+2;if(h.isEmpty()){ended=true;break;}if(h.toLowerCase(Locale.ROOT).startsWith("content-disposition:")&&h.contains("name=\"apk\""))named=true;}if(!named||!ended)throw new IOException("Part");byte[] tail=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.US_ASCII);int remain=length-consumed-tail.length;if(remain<4||remain>128*1024*1024||(!dir.isDirectory()&&!dir.mkdirs()))throw new IOException("Size");File f=File.createTempFile("incoming-",".apk",dir);boolean success=false;try{byte[] head=readBody(in,4);if(!SmartPolicy.zipHeader(head))throw new IOException("Not ZIP");try(OutputStream out=new FileOutputStream(f)){out.write(head);remain-=4;byte[] buf=new byte[32768];long until=System.nanoTime()+120_000_000_000L;while(remain>0){if(System.nanoTime()>until)throw new IOException("Timeout");int n=in.read(buf,0,Math.min(remain,buf.length));if(n<0)throw new EOFException();out.write(buf,0,n);remain-=n;}}if(!Arrays.equals(tail,readBody(in,tail.length)))throw new IOException("Tail");success=true;return f;}finally{if(!success)f.delete();}}
    private static byte[] readBody(InputStream in,int length)throws IOException{byte[] b=new byte[length];int pos=0;long until=System.nanoTime()+20_000_000_000L;while(pos<length){if(System.nanoTime()>until)throw new IOException("timeout");int n=in.read(b,pos,length-pos);if(n<0)throw new EOFException();pos+=n;}return b;}
    static byte[] extractImage(byte[] body,String type){String boundary=null;for(String part:type.split(";")){String t=part.trim();if(t.startsWith("boundary=")){boundary=t.substring(9);if(boundary.startsWith("\"")&&boundary.endsWith("\""))boundary=boundary.substring(1,boundary.length()-1);}}if(boundary==null||!boundary.matches("[A-Za-z0-9'()+_,./:=?-]{1,70}"))throw new IllegalArgumentException();String start="--"+boundary+"\r\n",end="\r\n--"+boundary+"--";byte[] first=start.getBytes(StandardCharsets.US_ASCII),last=end.getBytes(StandardCharsets.US_ASCII);int header=-1;for(int i=first.length;i<Math.min(body.length-3,2048);i++)if(body[i]==13&&body[i+1]==10&&body[i+2]==13&&body[i+3]==10){header=i;break;}if(header<0||!matches(body,0,first))throw new IllegalArgumentException();String h=new String(body,first.length,header-first.length,StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT);if(!h.contains("name=\"image\""))throw new IllegalArgumentException();int tail=body.length-last.length;if(body.length>=2&&body[body.length-2]==13&&body[body.length-1]==10)tail-=2;if(tail<=header+4||!matches(body,tail,last))throw new IllegalArgumentException();byte[] image=Arrays.copyOfRange(body,header+4,tail);boolean jpeg=image.length>=3&&(image[0]&255)==255&&(image[1]&255)==216&&(image[2]&255)==255;boolean png=image.length>=8&&matches(image,0,new byte[]{(byte)137,80,78,71,13,10,26,10});if(!jpeg&&!png)throw new IllegalArgumentException();return image;}
    private static boolean matches(byte[] b,int at,byte[] expected){if(at<0||at+expected.length>b.length)return false;for(int i=0;i<expected.length;i++)if(b[at+i]!=expected[i])return false;return true;}
    private static String escape(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    private String page(String note,boolean saved){return "<!doctype html><html lang=ru><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>UNVRSL TV</title><style>body{background:#14181f;color:#fff;font:17px system-ui;max-width:560px;margin:32px auto;padding:0 20px}h1{color:#e9edf3}textarea{width:100%;box-sizing:border-box;min-height:220px;background:#21262e;color:white;border:1px solid #3a434f;border-radius:16px;padding:12px;font:inherit}button{background:#e9edf3;color:#171b22;font:700 17px system-ui;border:0;border-radius:16px;padding:14px;width:100%;margin-top:12px}p{color:#c3ccd4}</style><h1>UNVRSL TV</h1><p>"+escape(label)+" на телевизоре · локальное подключение</p>"+(saved?"<p>Сохранено на ТВ.</p>":"")+"<form method=post><textarea name=note maxlength=2000>"+escape(note)+"</textarea><button>Сохранить на ТВ</button></form></html>";}
    private void reply(Socket s,int status,String reason,String type,String body)throws IOException {reply(s,status,reason,type,body,"");}
    private void reply(Socket s,int status,String reason,String type,String body,String extra)throws IOException {byte[] bytes=body.getBytes(StandardCharsets.UTF_8);OutputStream out=s.getOutputStream();out.write(("HTTP/1.1 "+status+" "+reason+"\r\nContent-Type: "+type+"; charset=utf-8\r\nContent-Length: "+bytes.length+"\r\n"+extra+"Connection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(bytes);out.flush();}
    @Override public void close(){try{server.close();}catch(IOException ignored){}Socket s=active;if(s!=null)try{s.close();}catch(IOException ignored){}}
}
