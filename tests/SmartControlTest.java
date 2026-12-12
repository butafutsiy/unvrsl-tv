package com.unvrsl.tv;
import java.net.*;import java.net.http.*;import java.nio.charset.StandardCharsets;import java.nio.file.*;import java.io.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;
public class SmartControlTest {
 static int count;static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);count++;System.out.println("PASS: Smart "+label);}
 public static void main(String[] args)throws Exception{
  check(SmartPolicy.scene(0,true,7)==2&&SmartPolicy.scene(0,true,17)==4&&SmartPolicy.scene(0,true,20)==1&&SmartPolicy.scene(0,true,23)==3,"four scheduled scenes");
  check(SmartPolicy.scene(4,false,7)==4&&SmartPolicy.scene(0,true,12)==0,"manual scene and daytime fallback");
  check(SmartPolicy.command("clipboard","Привет")&&!SmartPolicy.command("shell","id")&&!SmartPolicy.command("ok","x")&&!SmartPolicy.command("text","x".repeat(2001)),"command allowlist and bounds");
  check(SmartPolicy.feed("https://example.org/rss")&&!SmartPolicy.feed("http://example.org")&&!SmartPolicy.feed("https://user:pass@example.org")&&!SmartPolicy.feed("https://example.org:8080"),"RSS URL policy");
  check(Dashboard.order(Map.of()).size()==10,"ten unique widget types");
  check(Dashboard.validate(Map.of("rssUrl","https://example.org/rss","iconStyle","2")).get("iconStyle").equals("2"),"layout icon style validated");
  AtomicReference<String> command=new AtomicReference<>();AtomicReference<File> uploaded=new AtomicReference<>();AtomicReference<Map<String,String>> state=new AtomicReference<>(new HashMap<>());File dir=Files.createTempDirectory("tvapk-test").toFile();HttpClient client=HttpClient.newHttpClient();
  try(NoteServer server=new NoteServer(InetAddress.getLoopbackAddress(),state::get,state::set,b->{},(key,value)->command.set(key+":"+value),dir,uploaded::set)){
   URI base=URI.create(server.url());String origin="http://"+base.getAuthority();URI remote=URI.create(base+"/remote"),apk=URI.create(base+"/apk");
   var no=client.send(HttpRequest.newBuilder(base).GET().build(),HttpResponse.BodyHandlers.ofString());check(no.statusCode()==403&&no.body().contains("Введите код")&&!no.body().contains("name=note0"),"PIN required before dashboard");
   var bad=post(client,base,origin,"","pin=wrong");check(bad.statusCode()==403,"wrong PIN denied");
   var noRemote=post(client,remote,origin,"","cmd=ok");check(noRemote.statusCode()==403&&command.get()==null,"unauthorized remote denied");
   var auth=post(client,base,origin,"","pin="+server.pin());String cookie=auth.headers().firstValue("Set-Cookie").orElseThrow().split(";",2)[0];check(auth.statusCode()==200&&cookie.startsWith("unvrsl=")&&auth.body().contains("Пульт и передача APK"),"PIN establishes cookie session");
   check(post(client,remote,"https://example.org",cookie,"cmd=ok").statusCode()==403&&command.get()==null,"cross-origin remote blocked");
   check(post(client,remote,origin,cookie,"cmd=clipboard&text="+URLEncoder.encode("Привет",StandardCharsets.UTF_8)).statusCode()==200&&"clipboard:Привет".equals(command.get()),"authorized UTF-8 clipboard");
   check(post(client,remote,origin,cookie,"cmd=shell").statusCode()==400&&"clipboard:Привет".equals(command.get()),"unknown command rejected");
   check(post(client,base,origin,"","pin="+server.pin()).statusCode()==403,"second phone must re-pair");
   byte[] content={80,75,3,4,0,1,2,3};ByteArrayOutputStream body=new ByteArrayOutputStream();body.write("--T123\r\nContent-Disposition: form-data; name=\"apk\"; filename=\"x.apk\"\r\nContent-Type: application/vnd.android.package-archive\r\n\r\n".getBytes(StandardCharsets.US_ASCII));body.write(content);body.write("\r\n--T123--\r\n".getBytes(StandardCharsets.US_ASCII));
   var ok=client.send(HttpRequest.newBuilder(apk).header("Cookie",cookie).header("Origin",origin).header("Content-Type","multipart/form-data; boundary=T123").POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());check(ok.statusCode()==200&&Arrays.equals(content,Files.readAllBytes(uploaded.get().toPath())),"streamed APK upload bytes (not Android package validation)");
   byte[] truncated=Arrays.copyOf(body.toByteArray(),body.size()-3);var fail=client.send(HttpRequest.newBuilder(apk).header("Cookie",cookie).header("Origin",origin).header("Content-Type","multipart/form-data; boundary=T123").POST(HttpRequest.BodyPublishers.ofByteArray(truncated)).build(),HttpResponse.BodyHandlers.ofString());check(fail.statusCode()==400&&dir.listFiles().length==1,"malformed upload cleaned up");
  }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
  System.out.println("Smart control: "+count+" passed");
 }
 static HttpResponse<String> post(HttpClient c,URI u,String o,String cookie,String body)throws Exception{var b=HttpRequest.newBuilder(u).header("Origin",o).header("Content-Type","application/x-www-form-urlencoded");if(!cookie.isEmpty())b.header("Cookie",cookie);return c.send(b.POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());}
}
