package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Independently selectable surface, focus, foreground and interface type. */
final class Design {
    static final String[] KEYS={"ui_surface","ui_accent","ui_text","ui_font"};
    static final String[] TITLES={"Материал","Акцент","Текст","Шрифт меню"};
    static final String[][] VALUES={
        {"mist","smoke","warm","night"},
        {"ice","mint","peach","iris","rose","snow"},
        {"snow","ivory","cool"},
        {"sans-serif","sans-serif-medium","sans-serif-condensed","serif","monospace"}
    };
    static final String[][] LABELS={
        {"Мягкое стекло","Графит","Бронза","Ночной матовый"},
        {"Лёд","Мята","Персик","Сирень","Роза","Белый"},
        {"Белый","Слоновая кость","Холодный"},
        {"Обычный","Средний","Узкий","С засечками","Моно"}
    };
    static final int[] ACCENTS={0xffa4daff,0xff98e8c7,0xffffbf91,0xffcbbaff,0xffffb6cd,0xfff9f9ff};
    static final int[] TINTS={0x273342,0x232428,0x412f29,0x101115};
    static final int[] TEXT={0xfffafbff,0xfffff1dd,0xffdaeaff};
    private static final int[] OPACITY={112,173,145,244};
    final int surface,accent,text,tint;
    final Typeface face;
    static String value(SharedPreferences p,int i){
        String[] choices=VALUES[i];
        return choices[SceneSettings.index(p.getString(KEYS[i],choices[0]),choices)];
    }
    Design(Context c){
        SharedPreferences p=c.getSharedPreferences(Config.SETTINGS_NAME,0);
        surface=SceneSettings.index(value(p,0),VALUES[0]);
        tint=TINTS[surface];
        accent=ACCENTS[SceneSettings.index(value(p,1),VALUES[1])];
        text=TEXT[SceneSettings.index(value(p,2),VALUES[2])];
        face=Typeface.create(value(p,3),Typeface.NORMAL);
    }
    int shade(int color){
        int alpha=Math.max(color>>>24,OPACITY[surface]);
        return (alpha<<24)|tint;
    }
    GradientDrawable focus(Context c,int radius){
        return TvGlass.surface(c,radius,0xfffafbff,accent,0xeeffffff);
    }
    StateListDrawable row(Context c,int radius){
        StateListDrawable d=new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed},TvGlass.surface(c,radius,accent,accent,0xbbffffff));
        d.addState(new int[]{android.R.attr.state_focused},focus(c,radius));
        GradientDrawable active=TvGlass.surface(c,radius,0x35ffffff,0x18ffffff,accent);
        d.addState(new int[]{android.R.attr.state_selected},active);
        d.addState(new int[]{android.R.attr.state_activated},TvGlass.surface(c,radius,0x35ffffff,0x18ffffff,accent));
        d.addState(new int[]{},TvGlass.surface(c,radius,0x19ffffff,0x08ffffff,0x26ffffff));
        return d;
    }
    void style(View v,boolean settings){
        if(v instanceof TextView){
            TextView t=(TextView)v;
            t.setTypeface(face,t.getTypeface()==null?Typeface.NORMAL:t.getTypeface().getStyle());
            if(settings&&t.isFocusable()){
                t.setBackground(row(t.getContext(),16));
                t.setTextColor(ink());
            }else if(!t.isFocusable()&&!t.getTextColors().isStateful()){
                t.setTextColor(t.getTextSize()>=20*t.getResources().getDisplayMetrics().scaledDensity?text:0xd9ffffff);
            }
        }
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)style(group.getChildAt(i),settings);
        }
    }
    android.content.res.ColorStateList ink(){
        return new android.content.res.ColorStateList(new int[][]{
            {-android.R.attr.state_enabled},{android.R.attr.state_pressed},{android.R.attr.state_focused},{}
        },new int[]{0x80ffffff,TvGlass.INK,TvGlass.INK,text});
    }
    static final class Dialog extends android.app.AlertDialog.Builder {
        Dialog(Context c){super(c);}
        @Override public android.app.AlertDialog create(){
            android.app.AlertDialog dialog=super.create();
            android.view.Window window=dialog.getWindow();
            if(window!=null){
                Context c=getContext();
                Design theme=new Design(c);
                GradientDrawable bg=TvGlass.surface(c,26,0xf5000000|theme.tint,0xfd17181c,0x55ffffff);
                int x=TvGlass.dp(c,18),y=TvGlass.dp(c,14);
                if(android.os.Build.VERSION.SDK_INT>=29)bg.setPadding(x,y,x,y);
                if(android.os.Build.VERSION.SDK_INT>=29)window.setBackgroundDrawable(bg);
                window.getDecorView().post(()->{
                    if(!dialog.isShowing())return;
                    theme.style(window.getDecorView(),false);
                    for(int i=-3;i<=-1;i++){
                        android.widget.Button b=dialog.getButton(i);
                        if(b!=null){b.setBackground(theme.row(c,18));b.setTextColor(theme.ink());}
                    }
                    android.widget.ListView list=dialog.getListView();
                    if(list!=null)list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){
                        public void onChildViewAdded(View parent,View child){theme.style(child,false);}
                        public void onChildViewRemoved(View parent,View child){}
                    });
                });
            }
            return dialog;
        }
    }
}
