package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.BooleanSupplier;

/** One pending image and one pending APK. No user-supplied path, silent installs or external storage access. */
final class PhoneTransfer {
    private static File inbox(Context c){return new File(c.getCacheDir(),"phone-inbox");}
    private static File pending(Context c,boolean apk){return new File(inbox(c),apk?"received.apk":"received.jpg");}
    static void receive(Context c,InputStream input,int bytes,boolean apk,BooleanSupplier valid)throws Exception{
        if(!PhoneRequestRules.length(apk?"/upload-apk":"/upload-wallpaper",bytes))throw new IOException("Size");
        File dir=inbox(c);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Storage");
        File raw=File.createTempFile("upload-",".tmp",dir),converted=null;
        try{
            long deadline=SystemClock.elapsedRealtime()+90_000L;
            try(FileOutputStream out=new FileOutputStream(raw)){
                byte[] buffer=new byte[32768];int left=bytes;
                while(left>0){
                    if(!valid.getAsBoolean()||SystemClock.elapsedRealtime()>deadline)throw new IOException("Session expired");
                    int n=input.read(buffer,0,Math.min(buffer.length,left));if(n<0)throw new EOFException();
                    out.write(buffer,0,n);left-=n;
                }
            }
            File source=raw;
            if(apk){
                // Validate package metadata using a .apk suffix; Android still verifies the actual signature on install.
                converted=File.createTempFile("check-",".apk",dir);
                Files.move(raw.toPath(),converted.toPath(),StandardCopyOption.REPLACE_EXISTING);
                PackageInfo info=c.getPackageManager().getPackageArchiveInfo(converted.getPath(),0);
                if(info==null||info.packageName==null)throw new IOException("Invalid APK");
                source=converted;
            }else{
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(raw.getPath(),o);
                if(o.outWidth<=0||o.outHeight<=0||o.outWidth>20000||o.outHeight>20000)throw new IOException("Invalid image");
                o.inSampleSize=1;while(o.outWidth/o.inSampleSize>3840||o.outHeight/o.inSampleSize>2160)o.inSampleSize*=2;
                o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.ARGB_8888;
                Bitmap b=BitmapFactory.decodeFile(raw.getPath(),o);if(b==null)throw new IOException("Decode");
                try{
                    converted=File.createTempFile("image-",".jpg",dir);
                    try(FileOutputStream out=new FileOutputStream(converted)){if(!b.compress(Bitmap.CompressFormat.JPEG,90,out))throw new IOException("Encode");}
                }finally{b.recycle();}
                source=converted;
            }
            if(!valid.getAsBoolean()||SystemClock.elapsedRealtime()>deadline)throw new IOException("Session expired");
            Files.move(source.toPath(),pending(c,apk).toPath(),StandardCopyOption.REPLACE_EXISTING);
        }finally{raw.delete();if(converted!=null)converted.delete();}
    }
    static void show(Activity a){
        File image=pending(a,false),apk=pending(a,true);
        String[] rows={image.isFile()?"Обои · готовы к применению":"Обои · нет файла",apk.isFile()?"APK · готов к проверке":"APK · нет файла","Удалить полученные файлы"};
        new AlertDialog.Builder(a).setTitle("Файлы с телефона")
            .setItems(rows,(d,i)->{
                if(i==0){if(!image.isFile()){message(a,"Сначала отправьте фото через мобильный редактор");return;}
                    new AlertDialog.Builder(a).setTitle("Применить полученные обои?")
                        .setMessage("Фото будет сохранено в библиотеке UNVRSL TV. После применения оболочка перезапустится, мобильный сеанс завершится.")
                        .setPositiveButton("Применить",(dd,n)->applyWallpaper(a,image)).setNegativeButton("Отмена",null).show();
                }else if(i==1){if(!apk.isFile()){message(a,"Сначала отправьте APK с телефона");return;}confirmApk(a,apk);}
                else new AlertDialog.Builder(a).setTitle("Удалить полученные файлы?")
                    .setPositiveButton("Удалить",(dd,n)->{image.delete();apk.delete();show(a);}).setNegativeButton("Отмена",null).show();
            }).setNegativeButton("Назад",null).show();
    }
    private static void applyWallpaper(Activity a,File source){
        try{
            File dir=new File(a.getFilesDir(),"unvrsl-wallpapers");if(!dir.exists()&&!dir.mkdirs())throw new IOException();
            File target=new File(dir,"unvrsl-phone-"+System.currentTimeMillis()+".jpg");
            Files.move(source.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);
            SharedPreferences p=a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
            p.edit().putString(Config.WALLPAPER_CHOICE_KEY,target.getName()).putLong(Config.SETTINGS_REVISION_KEY,p.getLong(Config.SETTINGS_REVISION_KEY,0)+1).apply();
            a.recreate();
        }catch(Exception e){message(a,"Не удалось сохранить обои");}
    }
    private static void confirmApk(Activity a,File file){
        PackageInfo info=a.getPackageManager().getPackageArchiveInfo(file.getPath(),0);
        if(info==null){message(a,"APK повреждён");return;}
        new AlertDialog.Builder(a).setTitle("Установка приложения")
            .setMessage(info.packageName+"\nВерсия: "+info.versionName+"\n\nУстанавливайте только APK из доверенного источника. Android проверит подпись и запросит подтверждение.")
            .setPositiveButton("Открыть установщик",(d,n)->{
                try{
                    if(!a.getPackageManager().canRequestPackageInstalls()){
                        new AlertDialog.Builder(a).setTitle("Разрешение Android")
                            .setMessage("Разрешите установку из UNVRSL TV в системных настройках, затем повторно откройте этот файл.")
                            .setPositiveButton("Настройки",(dd,k)->{try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){message(a,"Настройки недоступны");}})
                            .setNegativeButton("Отмена",null).show();return;
                    }
                    Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".phonefiles",file);
                    Intent install=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    a.startActivity(install);
                }catch(Exception e){message(a,"Системный установщик недоступен");}
            }).setNegativeButton("Отмена",null).show();
    }
    private static void message(Activity a,String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
}