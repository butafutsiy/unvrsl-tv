package com.unvrsl.tv;
import java.net.*;
import java.net.http.*;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.charset.StandardCharsets;
public class NoteServerTest {
 static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);System.out.println("PASS: "+msg);}
 public static void main(String[] args)throws Exception {
  AtomicReference<String> note=new AtomicReference<>("<script>alert(1)</script>");
  HttpClient client=HttpClient.newHttpClient();
  try(NoteServer server=new NoteServer(InetAddress.getByName("127.0.0.1"),note::get,note::set)){
   URI uri=URI.create(server.url());String origin="http://"+uri.getAuthority();
   var get=client.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofString());
   check(get.statusCode()==200&&get.body().contains("&lt;script&gt;")&&!get.body().contains("<script>"),"GET + HTML escaping");
   var unknown=client.send(HttpRequest.newBuilder(URI.create(origin+"/wrong")).GET().build(),HttpResponse.BodyHandlers.ofString());check(unknown.statusCode()==404,"invalid token rejected");
   String value="Привет!\nЗаметка & <тест>";
   String body="note="+URLEncoder.encode(value,StandardCharsets.UTF_8);
   var bad=client.send(HttpRequest.newBuilder(uri).header("Origin","http://example.org").header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());check(bad.statusCode()==403&&note.get().startsWith("<script>"),"cross-origin write rejected");
   var ok=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());check(ok.statusCode()==200&&note.get().equals(value),"UTF-8 note saved");
   var large=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("note="+"x".repeat(2001))).build(),HttpResponse.BodyHandlers.ofString());check(large.statusCode()==413&&note.get().equals(value),"length limit enforced");
   server.close();try{client.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofString());throw new AssertionError("server still listening");}catch(java.io.IOException expected){check(true,"server closes");}
  }
  AtomicReference<String> tasks=new AtomicReference<>("Купить молоко");
  try(NoteServer server=new NoteServer(InetAddress.getByName("127.0.0.1"),tasks::get,tasks::set,"Список дел")){
   URI uri=URI.create(server.url());String origin="http://"+uri.getAuthority();
   var get=client.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofString());
   check(get.body().contains("Список дел")&&get.body().contains("Купить молоко"),"separate task editor label and value");
   var ok=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("note="+URLEncoder.encode("Готово",StandardCharsets.UTF_8))).build(),HttpResponse.BodyHandlers.ofString());
   check(ok.statusCode()==200&&tasks.get().equals("Готово")&&!note.get().equals("Готово"),"separate editor state");
  }
  AtomicReference<java.util.Map<String,String>> dashboard=new AtomicReference<>(new java.util.LinkedHashMap<>());
  try(NoteServer server=new NoteServer(InetAddress.getByName("127.0.0.1"),dashboard::get,dashboard::set,true)){
   URI uri=URI.create(server.url());String origin="http://"+uri.getAuthority();
   var get=client.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofString());
   check(get.statusCode()==200&&get.body().contains("name=note0")&&get.body().contains("name='worldPos'"),"dashboard form loads");
   String data="note0="+URLEncoder.encode("Проверка <тест>",StandardCharsets.UTF_8)+"&task0=Milk&done0=1&date0=2027-01-01&event0=Trip&weatherVisible=1&weatherPos=1&notesPos=7&worldPos=2&zone0=Asia%2FIrkutsk&mode=2";
   var post=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(data)).build(),HttpResponse.BodyHandlers.ofString());
   check(post.statusCode()==200&&dashboard.get().get("done0").equals("1")&&dashboard.get().get("order").startsWith("weather")&&dashboard.get().get("date0").equals("2027-01-01")&&post.body().contains("&lt;тест&gt;"),"dashboard saves validated data and escapes note");
   var invalid=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("event0=Bad&date0=2027-99-99")).build(),HttpResponse.BodyHandlers.ofString());
   check(invalid.statusCode()==400&&dashboard.get().get("event0").equals("Trip"),"invalid date rejected without overwriting");
  }

  AtomicReference<byte[]> wallpaper=new AtomicReference<>();
  try(NoteServer server=new NoteServer(InetAddress.getByName("127.0.0.1"),dashboard::get,dashboard::set,wallpaper::set)){
   URI uri=URI.create(server.url());String origin="http://"+uri.getAuthority();URI upload=URI.create(uri+"/wallpaper");
   var page=client.send(HttpRequest.newBuilder(uri).GET().build(),HttpResponse.BodyHandlers.ofString());check(page.body().contains("multipart/form-data")&&page.body().contains("/wallpaper"),"phone wallpaper form");
   String type="multipart/form-data; boundary=TVtest123";
   byte[] raw=new byte[]{(byte)255,(byte)216,(byte)255,1,2,3};
   var b=new java.io.ByteArrayOutputStream();b.write("--TVtest123\r\nContent-Disposition: form-data; name=\"image\"; filename=\"wall.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".getBytes(StandardCharsets.US_ASCII));b.write(raw);b.write("\r\n--TVtest123--\r\n".getBytes(StandardCharsets.US_ASCII));
   byte[] payload=b.toByteArray();
   var bad=client.send(HttpRequest.newBuilder(upload).header("Origin","http://example.org").header("Content-Type",type).POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build(),HttpResponse.BodyHandlers.ofString());check(bad.statusCode()==403&&wallpaper.get()==null,"wallpaper cross-origin denied");
   var ok=client.send(HttpRequest.newBuilder(upload).header("Origin",origin).header("Content-Type",type).POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build(),HttpResponse.BodyHandlers.ofString());check(ok.statusCode()==200&&java.util.Arrays.equals(raw,wallpaper.get()),"wallpaper multipart bytes delivered");
   var invalid=client.send(HttpRequest.newBuilder(upload).header("Origin",origin).header("Content-Type",type).POST(HttpRequest.BodyPublishers.ofString("invalid")).build(),HttpResponse.BodyHandlers.ofString());check(invalid.statusCode()==400&&java.util.Arrays.equals(raw,wallpaper.get()),"malformed multipart rejected");
   var mode=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("performance=3")).build(),HttpResponse.BodyHandlers.ofString());check(mode.statusCode()==200&&dashboard.get().get("performance").equals("3"),"adaptive profile saved");
   var badMode=client.send(HttpRequest.newBuilder(uri).header("Origin",origin).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("performance=9")).build(),HttpResponse.BodyHandlers.ofString());check(badMode.statusCode()==400&&dashboard.get().get("performance").equals("3"),"invalid profile rejected");
  }

 }
}
