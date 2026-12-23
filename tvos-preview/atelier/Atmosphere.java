package com.unvrsl.tv.tvos;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** An original horizon, drawn once per layout or palette change. No bitmaps or live blur. */
final class Atmosphere extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path ridge=new Path(); Shader sky, planet, halo; float w,h,r,cx,cy;
    final int tone; final boolean quiet;
    private static final int[][] INK={
        {0xff101621,0xff192935,0xff456577,0xff9bb3b0,0xff27404b,0xff142332},
        {0xff181618,0xff2b2226,0xff715343,0xffd2ac87,0xff594040,0xff30242d},
        {0xff10151e,0xff171f32,0xff45435f,0xffa4a0b7,0xff38384a,0xff202633}
    };
    Atmosphere(Context c,int tone,boolean quiet) { super(c); this.tone=AtelierState.limit(tone,0,2); this.quiet=quiet; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
    @Override protected void onSizeChanged(int x,int y,int ox,int oy){
        w=x;h=y; if(w<=0||h<=0)return; int[] c=INK[tone]; cx=w*.79f; cy=h*.47f; r=h*.345f;
        sky=new LinearGradient(0,h,w,0,new int[]{c[0],c[1],c[2]},new float[]{0,.58f,1},Shader.TileMode.CLAMP);
        halo=new RadialGradient(cx,cy,r*1.7f,new int[]{(c[3]&0xffffff)|0x45000000,0x00000000},null,Shader.TileMode.CLAMP);
        planet=new LinearGradient(cx-r,cy+r,cx+r*.62f,cy-r,new int[]{c[5],c[4],c[3]},new float[]{0,.78f,1},Shader.TileMode.CLAMP);
        ridge.reset(); ridge.moveTo(0,h*.88f); ridge.cubicTo(w*.25f,h*.77f,w*.51f,h*.94f,w*.70f,h*.66f);
        ridge.cubicTo(w*.85f,h*.48f,w*.95f,h*.65f,w,h*.48f);ridge.lineTo(w,h);ridge.lineTo(0,h);ridge.close();
    }
    @Override protected void onDraw(Canvas c) {
        if(sky==null)return; p.setStyle(Paint.Style.FILL);p.setColor(-1);p.setShader(sky);c.drawRect(0,0,w,h,p);
        if(!quiet){p.setShader(halo);c.drawCircle(cx,cy,r*1.7f,p);p.setShader(planet);c.drawCircle(cx,cy,r,p);
            p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,w/1600));p.setColor(0x55e6e9e3);
            c.drawArc(cx-r,cy-r,cx+r,cy+r,211,113,false,p);
            p.setStyle(Paint.Style.FILL);p.setColor(0x88202935);c.drawPath(ridge,p);
        } else {p.setShader(null);p.setColor(0x7d0d111a);c.drawRect(0,0,w,h,p);}
    }
}
