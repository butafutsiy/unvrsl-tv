package com.altvos;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.CancellationSignal;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

/** Private provider art is memory-only. Only fixed public catalogue URLs may
 * use app cache storage. No redirects, cleartext or arbitrary content URI. */
final class MediaDesktopArtwork {
    static final int WIDTH=320,HEIGHT=180;
    private static final int LIMIT=512*1024;
    private MediaDesktopArtwork(){}
    static int[] icon(Context host,String pkg){
        Bitmap bitmap=null;
        try{
            Drawable icon=host.getPackageManager().getApplicationIcon(pkg);
            bitmap=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
            int w=Math.max(1,icon.getIntrinsicWidth()),h=Math.max(1,icon.getIntrinsicHeight());
            float scale=Math.min((float)WIDTH/w,(float)HEIGHT/h);
            int iw=Math.max(1,Math.round(w*scale)),ih=Math.max(1,Math.round(h*scale));
            icon.setBounds((WIDTH-iw)/2,(HEIGHT-ih)/2,(WIDTH+iw)/2,(HEIGHT+ih)/2);
            icon.draw(new Canvas(bitmap));
            return pixels(bitmap);
        }catch(Exception|OutOfMemoryError unavailable){return null;}
        finally{if(bitmap!=null)bitmap.recycle();}
    }
    private static byte[] read(InputStream stream,CancellationSignal signal)throws java.io.IOException{
        if(stream==null)return null;
        try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream(8192)){
            byte[] buf=new byte[8192];int count;long deadline=android.os.SystemClock.elapsedRealtime()+2500;
            while((count=in.read(buf))!=-1){
                signal.throwIfCanceled();
                if(out.size()+count>LIMIT||android.os.SystemClock.elapsedRealtime()>deadline)return null;
                if(count>0)out.write(buf,0,count);
            }
            return out.toByteArray();
        }
    }
    private static byte[] source(Context host,MediaShelf.Card card,String uri,CancellationSignal signal)throws Exception{
        String safe=MediaShelf.artwork(host,card.packageName,uri);
        if(safe.isEmpty()&&card.kind==MediaShelf.Kind.COLLECTION&&MediaShelf.providerIndex(card.packageName)==2
                &&uri.startsWith("https://avatars.mds.yandex.net/get-vthumb/"))safe=uri;
        if(safe.isEmpty())return null;
        if(MediaShelf.providerIndex(card.packageName)==1&&uri.equals(safe.replace("/w500/","/w342/")))safe=uri;
        Uri u=Uri.parse(safe);
        if("content".equals(u.getScheme())){
            try(AssetFileDescriptor fd=host.getContentResolver().openAssetFileDescriptor(u,"r",signal)){
                if(fd==null||fd.getLength()>LIMIT)return null;
                return read(fd.createInputStream(),signal);
            }
        }
        if("android.resource".equals(u.getScheme()))return read(host.getContentResolver().openInputStream(u),signal);
        // A provider URI may be canonicalized, so use the validated URL rather than the input.
        HttpsURLConnection con=(HttpsURLConnection)new URL(safe).openConnection();
        try{
            con.setInstanceFollowRedirects(false);con.setUseCaches(false);
            con.setRequestProperty("Accept","image/*");
            con.setConnectTimeout(2600);con.setReadTimeout(3000);
            if(con.getResponseCode()!=200||con.getContentLengthLong()>LIMIT)return null;
            String type=con.getContentType();if(type==null||!type.startsWith("image/"))return null;
            return read(con.getInputStream(),signal);
        }finally{con.disconnect();}
    }
    // One bounded file per editorial slot. Never persist TV provider URLs or metadata.
    private static java.io.File coverFile(Context host,MediaShelf.Card card){
        if(card.kind!=MediaShelf.Kind.COLLECTION||card.artworkUri.isEmpty())return null;
        int provider=MediaShelf.providerIndex(card.packageName);
        if(provider<0)return null;
        MediaCollections.Pick[] picks=MediaCollections.forProvider(provider);
        for(int i=0;i<picks.length;i++)if(picks[i].artwork.equals(card.artworkUri))
            return new java.io.File(host.getCacheDir(),"collection-"+provider+"-"+i+".img");
        return null;
    }
    private static byte[] cached(java.io.File file,String url,CancellationSignal signal){
        if(file==null||!file.isFile()||file.length()>LIMIT+2048)return null;
        try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(file))){
            if(url.equals(in.readUTF()))return read(in,signal);
        }catch(java.io.IOException ignored){}
        return null;
    }
    private static void store(java.io.File file,String url,byte[] data){
        if(file==null)return;
        java.io.File tmp=new java.io.File(file.getPath()+".part");
        try{
            try(java.io.DataOutputStream out=new java.io.DataOutputStream(new java.io.FileOutputStream(tmp))){
                out.writeUTF(url);out.write(data);
            }
            tmp.renameTo(file);
        }catch(java.io.IOException ignored){}finally{tmp.delete();}
    }
    private static byte[] trySource(Context host,MediaShelf.Card card,String uri,CancellationSignal signal){
        signal.throwIfCanceled();
        try{return source(host,card,uri,signal);}
        catch(Exception unavailable){signal.throwIfCanceled();return null;}
    }
    static int[] thumbnail(Context host,MediaShelf.Card card,CancellationSignal signal){
        Bitmap decoded=null,scaled=null;
        try{
            signal.throwIfCanceled();
            if(card.kind!=MediaShelf.Kind.COLLECTION
                    &&host.checkSelfPermission(MediaShelf.PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return null;
            java.io.File file=coverFile(host,card);
            byte[] data=cached(file,card.artworkUri,signal);
            boolean fromCache=data!=null;
            if(!fromCache)data=trySource(host,card,card.artworkUri,signal);
            if(data==null&&!card.artworkUri.equals(card.alternateArtworkUri))
                data=trySource(host,card,card.alternateArtworkUri,signal);
            if(data==null&&MediaShelf.providerIndex(card.packageName)==0){
                String id=card.stableKey();
                if(id!=null&&id.matches("[A-Za-z0-9_-]{11}")){
                    String cover="https://img.youtube.com/vi/"+id+"/mqdefault.jpg";
                    if(!cover.equals(card.artworkUri)&&!cover.equals(card.alternateArtworkUri))
                        data=trySource(host,card,cover,signal);
                }
            }
            if(data==null&&MediaShelf.providerIndex(card.packageName)==1){
                String original=card.artworkUri.isEmpty()?card.alternateArtworkUri:card.artworkUri;
                if(original.startsWith("https://image.tmdb.org/t/p/w500/"))
                    data=trySource(host,card,original.replace("/w500/","/w342/"),signal);
            }
            if(data==null)return null;
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,opts);
            if(opts.outWidth<1||opts.outHeight<1||opts.outWidth>4096||opts.outHeight>4096)return null;
            int sample=1;while(Math.max(opts.outWidth,opts.outHeight)/sample>640)sample*=2;
            opts.inJustDecodeBounds=false;opts.inSampleSize=sample;opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
            decoded=BitmapFactory.decodeByteArray(data,0,data.length,opts);if(decoded==null)return null;
            signal.throwIfCanceled();
            if(!fromCache)store(file,card.artworkUri,data);
            scaled=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            int w=decoded.getWidth(),h=decoded.getHeight();
            // Tall poster: fit within fixed-size canvas rather than crop the whole title.
            float scale=Math.min((float)WIDTH/w,(float)HEIGHT/h);
            int iw=Math.max(1,Math.round(w*scale)),ih=Math.max(1,Math.round(h*scale));
            new Canvas(scaled).drawBitmap(decoded,null,new Rect((WIDTH-iw)/2,(HEIGHT-ih)/2,(WIDTH+iw)/2,(HEIGHT+ih)/2),paint);
            return pixels(scaled);
        }catch(Exception|OutOfMemoryError unavailable){return null;}
        finally{if(decoded!=null)decoded.recycle();if(scaled!=null)scaled.recycle();}
    }
    private static int[] pixels(Bitmap bitmap){int[] p=new int[WIDTH*HEIGHT];bitmap.getPixels(p,0,WIDTH,0,0,WIDTH,HEIGHT);return p;}
}
