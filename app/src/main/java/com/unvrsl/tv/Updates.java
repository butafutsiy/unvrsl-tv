package com.unvrsl.tv;
import android.content.*;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

final class Updates {
    static final long MAX=50L*1024*1024;
    static boolean validRepo(String r){return r!=null&&r.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}")&&!r.endsWith("/.")&&!r.endsWith("/..");}
    static final class Release {final int code;final String url,hash,tag;final long size;Release(int c,String u,String h,String t,long s){code=c;url=u;hash=h;tag=t;size=s;}}
    static HttpURLConnection connect(String url)throws Exception{
        for(int i=0;i<5;i++){URL u=new URL(url);String host=u.getHost();if(!u.getProtocol().equals("https")||!(host.equals("api.github.com")||host.equals("github.com")||host.endsWith(".githubusercontent.com")))throw new IOException("Недоверенный адрес");
            HttpURLConnection c=(HttpURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent","UNVRSL-TV");int status=c.getResponseCode();if(status>=300&&status<400){String next=c.getHeaderField("Location");c.disconnect();if(next==null)throw new IOException("Redirect");url=new URL(u,next).toString();continue;}if(status!=200){c.disconnect();throw new IOException("HTTP "+status);}return c;}throw new IOException("Redirect limit");
    }
    static Release check(String repo,int installed)throws Exception{
        if(!validRepo(repo))throw new IOException("Укажите owner/repository");HttpURLConnection c=connect("https://api.github.com/repos/"+repo+"/releases/latest");JSONObject j;try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new IOException("Release too large");out.write(b,0,n);}j=new JSONObject(out.toString("UTF-8"));}finally{c.disconnect();}Release best=null;JSONArray a=j.getJSONArray("assets");for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);String name=x.getString("name");if(!name.matches("UNVRSL-TV-[0-9]{1,9}\\.apk"))continue;int code=Integer.parseInt(name.substring(10,name.length()-4));String hash=x.optString("digest"),url=x.getString("browser_download_url");long size=x.getLong("size");if(code>installed&&(best==null||code>best.code)&&hash.matches("sha256:[0-9a-fA-F]{64}")&&size>0&&size<=MAX&&url.startsWith("https://github.com/"+repo+"/releases/download/"))best=new Release(code,url,hash.substring(7),j.optString("tag_name"),size);}return best;
    }
    static int version(PackageInfo p){return p.versionCode;}
    static Set<String> signers(PackageInfo p){Set<String> out=new HashSet<>();android.content.pm.Signature[] s=Build.VERSION.SDK_INT>=28&&p.signingInfo!=null?p.signingInfo.getApkContentsSigners():p.signatures;if(s!=null)for(android.content.pm.Signature x:s)out.add(x.toCharsString());return out;}
    static void download(Context context,Release r)throws Exception{
        File temp=new File(context.getCacheDir(),"update.part.apk"),target=new File(context.getCacheDir(),"update.apk");target.delete();temp.delete();try{MessageDigest md=MessageDigest.getInstance("SHA-256");HttpURLConnection c=connect(r.url);long count=0;try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(temp)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){count+=n;if(count>r.size||count>MAX)throw new IOException("Размер APK");md.update(b,0,n);out.write(b,0,n);}}finally{c.disconnect();}StringBuilder h=new StringBuilder();for(byte b:md.digest())h.append(String.format(Locale.ROOT,"%02x",b&255));if(count!=r.size||!h.toString().equalsIgnoreCase(r.hash))throw new IOException("Контрольная сумма APK");PackageManager pm=context.getPackageManager();int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;PackageInfo current=pm.getPackageInfo(context.getPackageName(),flags),incoming=pm.getPackageArchiveInfo(temp.getAbsolutePath(),flags);if(incoming==null||!context.getPackageName().equals(incoming.packageName)||version(incoming)!=r.code||version(incoming)<=version(current)||signers(current).isEmpty()||!signers(current).equals(signers(incoming)))throw new IOException("Пакет, версия или подпись не совпадают");if(!temp.renameTo(target))throw new IOException("Не удалось сохранить APK");}finally{temp.delete();}
    }
}
