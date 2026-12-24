package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

/** Explicit user-triggered application updates only. No silent install or firmware modification. */
final class OtaUpdate {
    private static final String BASE="https://github.com/butafutsiy/unvrsl-tv/releases/download/unvrsl-tv-2-ota/";
    private static final int MAX_APK=20*1024*1024;
    private static final java.util.concurrent.ExecutorService WORK=java.util.concurrent.Executors.newSingleThreadExecutor();
    private OtaUpdate(){}
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
    @SuppressWarnings("deprecation") private static String cert(PackageInfo p)throws Exception{
        Signature[] signatures=p.signatures;
        if(signatures==null||signatures.length!=1)throw new IOException("Подпись недоступна");
        return hex(MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()));
    }
    private static boolean allowed(URL u){
        String h=u.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(u.getProtocol())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)
            &&("github.com".equals(h)||h.endsWith(".githubusercontent.com"));
    }
    private static HttpsURLConnection connect(URL url)throws IOException{
        for(int i=0;i<5;i++){
            if(!allowed(url))throw new IOException("Недопустимый адрес обновления");
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent","UNVRSL-TV-Updater");c.setRequestProperty("Accept-Encoding","identity");
            int status=c.getResponseCode();
            if(status>=300&&status<400){String location=c.getHeaderField("Location");c.disconnect();if(location==null)throw new IOException("Redirect");url=new URL(url,location);continue;}
            if(status!=200){c.disconnect();throw new IOException(status==404?"Канал обновлений пока не опубликован":"Сервер обновлений: "+status);}
            return c;
        }
        throw new IOException("Слишком много перенаправлений");
    }
    private static void copy(String name,OutputStream out,int limit)throws IOException{
        copyUrl(new URL(BASE+name),out,limit);
    }
    static void copyUrl(URL url,OutputStream out,int limit)throws IOException{
        HttpsURLConnection c=connect(url);
        long deadline=android.os.SystemClock.elapsedRealtime()+90000;
        try(InputStream in=c.getInputStream()){
            byte[] buf=new byte[32768];int total=0,n;
            while((n=in.read(buf))!=-1){if(android.os.SystemClock.elapsedRealtime()>deadline||total+n>limit)throw new IOException("Лимит загрузки");out.write(buf,0,n);total+=n;}
        }finally{c.disconnect();}
    }
    private static final class Release {
        final int code;final String version,digest,signer,pkg;final int size;
        Release(JSONObject o)throws Exception{
            code=o.getInt("versionCode");version=o.getString("versionName");digest=o.getString("sha256");signer=o.getString("certificateSha256");pkg=o.getString("packageName");size=o.getInt("size");
            if(code<=0||version.length()>80||!digest.matches("[a-f0-9]{64}")||!signer.matches("[a-f0-9]{64}")||size<1||size>MAX_APK)throw new IOException("Некорректное описание обновления");
        }
    }
    private static android.content.SharedPreferences prefs(Activity a){return a.getSharedPreferences("unvrsl_ota",android.content.Context.MODE_PRIVATE);}
    static void menu(Activity a){
        android.content.SharedPreferences p=prefs(a);boolean enabled=p.getBoolean("auto",true);
        new Design.Dialog(a).setTitle("Обновление UNVRSL TV").setItems(new String[]{"Проверить сейчас","Установить tvOS Launcher","Автопроверка · "+(enabled?"включена":"выключена")},(d,i)->{
            if(i==0)open(a);else if(i==1)BridgeActivity.open(a);else{p.edit().putBoolean("auto",!enabled).apply();menu(a);}
        }).setNegativeButton("Закрыть",null).show();
    }
    @SuppressWarnings("deprecation") static synchronized void checkForeground(Activity a){
        android.content.SharedPreferences p=prefs(a);
        long now=System.currentTimeMillis(),last=p.getLong("last_check",0);
        if(!p.getBoolean("auto",true)||(now>=last&&now-last<86400000L))return;
        p.edit().putLong("last_check",now).apply();
        WORK.execute(()->{
            try{
                PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
                ByteArrayOutputStream data=new ByteArrayOutputStream();copy("unvrsl-update.json",data,16384);
                Release r=new Release(new JSONObject(data.toString("UTF-8")));
                if(r.code<=installed.versionCode||!a.getPackageName().equals(r.pkg)||!cert(installed).equals(r.signer)){p.edit().remove("available_version").remove("available_code").apply();return;}
                p.edit().putString("available_version",r.version).putInt("available_code",r.code).apply();
                a.runOnUiThread(()->{
                    if(a.isFinishing()||a.isDestroyed()||!a.hasWindowFocus()||!p.getBoolean("auto",true)||p.getInt("notified",0)>=r.code)return;
                    p.edit().putInt("notified",r.code).apply();
                    Toast.makeText(a,"Доступно обновление "+r.version+" · Настройки UNVRSL TV",Toast.LENGTH_LONG).show();
                });
            }catch(Exception ignored){}
        });
    }
    @SuppressWarnings("deprecation") static String available(Activity a){
        try{
            PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
            android.content.SharedPreferences p=prefs(a);
            return p.getInt("available_code",0)>installed.versionCode?p.getString("available_version",""):"";
        }catch(Exception e){return "";}
    }
    @SuppressWarnings("deprecation") static void open(Activity a){
        AlertDialog loading=new Design.Dialog(a).setTitle("Обновление UNVRSL TV").setMessage("Проверка канала GitHub…").setNegativeButton("Закрыть",null).create();loading.show();
        WORK.execute(()->{
            try{
                PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
                ByteArrayOutputStream data=new ByteArrayOutputStream();copy("unvrsl-update.json",data,16384);
                Release r=new Release(new JSONObject(data.toString("UTF-8")));
                String problem=!a.getPackageName().equals(r.pkg)?"Этот APK предназначен для другого пакета":r.code<=installed.versionCode?"Установлена актуальная версия":!cert(installed).equals(r.signer)?"Ключ подписи установленной версии отличается. Требуется однократная ручная установка официальной подписанной сборки.":"";
                a.runOnUiThread(()->{
                    if(a.isFinishing()||a.isDestroyed()||!loading.isShowing())return;loading.dismiss();
                    AlertDialog.Builder b=new Design.Dialog(a).setTitle("Обновление UNVRSL TV").setMessage("Установлено: "+installed.versionName+"\nДоступно: "+r.version+(problem.isEmpty()?"\n\nНастройки сохраняются при обновлении с тем же ключом.": "\n\n"+problem)).setNegativeButton("Закрыть",null);
                    if(problem.isEmpty())b.setPositiveButton("Скачать и установить",(dialog,n)->download(a,r));b.show();
                });
            }catch(Exception e){failure(a,loading,e);}
        });
    }
    @SuppressWarnings("deprecation") private static void download(Activity a,Release r){
        if(!a.getPackageManager().canRequestPackageInstalls()){
            new Design.Dialog(a).setTitle("Разрешение на обновление").setMessage("Разрешите установку приложений из UNVRSL TV, затем повторите проверку обновлений.")
                .setPositiveButton("Настройки",(d,n)->{try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){Toast.makeText(a,"Настройки недоступны",Toast.LENGTH_SHORT).show();}})
                .setNegativeButton("Отмена",null).show();return;
        }
        AlertDialog loading=new Design.Dialog(a).setTitle("Загрузка обновления").setMessage("Скачивание и проверка APK…").setNegativeButton("Закрыть",null).create();loading.show();
        WORK.execute(()->{
            File temp=null;
            try{
                File dir=new File(a.getCacheDir(),"ota-approved");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Хранилище недоступно");
                File[] old=dir.listFiles();if(old!=null)for(File f:old)if(f.lastModified()<System.currentTimeMillis()-86400000L)f.delete();
                temp=File.createTempFile("update-",".apk",dir);
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(temp),hash)){copy("unvrsl-tv.apk",out,MAX_APK);}
                if(temp.length()!=r.size||!r.digest.equals(hex(hash.digest())))throw new IOException("Контрольная сумма не совпадает. Повторите проверку.");
                PackageManager pm=a.getPackageManager();
                PackageInfo apk=pm.getPackageArchiveInfo(temp.getPath(),PackageManager.GET_SIGNATURES);
                PackageInfo installed=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
                if(apk==null||!a.getPackageName().equals(apk.packageName)||apk.versionCode!=r.code||apk.versionCode<=installed.versionCode||!cert(installed).equals(cert(apk))||!r.signer.equals(cert(apk)))throw new IOException("Пакет, версия или подпись не совпадают");
                File verified=temp;temp=null;
                a.runOnUiThread(()->{
                    if(a.isFinishing()||a.isDestroyed()||!loading.isShowing()){verified.delete();return;}
                    loading.dismiss();
                    try{
                        Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".phonefiles",verified);
                        a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    }catch(Exception e){verified.delete();Toast.makeText(a,"Установщик Android недоступен",Toast.LENGTH_LONG).show();}
                });
            }catch(Exception e){failure(a,loading,e);}finally{if(temp!=null)temp.delete();}
        });
    }
    private static void failure(Activity a,AlertDialog d,Exception e){
        a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed()&&d.isShowing()){d.dismiss();new Design.Dialog(a).setTitle("Обновление недоступно").setMessage(e.getMessage()==null?"Ошибка загрузки":e.getMessage()).setPositiveButton("Закрыть",null).show();}});
    }
}