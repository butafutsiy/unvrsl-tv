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
        controls.setPadding(dp(14),dp(18),dp(14),dp(12));controls.setBackgroundResource(R.drawable.unvrsl_settings_background);
        tabs=new LinearLayout(a);
        FrameLayout.LayoutParams rail=new FrameLayout.LayoutParams(1,-2,Gravity.START|Gravity.BOTTOM);
        rail.setMargins(dp(12),0,0,dp(18));overlay.addView(tabs,rail);
        overlay.addView(controls,new FrameLayout.LayoutParams(dp(330),-1,Gravity.END));
        parent.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        parent.addOnLayoutChangeListener(resize);
        fit();render();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private final EditHistory history=new EditHistory();
    private LinearLayout tabs;
    private ScrollView scroll;
    private TextView undo;
    private View currentTab;
    private int index;
    private final java.util.List<View> entries=new java.util.ArrayList<>();

    private java.util.Map<String,Object> snapshot(){
        java.util.Map<String,Object> values=new java.util.LinkedHashMap<>();
        java.util.Map<String,?> main=prefs.getAll();
        for(String key:new String[]{"scene_layout","scene_font","scene_size","scene_position","scene_depth",
                Config.CLOCK_FORMAT_KEY,DockOptions.SCALE,DockOptions.SHAPE,DockOptions.SURFACE,DockOptions.INSET,
                DockOptions.NAMES,"scene_tile_style","scene_glass"})values.put(key,main.get(key));
        java.util.Map<String,?> hub=activity.getSharedPreferences("unvrsl_hub",0).getAll();
        values.put("hub/profile",hub.get("profile"));
        for(int p=0;p<3;p++)for(String widget:ScenePolicy.KEYS)for(String suffix:new String[]{"_enabled","_place","_size","_style"}){
            String key="p"+p+"_"+widget+suffix;
            values.put("hub/"+key,hub.get(key));
        }
        return values;
    }
    private void commit(Runnable action){
        java.util.Map<String,Object> old=snapshot();action.run();history.record(old,snapshot());
        changed.run();updateUndo();
    }
    private void updateUndo(){
        undo.setEnabled(history.available());undo.setAlpha(history.available()?1f:.38f);
    }
    private void revert(){
        EditHistory.Delta delta=history.undo(snapshot());
        if(delta==null){
            android.widget.Toast.makeText(activity,"Параметр уже изменён на другом устройстве",android.widget.Toast.LENGTH_SHORT).show();
        }else{
            SharedPreferences.Editor main=prefs.edit(),hub=activity.getSharedPreferences("unvrsl_hub",0).edit();
            for(java.util.Map.Entry<String,Object> e:delta.before.entrySet()){
                String key=e.getKey();boolean local=key.startsWith("hub/");
                SharedPreferences.Editor edit=local?hub:main;if(local)key=key.substring(4);
                Object v=e.getValue();
                if(v==null)edit.remove(key);
                else if(v instanceof String)edit.putString(key,(String)v);
                else if(v instanceof Boolean)edit.putBoolean(key,(Boolean)v);
                else if(v instanceof Integer)edit.putInt(key,(Integer)v);
            }
            main.apply();hub.apply();changed.run();
        }
        render();if(history.available())undo.requestFocus();
    }
    boolean back(){
        if(!tabs.hasFocus()){currentTab.requestFocus();return true;}
        return false;
    }
    private void fit(){
        if(ended||home.getWidth()<=0||home.getHeight()<=0)return;
        int w=parent.getWidth(),h=parent.getHeight();
        int panel=Math.min(w/2,Math.max(dp(306),Math.round(w*.39f)));
        ViewGroup.LayoutParams lp=controls.getLayoutParams();
        if(lp.width!=panel){lp.width=panel;controls.setLayoutParams(lp);}
        int left=w-panel;
        FrameLayout.LayoutParams tabParams=(FrameLayout.LayoutParams)tabs.getLayoutParams();
        if(tabParams.width!=left-dp(24)){tabParams.width=left-dp(24);tabs.setLayoutParams(tabParams);}
        float scale=Math.min((left-dp(28))/(float)home.getWidth(),(h-dp(92))/(float)home.getHeight());
        scale=Math.max(.1f,Math.min(.9f,scale));
        home.setPivotX(0);home.setPivotY(0);home.setScaleX(scale);home.setScaleY(scale);
        home.setTranslationX((left-home.getWidth()*scale)/2);
        home.setTranslationY((h-dp(60)-home.getHeight()*scale)/2);
    }
    private TextView text(String value,int sp){
        TextView t=new TextView(activity);t.setText(value);t.setTextSize(sp);t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);t.setIncludeFontPadding(false);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private TextView button(String value,Runnable action){
        TextView t=text(value,14);t.setPadding(dp(6),0,dp(6),0);t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setBackgroundResource(R.drawable.rail_item);t.setTextColor(activity.getColorStateList(R.color.deck_ink));
        t.setFocusable(true);t.setOnClickListener(v->action.run());return t;
    }
    private void add(LinearLayout row,View v){
        boolean tab=row==tabs;
        LinearLayout.LayoutParams p=tab?new LinearLayout.LayoutParams(0,dp(46),1):new LinearLayout.LayoutParams(-1,dp(49));
        p.setMargins(dp(3),dp(3),dp(3),dp(3));row.addView(v,p);
        if(!tab&&v.isFocusable()){
            int k=entries.size();entries.add(v);
            v.setOnFocusChangeListener((view,focused)->{if(focused)index=k;});
        }
    }
    private LinearLayout row(LinearLayout into){
        LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.VERTICAL);
        into.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;
    }
    private String cycle(String[] choices,String current,int delta){int i=SceneSettings.index(current,choices);return choices[(i+choices.length+delta)%choices.length];}
    private interface Step {void move(int delta);}
    private void option(LinearLayout row,String title,java.util.function.Supplier<String> value,Step step){
        LinearLayout cell=new LinearLayout(activity);cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(13),0,dp(9),0);cell.setBackgroundResource(R.drawable.rail_item);cell.setFocusable(true);
        TextView label=text(title,15),current=text("",14);
        label.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);current.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        for(TextView t:new TextView[]{label,current}){
            t.setDuplicateParentStateEnabled(true);t.setTextColor(activity.getColorStateList(R.color.deck_ink));
            t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        cell.addView(label,new LinearLayout.LayoutParams(0,-1,.42f));
        cell.addView(current,new LinearLayout.LayoutParams(0,-1,.58f));
        Runnable update=()->{current.setText("‹  "+value.get()+"  ›");cell.setContentDescription(title+", "+value.get());};
        Step apply=delta->{commit(()->step.move(delta));update.run();};
        cell.setOnClickListener(v->apply.move(1));
        cell.setOnKeyListener((v,key,e)->{
            if(key!=android.view.KeyEvent.KEYCODE_DPAD_LEFT&&key!=android.view.KeyEvent.KEYCODE_DPAD_RIGHT)return false;
            if(e.getAction()==android.view.KeyEvent.ACTION_DOWN&&e.getRepeatCount()%3==0)
                apply.move(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
            return true;
        });
        update.run();add(row,cell);
    }
    private void string(LinearLayout row,String title,String key,String[] values,String[] labels,java.util.function.Supplier<String> current){
        option(row,title,()->labels[SceneSettings.index(current.get(),values)],n->prefs.edit().putString(key,cycle(values,current.get(),n)).apply());
    }
    private void number(LinearLayout row,String title,String key,int[] values,java.util.function.IntSupplier current){
        option(row,title,()->current.getAsInt()+"%",n->prefs.edit().putInt(key,EditHistory.step(values,current.getAsInt(),n)).apply());
    }
    private void render(){
        controls.removeAllViews();tabs.removeAllViews();entries.clear();
        LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);controls.addView(header);
        String[] ids={"clock","widgets","dock","glass","wallpaper"},titles={"Часы","Виджеты","Dock","Стекло","Обои"};
        TextView title=text(titles[SceneSettings.index(category,ids)],22);title.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(44),1));
        undo=button("Отменить",this::revert);undo.setContentDescription("Отменить последнее изменение оформления");
        header.addView(undo,new LinearLayout.LayoutParams(dp(80),dp(40)));updateUndo();
        TextView done=button("Готово",this::close);
        LinearLayout.LayoutParams finish=new LinearLayout.LayoutParams(dp(82),dp(40));finish.leftMargin=dp(6);header.addView(done,finish);
        for(int i=0;i<ids.length;i++){
            String id=ids[i];
            TextView t=button(titles[i],()->{
                if(!id.equals(category)){
                    if(lowerPreview){lowerPreview=false;activity.previewControlCenter(false);}
                    category=id;index=0;render();
                }
                if(!entries.isEmpty())entries.get(Math.min(index,entries.size()-1)).requestFocus();
            });
            t.setSelected(id.equals(category));add(tabs,t);if(id.equals(category))currentTab=t;
        }
        TextView help=text("‹  ›  Изменить     Назад · разделы",12);help.setTextColor(0xffbfcbde);
        controls.addView(help,new LinearLayout.LayoutParams(-1,dp(34)));
        scroll=new ScrollView(activity);scroll.setVerticalScrollBarEnabled(false);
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
            TextView previewButton=button(lowerPreview?"Показать главный экран":"Показать нижний экран",()->{
                lowerPreview=!lowerPreview;activity.previewControlCenter(lowerPreview);render();
            });add(previewRow,previewButton);
            add(previewRow,button("Все под часами",()->{
                commit(()->d.placeAllUnderClock(p));
                if(lowerPreview){lowerPreview=false;activity.previewControlCenter(false);}
                render();
            }));
            String[] profiles={"Основной","Семейный","Личный"};
            add(previewRow,button("Профиль · "+profiles[p],()->{commit(()->d.profile((p+1)%3));render();}));
            for(int i=0;i<ScenePolicy.KEYS.length;i++){
                final String k=ScenePolicy.KEYS[i];LinearLayout r=row(body);
                TextView group=text(ScenePolicy.NAMES[i],16);group.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);group.setPadding(dp(9),dp(10),0,dp(3));r.addView(group,new LinearLayout.LayoutParams(-1,-2));
                option(r,"Расположение",()->ScenePolicy.PLACE_NAMES[SceneSettings.index(d.enabled(p,k)?d.place(p,k):"off",ScenePolicy.PLACES)],n->{
                    String v=cycle(ScenePolicy.PLACES,d.enabled(p,k)?d.place(p,k):"off",n);d.put(p,k+"_place",v);d.enabled(p,k,!"off".equals(v));
                    boolean showLower="hub".equals(d.zone(p,k,scene.layout()));
                    if(showLower!=lowerPreview){lowerPreview=showLower;activity.previewControlCenter(showLower);previewButton.setText(showLower?"Показать главный экран":"Показать нижний экран");}
                });
                option(r,"Фон",()->ScenePolicy.STYLE_NAMES[SceneSettings.index(d.style(p,k),ScenePolicy.STYLES)],n->d.put(p,k+"_style",cycle(ScenePolicy.STYLES,d.style(p,k),n)));
                option(r,"Размер",()->new String[]{"Компактный","Средний","Крупный"}[SceneSettings.index(d.size(p,k),HubData.SIZES)],n->d.put(p,k+"_size",cycle(HubData.SIZES,d.size(p,k),n)));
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
            option(r2,"Отступ",()->dock.inset()+" dp",n->prefs.edit().putInt(DockOptions.INSET,Math.min(32,Math.max(0,dock.inset()+n*8))).apply());
            string(r2,"Подписи",DockOptions.NAMES,DockOptions.NAME_MODES,new String[]{"При выборе","Всегда","Скрыть"},dock::names);
            string(r2,"Карточки","scene_tile_style",new String[]{"theme","banner","uniform"},new String[]{"По теме","Баннеры","Иконки"},()->prefs.getString("scene_tile_style","theme"));
        }else{
            LinearLayout r=row(body);number(r,"Стекло","scene_glass",new int[]{0,10,20,30,40,50,60,65,70,80,90,100},scene::glass);
            TextView note=text("Изменения интенсивности видны на Dock и стеклянных виджетах.",13);note.setTextColor(0xffc4c4cc);body.addView(note);
        }
        if(!entries.isEmpty())entries.get(Math.min(index,entries.size()-1)).requestFocus();else done.requestFocus();
    }
    void close(){
        if(ended)return;ended=true;if(lowerPreview)activity.previewControlCenter(false);parent.removeOnLayoutChangeListener(resize);parent.removeView(overlay);
        home.setScaleX(oldScaleX);home.setScaleY(oldScaleY);home.setPivotX(oldPivotX);home.setPivotY(oldPivotY);
        home.setTranslationX(oldX);home.setTranslationY(oldY);home.setDescendantFocusability(oldDescendants);
        parent.setBackground(oldParentBackground);closed.run();
    }
}