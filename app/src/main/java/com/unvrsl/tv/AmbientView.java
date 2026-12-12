package com.unvrsl.tv;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Low frequency procedural animation; no video decoder, stops off screen. */
final class AmbientView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] colors={0xff121927,0xff26495b,0xff1a3341};
    private final int delay;
    AmbientView(Context context,int delay){super(context);this.delay=delay;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);setFocusable(false);}
    @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight();double phase=android.os.SystemClock.uptimeMillis()/18000.0;float x=(float)(w*(.5+.4*Math.sin(phase))),y=(float)(h*(.5+.35*Math.cos(phase*.7)));paint.setShader(new RadialGradient(x,y,Math.max(w,h)*.85f,colors,null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,paint);paint.setShader(null);if(isShown()&&hasWindowFocus())postInvalidateDelayed(delay);}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)invalidate();}
}
