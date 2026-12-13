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
    private static File reviewDir(Context c){return new File(c.getCacheDir(),"phone-review");}
    private static File installerDir(Context c){return new File(c.getCacheDir(),"phone-install");}
    private static void prune(File dir){
        File[] files=dir.listFiles();if(files==null)return;
        long cutoff=System.currentTimeMillis()-24*60*60_000L;
        for(File f:files)if(f.isFile()&&f.lastModified()<cutoff)f.delete();
    }
    private static synchronized File snapshot(Context c,boolean apk)throws IOException{
        File dir=reviewDir(c);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Storage");
        prune(dir);prune(installerDir(c));
        File file=File.createTempFile("review-",apk?".apk":".jpg",dir);
        try{Files.move(pending(c,apk).toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING);return file;}
        catch(IOException e){file.delete();throw e;}
    }
    private static synchronized void returnPending(Context c,File file,boolean apk){
        if(!file.isFile())return;
        try{
            if(!pending(c,apk).exists())Files.move(file.toPath(),pending(c,apk).toPath());
        }catch(IOException ignored){}
        finally{file.delete();}
    }
    private static synchronized void publish(Context c,File file,boolean apk)throws IOException{
        Files.move(file.toPath(),pending(c,apk).toPath(),StandardCopyOption.REPLACE_EXISTING);
    }
    static void receive(Context c,InputStream input,int bytes,boolean apk,BooleanSupplier valid)throws Exception{
        if(!PhoneRequestRules.length(apk?"/upload-apk":"/upload-wallpaper",bytes))throw new IOException("Size");
        File dir=inbox(c);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Storage");
        if(dir.getUsableSpace()<bytes+40L*1024*1024)throw new IOException("Storage full");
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
            publish(c,source,apk);
        }finally{raw.delete();if(converted!=null)converted.delete();}
    }
    static File takePhoneWallpaper(Context c)throws IOException{
        File file=snapshot(c,false);
        try{
            File dir=new File(c.getFilesDir(),"unvrsl-wallpapers");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Storage");
            File target=File.createTempFile("unvrsl-phone-",".jpg",dir);
            try{Files.move(file.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);return target;}
            catch(IOException e){target.delete();throw e;}
        }catch(IOException e){returnPending(c,file,false);throw e;}
    }
    static void show(Activity a){
        File image=pending(a,false),apk=pending(a,true);
        String[] rows={image.isFile()?"Обои · готовы к применению":"Обои · нет файла",apk.isFile()?"APK · готов к проверке":"APK · нет файла","Удалить полученные файлы"};
        new AlertDialog.Builder(a).setTitle("Файлы с телефона")
            .setItems(rows,(d,i)->{
                if(i==0||i==1){
                    try{
                        File selected=snapshot(a,i==1);
                        if(i==0)confirmWallpaper(a,selected);else confirmApk(a,selected);
                    }catch(IOException e){message(a,"Сначала отправьте файл с телефона");}
                }
                else new AlertDialog.Builder(a).setTitle("Удалить полученные файлы?")
                    .setPositiveButton("Удалить",(dd,n)->{image.delete();apk.delete();show(a);}).setNegativeButton("Отмена",null).show();
            }).setNegativeButton("Назад",null).show();
    }
    private static void confirmWallpaper(Activity a,File file){
        android.widget.ImageView image=new android.widget.ImageView(a);
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=4;
        Bitmap preview=null;try{preview=BitmapFactory.decodeFile(file.getPath(),options);}catch(RuntimeException|OutOfMemoryError ignored){}
        if(preview!=null)image.setImageBitmap(preview);
        image.setAdjustViewBounds(true);image.setMaxHeight(Math.round(220*a.getResources().getDisplayMetrics().density));
        new AlertDialog.Builder(a).setTitle("Применить полученные обои?")
            .setView(image).setMessage("Оболочка перезапустится, мобильный сеанс завершится.")
            .setPositiveButton("Применить",(d,n)->applyWallpaper(a,file))
            .setNegativeButton("Отмена",(d,n)->returnPending(a,file,false))
            .setOnCancelListener(d->returnPending(a,file,false)).show();
    }
    private static void applyWallpaper(Activity a,File source){
        try{
            File dir=new File(a.getFilesDir(),"unvrsl-wallpapers");if(!dir.exists()&&!dir.mkdirs())throw new IOException();
            File target=new File(dir,"unvrsl-phone-"+System.currentTimeMillis()+".jpg");
            Files.move(source.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);
            SharedPreferences p=a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
            p.edit().putString(Config.WALLPAPER_CHOICE_KEY,target.getName()).putLong(Config.SETTINGS_REVISION_KEY,p.getLong(Config.SETTINGS_REVISION_KEY,0)+1).apply();
            a.recreate();
        }catch(Exception e){returnPending(a,source,false);message(a,"Не удалось сохранить обои");}
    }
    private static void confirmApk(Activity a,File file){
        PackageInfo info=a.getPackageManager().getPackageArchiveInfo(file.getPath(),0);
        if(info==null){file.delete();message(a,"APK повреждён");return;}
        new AlertDialog.Builder(a).setTitle("Установка приложения")
            .setMessage(info.packageName+"\nВерсия: "+info.versionName+"\nРазмер: "+String.format(java.util.Locale.ROOT,"%.1f МБ",file.length()/1048576.0)+"\n\nУстанавливайте только APK из доверенного источника. Android проверит подпись и запросит подтверждение.")
            .setPositiveButton("Открыть установщик",(d,n)->{
                try{
                    if(!a.getPackageManager().canRequestPackageInstalls()){
                        returnPending(a,file,true);
                        new AlertDialog.Builder(a).setTitle("Разрешение Android")
                            .setMessage("Разрешите установку из UNVRSL TV в системных настройках, затем повторно откройте этот файл.")
                            .setPositiveButton("Настройки",(dd,k)->{try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){message(a,"Настройки недоступны");}})
                            .setNegativeButton("Отмена",null).show();return;
                    }
                    File dir=installerDir(a);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Storage");
                    File approved=File.createTempFile("approved-",".apk",dir);
                    try{Files.move(file.toPath(),approved.toPath(),StandardCopyOption.REPLACE_EXISTING);}
                    catch(IOException e){approved.delete();throw e;}
                    Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".phonefiles",approved);
                    Intent install=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    a.startActivity(install);
                }catch(Exception e){returnPending(a,file,true);message(a,"Системный установщик недоступен");}
            }).setNegativeButton("Отмена",(d,n)->returnPending(a,file,true))
            .setOnCancelListener(d->returnPending(a,file,true)).show();
    }
    private static void message(Activity a,String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
}