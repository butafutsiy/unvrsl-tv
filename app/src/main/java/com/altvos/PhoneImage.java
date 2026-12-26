package com.altvos;

import android.graphics.*;
import android.media.ExifInterface;
import java.io.*;

/** Validate, crop, rotate and recompress; original metadata never reaches private storage. */
final class PhoneImage {
    static File sanitize(byte[] bytes, String mime, File dir) throws IOException {
        return sanitize(bytes,mime,dir,1920,1080,"phone-wall-");
    }
    static File sanitizeAvatar(byte[] bytes, String mime, File dir) throws IOException {
        return sanitize(bytes,mime,dir,96,96,"phone-avatar-");
    }
    private static File sanitize(byte[] bytes,String mime,File dir,int w,int h,String prefix) throws IOException {
        if (bytes.length==0 || bytes.length>PhoneProtocol.MAX_IMAGE) throw new IOException("size");
        if (!"image/jpeg".equals(mime) && !"image/png".equals(mime) && !"image/webp".equals(mime)) throw new IOException("type");
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true; BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        if (!mime.equals(opts.outMimeType) || opts.outWidth<=0 || opts.outHeight<=0
                || opts.outWidth>8192 || opts.outHeight>8192 || (long)opts.outWidth*opts.outHeight>24_000_000L)
            throw new IOException("image dimensions/type");
        int orientation=1;
        try (InputStream in=new ByteArrayInputStream(bytes)) {
            orientation=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
        } catch (IOException | RuntimeException ignored) { }
        opts.inJustDecodeBounds=false;
        opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        opts.inSampleSize=WallpaperPolicy.sample(opts.outWidth,opts.outHeight,Math.max(384,Math.max(w,h)));
        Bitmap source=null, dest=null; File temp=null;
        try {
            source=BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
            if(source==null) throw new IOException("invalid image");
            dest=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
            Canvas canvas=new Canvas(dest);
            canvas.drawColor(Color.BLACK);
            boolean swap=orientation>=5 && orientation<=8;
            float scale=Math.max((float)w/(swap?source.getHeight():source.getWidth()),
                    (float)h/(swap?source.getWidth():source.getHeight()));
            canvas.translate(w/2f,h/2f);canvas.scale(scale,scale);
            switch(orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: canvas.scale(-1,1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: canvas.rotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: canvas.scale(1,-1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: canvas.rotate(90); canvas.scale(1,-1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: canvas.rotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: canvas.rotate(-90); canvas.scale(1,-1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: canvas.rotate(-90); break;
            }
            canvas.drawBitmap(source,-source.getWidth()/2f,-source.getHeight()/2f,new Paint(Paint.FILTER_BITMAP_FLAG));
            temp=File.createTempFile(prefix,".part",dir);
            try(FileOutputStream out=new FileOutputStream(temp)) {
                if(!dest.compress(Bitmap.CompressFormat.JPEG,90,out)) throw new IOException("encode");
                out.getFD().sync();
            }
            File done=temp;temp=null;return done;
        } catch (RuntimeException | OutOfMemoryError error) { throw new IOException("decode",error); }
        finally { if(source!=null)source.recycle();if(dest!=null)dest.recycle();if(temp!=null)temp.delete(); }
    }
}
