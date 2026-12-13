package com.gathin.tvhome;
import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** A single explicit snapshot of this launcher window, not of other applications or the display. */
final class ViewScreenshot {
    private ViewScreenshot(){}
    static void capture(Activity a,CompletableFuture<Bitmap> result){
        View decor=a.getWindow().getDecorView();
        int width=decor.getWidth(),height=decor.getHeight();
        if(width<=0||height<=0){result.completeExceptionally(new IOException("Window not laid out"));return;}
        float scale=Math.min(1f,Math.min(960f/width,540f/height));
        Bitmap bitmap=Bitmap.createBitmap(Math.max(1,Math.round(width*scale)),Math.max(1,Math.round(height*scale)),Bitmap.Config.ARGB_8888);
        try{
            PixelCopy.request(a.getWindow(),bitmap,code->{
                if(code==PixelCopy.SUCCESS){if(!result.complete(bitmap))bitmap.recycle();}
                else{bitmap.recycle();result.completeExceptionally(new IOException("PixelCopy "+code));}
            },new Handler(Looper.getMainLooper()));
        }catch(RuntimeException e){bitmap.recycle();result.completeExceptionally(e);}
    }
}