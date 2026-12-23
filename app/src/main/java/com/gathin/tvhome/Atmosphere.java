package com.gathin.tvhome;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A single decode of an original mountain aerial. No blur, render loop, network or brand imagery. */
final class Atmosphere extends View {
    private static Bitmap artwork;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    final Rect dst=new Rect(); final int tone;final boolean quiet;
    final ColorFilter grade;
    LinearGradient base,shade,foot;
    Atmosphere(Context c,int tone,boolean quiet){super(c);this.tone=AtelierState.limit(tone,0,2);this.quiet=quiet;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if(artwork==null){BitmapFactory.Options o=new BitmapFactory.Options();ActivityManager m=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
            if(m!=null&&m.isLowRamDevice()||PerformanceMode.low(c))o.inSampleSize=2;o.inScaled=false;artwork=BitmapFactory.decodeResource(getResources(),R.drawable.atelier_aerial,o);}
        grade=tone==0?null:new ColorMatrixColorFilter(tone==1?new float[]{1.14f,.10f,.04f,0,11, .01f,.92f,.01f,0,4,0,.03f,.77f,0,1, 0,0,0,1,0}:new float[]{1.03f,.05f,.04f,0,3, .01f,.81f,.02f,0,0, .03f,.01f,1.10f,0,11, 0,0,0,1,0});
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){if(w<=0||h<=0)return;dst.set(0,0,w,h);
        base=new LinearGradient(0,0,w,h,new int[]{0xff111727,tone==1?0xff403028:tone==2?0xff393048:0xff293a47,0xff121920},null,Shader.TileMode.CLAMP);
        shade=new LinearGradient(0,0,w,0,new int[]{0x98080e18,0x64080e18,0x05080e18},new float[]{0,.42f,1},Shader.TileMode.CLAMP);
        foot=new LinearGradient(0,0,0,h,new int[]{0x16070d17,0x04070d17,0xde0a111c},new float[]{0,.44f,1},Shader.TileMode.CLAMP);}
    @Override protected void onDraw(Canvas c){if(base==null)return;paint.setColor(0xffffffff);paint.setShader(base);c.drawRect(dst,paint);paint.setShader(null);
        if(artwork!=null){paint.setColorFilter(grade);paint.setAlpha(quiet?42:245);c.drawBitmap(artwork,null,dst,paint);paint.setColorFilter(null);paint.setAlpha(255);}
        paint.setShader(shade);c.drawRect(dst,paint);paint.setShader(foot);c.drawRect(dst,paint);paint.setShader(null);}
}
