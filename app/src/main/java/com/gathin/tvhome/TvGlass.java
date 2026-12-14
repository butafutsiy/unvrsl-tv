package com.gathin.tvhome;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;

/** Shared material hierarchy for native TV screens. No external runtime or per-frame blur. */
final class TvGlass {
    static final int TEXT=0xfff5f5fa, SECONDARY=0xffc4c4cc, GREEN=0xff83dba9;
    static final int FOCUS=0xfff5f5fa, PRESSED=0xffd5d5db, INK=0xff171719;
    private TvGlass(){}
    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable surface(Context c,int radius,int top,int bottom,int rim){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom});
        d.setCornerRadius(dp(c,radius));d.setStroke(dp(c,1),rim);return d;
    }
    static Drawable panel(View target,View root,int radius,int strength){
        if(root!=null)return new AdaptiveGlass.Surface(target,root,strength,dp(target.getContext(),radius));
        return surface(target.getContext(),radius,0xf2000000|new Design(target.getContext()).tint,0xf217181c,0x38ffffff);
    }
    static StateListDrawable card(View target,View root,int radius,int strength){
        Context c=target.getContext();StateListDrawable d=new StateListDrawable();
        d.addState(new int[]{-android.R.attr.state_enabled},surface(c,radius,0x16ffffff,0x08ffffff,0x12ffffff));
        d.addState(new int[]{android.R.attr.state_pressed},surface(c,radius,PRESSED,PRESSED,0x70ffffff));
        d.addState(new int[]{android.R.attr.state_focused},new Design(c).focus(c,radius));
        d.addState(new int[]{android.R.attr.state_activated},surface(c,radius,0xe546494b,0xe52b3030,new Design(c).accent));
        d.addState(new int[]{},panel(target,root,radius,strength));
        return d;
    }
}
