package com.gathin.tvhome;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import java.io.*;

final class PhonePreview {
    private PhonePreview(){}
    static String jpeg(File file)throws IOException{return jpeg(file,960,540,72);}
    static String thumbnail(File file)throws IOException{return jpeg(file,320,180,65);}
    private static String jpeg(File file,int width,int height,int quality)throws IOException{
        if(file==null||!file.isFile())return "";
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
        if(o.outWidth<=0||o.outHeight<=0||o.outWidth>20000||o.outHeight>20000)throw new IOException("Image");
        o.inSampleSize=1;while(o.outWidth/o.inSampleSize>width||o.outHeight/o.inSampleSize>height)o.inSampleSize*=2;
        o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.RGB_565;
        Bitmap image=BitmapFactory.decodeFile(file.getPath(),o);if(image==null)throw new IOException("Decode");
        try(ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(!image.compress(Bitmap.CompressFormat.JPEG,quality,out)||out.size()>256*1024)throw new IOException("Preview");
            return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
        }finally{image.recycle();}
    }
}