package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The real Home hierarchy stays measured at TV resolution; only its presentation is scaled. */
final class LiveScreenEditor {
    private final MainActivity activity;
    private final FrameLayout home,parent,overlay;
    private final LinearLayout controls;
    private final SharedPreferences prefs;
    private final Runnable changed,closed;
    private final int oldDescendants;
    private final float oldX,oldY,oldPivotX,oldPivotY,oldScaleX,oldScaleY;
    private final android.graphics.drawable.Drawable oldParentBackground;
    private final View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->fit();
    private boolean ended,lowerPreview;
    private String category="clock";
    LiveScreenEditor(MainActivity a,FrameLayout root,String section,Runnable changed,Runnable closed){
        if(java.util.Arrays.asList("clock","widgets","dock","glass","wallpaper").contains(section))category=section;
        activity=a;home=root;parent=(FrameLayout)root.getParent();this.changed=changed;this.closed=closed;
        prefs=a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        oldDescendants=root.getDescendantFocusability();oldX=root.getTranslationX();oldY=root.getTranslationY();
        oldPivotX=root.getPivotX();oldPivotY=root.getPivotY();oldScaleX=root.getScaleX();oldScaleY=root.getScaleY();
        oldParentBackground=parent.getBackground();parent.setBackgroundColor(0xff111113);
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        overlay=new FrameLayout(a);
        overlay.setFocusable(false);
        controls=new LinearLayout(a);controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(24),dp(10),dp(24),dp(12));controls.setBackgroundResource(R.drawable.unvrsl_settings_background);
        FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-1,Math.max(dp(160),(int)(parent.getHeight()*.45f)),Gravity.BOTTOM);
        overlay.addView(controls,cp);parent.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        parent.addOnLayoutChangeListener(resize);
        fit();render();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private void fit(){
        if(ended||home.getWidth()<=0||home.getHeight()<=0)return;
        int w=parent.getWidth(),h=parent.getHeight();
        int panel=Math.min(h*55/100,Math.max(dp(160),(int)(h*.45f)));
        ViewGroup.LayoutParams lp=controls.getLayoutParams();if(lp.height!=panel){lp.height=panel;controls.setLayoutParams(lp);}
        float scale=Math.min((w-dp(40))/(float)home.getWidth(),(h-panel-dp(20))/(float)home.getHeight());
        scale=Math.max(.1f,Math.min(.9f,scale));
        home.setPivotX(0);home.setPivotY(0);home.setScaleX(scale);home.setScaleY(scale);
        home.setTranslationX((w-home.getWidth()*scale)/2);home.setTranslationY(dp(8));
        home.invalidate();
    }
    private TextView text(String value,int sp){
        TextView t=new TextView(activity);t.setText(value);t.setTextSize(sp);t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);t.setIncludeFontPadding(false);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private TextView button(String value,Runnable action){
        TextView t=text(value,15);t.setPadding(dp(9),dp(3),dp(9),dp(3));t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setBackgroundResource(R.drawable.settings_choice_bg);t.setFocusable(true);t.setClickable(true);t.setOnClickListener(v->action.run());return t;
    }
    private void add(LinearLayout row,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(46),1);p.setMargins(dp(4),dp(3),dp(4),dp(3));row.addView(v,p);}
    private LinearLayout row(LinearLayout into){LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);into.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;}
    private String cycle(String[] choices,String current,int delta){int i=SceneSettings.index(current,choices);return choices[(i+choices.length+delta)%choices.length];}
    private interface Step {void move(int delta);}
    private void option(LinearLayout row,String title,java.util.function.Supplier<String> value,Step step){
        LinearLayout cell=new LinearLayout(activity);cell.setGravity(Gravity.CENTER_VERTICAL);cell.setOrientation(LinearLayout.HORIZONTAL);
        TextView t=text(title+"\n"+value.get(),14);t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView minus=button("‹",()->{step.move(-1);changed.run();t.setText(title+"\n"+value.get());});
        TextView plus=button("›",()->{step.move(1);changed.run();t.setText(title+"\n"+value.get());});
        minus.setContentDescription("Предыдущее: "+title);plus.setContentDescription("Следующее: "+title);
        cell.addView(minus,new LinearLayout.LayoutParams(dp(40),-1));cell.addView(t,new LinearLayout.LayoutParams(0,-1,1));cell.addView(plus,new LinearLayout.LayoutParams(dp(40),-1));
        add(row,cell);
    }
    private void string(LinearLayout row,String title,String key,String[] values,String[] labels,java.util.function.Supplier<String> current){
        option(row,title,()->labels[SceneSettings.index(current.get(),values)],n->prefs.edit().putString(key,cycle(values,current.get(),n)).apply());
    }
    private void number(LinearLayout row,String title,String key,int[] values,java.util.function.IntSupplier current){
        option(row,title,()->current.getAsInt()+"%",n->{int i=0;while(i<values.length-1&&values[i]<current.getAsInt())i++;
            prefs.edit().putInt(key,values[(i+values.length+n)%values.length]).apply();});
    }
    private void render(){
        controls.removeAllViews();
        LinearLayout header=row(controls);
        TextView title=text("Настройки экрана  ·  живой предпросмотр",19);title.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(40),1));
        TextView done=button("Готово",this::close);header.addView(done,new LinearLayout.LayoutParams(dp(108),dp(40)));
        LinearLayout tabs=row(controls);
        String[] ids={"clock","widgets","dock","glass","wallpaper"},titles={"Часы","Виджеты","Dock","Стекло","Обои"};
        TextView active=null;
        for(int i=0;i<ids.length;i++){final String id=ids[i];TextView t=button(titles[i],()->{if(!"widgets".equals(id)&&lowerPreview){lowerPreview=false;activity.previewControlCenter(false);}category=id;render();});t.setSelected(id.equals(category));add(tabs,t);if(id.equals(category))active=t;}
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body);
        controls.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        SceneSettings scene=new SceneSettings(activity);
        if("clock".equals(category)){
            LinearLayout r=row(body);
            string(r,"Композиция","scene_layout",SceneSettings.IDS,SceneSettings.NAMES,scene::baseLayout);
            string(r,"Шрифт","scene_font",SceneSettings.FONTS,SceneSettings.FONT_NAMES,scene::font);
            number(r,"Размер","scene_size",new int[]{70,85,100,115,130,150},scene::size);
            LinearLayout r2=row(body);
            string(r2,"Положение","scene_position",new String[]{"auto","left","center","right"},new String[]{"Авто","Слева","Центр","Справа"},scene::position);
            option(r2,"Глубина",()->scene.depth()?"Вкл":"Выкл",n->prefs.edit().putBoolean("scene_depth",!scene.depth()).apply());
            string(r2,"Формат",Config.CLOCK_FORMAT_KEY,new String[]{"system","12","24"},new String[]{"Системный","12 часов","24 часа"},()->prefs.getString(Config.CLOCK_FORMAT_KEY,"system"));
        }else if("widgets".equals(category)){
            HubData d=new HubData(activity);int p=d.profile();
            LinearLayout previewRow=row(body);
            add(previewRow,button(lowerPreview?"Показать главный экран":"Показать нижний экран",()->{
                lowerPreview=!lowerPreview;activity.previewControlCenter(lowerPreview);render();
            }));
            String[] profiles={"Основной","Семейный","Личный"};
            add(previewRow,button("Профиль · "+profiles[p],()->{d.profile((p+1)%3);changed.run();render();}));
            for(int i=0;i<ScenePolicy.KEYS.length;i++){
                final String k=ScenePolicy.KEYS[i];LinearLayout r=row(body);
                option(r,ScenePolicy.NAMES[i],()->ScenePolicy.PLACE_NAMES[SceneSettings.index(d.enabled(p,k)?d.place(p,k):"off",ScenePolicy.PLACES)],n->{
                    String v=cycle(ScenePolicy.PLACES,d.enabled(p,k)?d.place(p,k):"off",n);d.put(p,k+"_place",v);d.enabled(p,k,!"off".equals(v));
                    boolean showLower="hub".equals(d.zone(p,k,scene.layout()));
                    if(showLower!=lowerPreview){lowerPreview=showLower;activity.previewControlCenter(showLower);}
                });
                option(r,"Фон",()->ScenePolicy.STYLE_NAMES[SceneSettings.index(d.style(p,k),ScenePolicy.STYLES)],n->d.put(p,k+"_style",cycle(ScenePolicy.STYLES,d.style(p,k),n)));
                option(r,"Размер",()->new String[]{"S","M","L"}[SceneSettings.index(d.size(p,k),HubData.SIZES)],n->d.put(p,k+"_size",cycle(HubData.SIZES,d.size(p,k),n)));
            }
        }else if("wallpaper".equals(category)){
            LinearLayout r=row(body);TextView value=text(activity.liveWallpaperName(),15);value.setMaxLines(1);value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(r,button("‹ Предыдущие",()->activity.liveWallpaperStep(-1,()->value.setText(activity.liveWallpaperName()))));
            add(r,value);add(r,button("Следующие ›",()->activity.liveWallpaperStep(1,()->value.setText(activity.liveWallpaperName()))));
            TextView note=text("Выбор среди добавленных обоев, включая вариант без фона. Импорт – в разделе «Обои и ожидание».",13);note.setTextColor(0xffc4c4cc);body.addView(note);
        }else if("dock".equals(category)){
            DockOptions dock=new DockOptions(activity);LinearLayout r=row(body);
            number(r,"Размер","scene_dock_scale",new int[]{70,75,80,85,90,95,100},dock::scale);
            string(r,"Форма",DockOptions.SHAPE,DockOptions.SHAPES,new String[]{"Мягкая","Скруглённая","Капсула"},dock::shape);
            string(r,"Подложка",DockOptions.SURFACE,DockOptions.SURFACES,new String[]{"Стекло","Плотная","Без фона"},dock::surface);
            LinearLayout r2=row(body);
            option(r2,"Отступ",()->dock.inset()+" dp",n->prefs.edit().putInt(DockOptions.INSET,(dock.inset()+40+n*8)%40).apply());
            string(r2,"Подписи",DockOptions.NAMES,DockOptions.NAME_MODES,new String[]{"При выборе","Всегда","Скрыть"},dock::names);
            string(r2,"Карточки","scene_tile_style",new String[]{"theme","banner","uniform"},new String[]{"По теме","Баннеры","Иконки"},()->prefs.getString("scene_tile_style","theme"));
        }else{
            LinearLayout r=row(body);number(r,"Стекло","scene_glass",new int[]{0,10,20,30,40,50,60,65,70,80,90,100},scene::glass);
            TextView note=text("Изменения интенсивности видны на Dock и стеклянных виджетах.",13);note.setTextColor(0xffc4c4cc);body.addView(note);
        }
        if(active!=null)active.requestFocus();else done.requestFocus();
    }
    void close(){
        if(ended)return;ended=true;if(lowerPreview)activity.previewControlCenter(false);parent.removeOnLayoutChangeListener(resize);parent.removeView(overlay);
        home.setScaleX(oldScaleX);home.setScaleY(oldScaleY);home.setPivotX(oldPivotX);home.setPivotY(oldPivotY);
        home.setTranslationX(oldX);home.setTranslationY(oldY);home.setDescendantFocusability(oldDescendants);
        parent.setBackground(oldParentBackground);closed.run();
    }
}