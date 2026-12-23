package com.gathin.tvhome;
import android.content.Context;
import android.graphics.*;
import android.view.View;
/** Small, single-stroke utility symbols; labels remain the only accessibility focus targets. */
final class AtelierGlyph extends View {
    final int kind;int color=0xffd7e3e7;
    final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();
    AtelierGlyph(Context c,int kind){super(c);this.kind=kind;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(1.65f);ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeJoin(Paint.Join.ROUND);}
    void tint(int c){color=c;invalidate();}
    void trace(float... xy){path.reset();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);}
    @Override protected void onDraw(Canvas c){c.save();c.scale(getWidth()/24f,getHeight()/24f);ink.setColor(color);
        switch(kind){
            case 0:c.drawRoundRect(4,3.8f,20,20.2f,3,3,ink);c.drawLine(8,9,16,9,ink);c.drawLine(8,13,14,13,ink);break;
            case 1:path.reset();path.moveTo(6,18);path.cubicTo(.5f,18,1,10.5f,6.6f,10.5f);path.cubicTo(8.5f,3,18.3f,4.7f,18.4f,11.1f);path.cubicTo(24,12,22,18,18,18);path.close();c.drawPath(path,ink);break;
            case 2:trace(3,17,9,11,12.5f,14.5f,20.5f,6.5f);c.drawPath(path,ink);trace(15,6.5f,20.5f,6.5f,20.5f,12);c.drawPath(path,ink);break;
            case 3:trace(12,2.7f,20,6,19.5f,13,17,17.5f,12,21,7,17.5f,4.5f,13,4,6,12,2.7f);c.drawPath(path,ink);trace(8.6f,11.6f,11.2f,14,15.6f,9.5f);c.drawPath(path,ink);break;
            default:for(int j=0;j<2;j++)for(int i=0;i<2;i++)c.drawRoundRect(3+i*10,3+j*10,10+i*10,10+j*10,1.8f,1.8f,ink);
        }c.restore();}
}
