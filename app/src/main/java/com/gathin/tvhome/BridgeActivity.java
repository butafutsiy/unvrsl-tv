package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.URL;
import java.security.*;
import java.util.Locale;
import java.util.concurrent.*;

/** Optional installation of the immutable owner-signed Universal TV release, as a separate app. */
public final class BridgeActivity extends Activity {
    private static final String PKG="com.unvrsl.tv.universal", URL_APK="https://github.com/butafutsiy/unvrsl-tv/releases/download/universal-tv-code-20/Universal-TV.apk";
    private static final String HASH="9229d8f6136c3f40b28b116226b7bf21dc4fa85b07dcdb90580e7ed925cde2ab", SIGNER="6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff";
    private static final int SIZE=7423649, VERSION_CODE=20;
    private static final String VERSION_NAME="2.5.0-universal.1";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private LinearLayout items; private String message=""; private boolean busy;
    static void open(Activity a){a.startActivity(new Intent(a,BridgeActivity.class));}
    private String tr(String en,String ru){return "ru".equals(Locale.getDefault().getLanguage())?ru:en;}
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){super.onCreate(b);ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackgroundColor(Color.rgb(17,21,30));items=new LinearLayout(this);items.setOrientation(LinearLayout.VERTICAL);items.setGravity(Gravity.CENTER_VERTICAL);items.setPadding(dp(48),dp(16),dp(48),dp(16));sc.addView(items);setContentView(sc);}
    @Override public void onResume(){super.onResume();render();}
    private void label(String s,int size){TextView v=new TextView(this);v.setTextColor(Color.WHITE);v.setTextSize(size);v.setText(s);items.addView(v);}
    private Button btn(String s,Runnable next){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setOnClickListener(v->next.run());items.addView(b,new LinearLayout.LayoutParams(-2,-2));return b;}
    @SuppressWarnings("deprecation") private static int flag(){return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;}
    @SuppressWarnings("deprecation") private static boolean publisher(PackageInfo p)throws Exception{
        android.content.pm.Signature[] sig=Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
        return sig!=null && sig.length==1 && SIGNER.equals(OtaUpdate.hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray())));
    }
    private void render(){if(isFinishing()||isDestroyed()||items==null)return;items.removeAllViews();label("Universal TV",29);Button primary=null;
        try{
            PackageInfo present=null;try{present=getPackageManager().getPackageInfo(PKG,flag());}catch(PackageManager.NameNotFoundException absent){/* separate app has not been installed */}
            if(present!=null){
                if(!publisher(present)){label(tr("A different publisher already uses this package name. Nothing was changed.","Приложение с этим именем подписано другим издателем. Ничего не изменено."),17);}
                else{
                    label(tr("Installed","Установлено")+" · "+present.versionName+" · Universal TV",19);
                    primary=btn(tr("Open Universal TV","Открыть Universal TV"),()->{Intent i=getPackageManager().getLeanbackLaunchIntentForPackage(PKG);if(i==null)i=getPackageManager().getLaunchIntentForPackage(PKG);if(i==null)err(tr("The launcher cannot be opened.","Приложение не удалось открыть."));else startChecked(i);});
                    btn(tr("Choose Home app","Выбрать главный экран"),()->startChecked(new Intent(Settings.ACTION_HOME_SETTINGS)));
                    label(tr("Your old UNVRSL TV and any original tvOS Launcher remain installed. You choose the default Home in Android.","Старый UNVRSL TV и установленный ранее оригинальный tvOS Launcher остаются на месте. Главный экран выбирается в Android."),15);}
            }else{
                label(tr("New Universal TV 2.5.0-universal.1, based on tvOS Launcher. Installs as a separate app; existing UNVRSL TV and the original tvOS Launcher stay installed with their data. Settings are not transferred automatically.","Новый Universal TV 2.5.0-universal.1 на базе tvOS Launcher. Установится отдельно: старый UNVRSL TV и оригинальный tvOS Launcher, если он установлен, останутся со своими данными. Настройки автоматически не переносятся."),17);
                if(busy)label(tr("Downloading and verifying…","Загрузка и проверка…"),18);
                else if(!getPackageManager().canRequestPackageInstalls()){
                    label(tr("Allow UNVRSL TV to request installs in Android settings, then return here.","Разрешите установку из UNVRSL TV в настройках Android и вернитесь сюда."),15);
                    primary=btn(tr("Install permission","Разрешить установку"),()->startChecked(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName()))));
                }else{primary=btn(tr("Download and install","Скачать и установить"),this::download);}
            }
        }catch(Exception e){label(tr("Cannot verify installed publisher.","Не удалось проверить издателя установленного приложения."),16);}
        if(!message.isEmpty())label(message,15);Button back=btn(tr("Back","Назад"),this::finish);if(primary!=null)primary.requestFocus();else back.requestFocus();
    }
    private void err(String msg){message=msg;render();}
    private void startChecked(Intent i){try{startActivity(i);}catch(Exception e){err(tr("This system screen is not available on your TV.","На этом телевизоре такой системный экран недоступен."));}}
    private void download(){if(busy)return;busy=true;message="";render();
        IO.execute(()->{
            File temp=null;
            try{
                File dir=new File(getCacheDir(),"ota-approved");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Storage unavailable");
                File[] old=dir.listFiles();if(old!=null)for(File f:old)if((f.getName().startsWith("tvos-")||f.getName().startsWith("universal-"))&&f.lastModified()<System.currentTimeMillis()-86400000L)f.delete();
                temp=File.createTempFile("universal-",".apk",dir);MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new DigestOutputStream(new FileOutputStream(temp),digest)){OtaUpdate.copyUrl(new URL(URL_APK),out,SIZE);}
                if(temp.length()!=SIZE||!HASH.equals(OtaUpdate.hex(digest.digest())))throw new IOException(tr("File size or SHA-256 mismatch.","Размер или SHA-256 файла не совпадает."));
                PackageInfo apk=getPackageManager().getPackageArchiveInfo(temp.getPath(),flag());
                if(apk==null||!PKG.equals(apk.packageName)||apk.versionCode!=VERSION_CODE||!VERSION_NAME.equals(apk.versionName)||apk.applicationInfo==null||!publisher(apk))throw new IOException(tr("Incorrect package or publisher signature.","Пакет или подпись издателя не совпадает."));
                if(Build.VERSION.SDK_INT<apk.applicationInfo.minSdkVersion)throw new IOException(tr("This Android version is too old.","Версия Android не поддерживается."));
                final File checked=temp;temp=null;runOnUiThread(()->handoff(checked));
            }catch(Exception e){final String detail=e.getMessage();runOnUiThread(()->{busy=false;err(tr("Not installed. ","Не установлено. ")+(detail==null?"":detail));});}
            finally{if(temp!=null)temp.delete();}
        });
    }
    private void handoff(File checked){busy=false;if(isFinishing()||isDestroyed()||!hasWindowFocus()||!getPackageManager().canRequestPackageInstalls()){checked.delete();render();return;}
        try{
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".phonefiles",checked);
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ResolveInfo sys=getPackageManager().resolveActivity(i,PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_SYSTEM_ONLY);
            if(sys==null||sys.activityInfo==null)throw new IOException("No system package installer");
            i.setClassName(sys.activityInfo.packageName,sys.activityInfo.name);startActivity(i);
        }catch(Exception e){checked.delete();err(tr("Android installer is unavailable.","Установщик Android недоступен."));}
    }
}
