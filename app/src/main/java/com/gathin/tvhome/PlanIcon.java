package com.gathin.tvhome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Miniature of the same four zones used by the launcher. */
final class PlanIcon extends Drawable {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LayoutPlan plan;
    private final int accent;
    PlanIcon(LayoutPlan plan,int accent){
        this.plan=plan;
        this.accent=accent;
    }
    private void block(Canvas c,float x,float y,float w,float h,int color){
        brush.setColor(color);
        c.drawRoundRect(x,y,x+w,y+h,2,2,brush);
    }
    @Override public void draw(Canvas c){
        int saved=c.save();
        c.translate(getBounds().left,getBounds().top);
        c.scale(getBounds().width()/80f,getBounds().height()/44f);
        block(c,0,0,80,44,0xff252933);
        int left=0,right=0,bottom=0;
        for(String key:ScenePolicy.KEYS){
            switch(plan.zone(key)){
                case "left":block(c,5,5+left++*13,15,11,0x88ffffff);break;
                case "right":block(c,60,5+right++*13,15,11,0x88ffffff);break;
                case "bottom":block(c,5+bottom++*18,21,16,8,0x88ffffff);break;
            }
        }
        block(c,plan==LayoutPlan.PANORAMA?5:28,bottom>0?8:13,24,7,accent);
        block(c,13,34,54,5,0x66ffffff);
        c.restoreToCount(saved);
    }
    @Override public void setAlpha(int alpha){brush.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter filter){brush.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
