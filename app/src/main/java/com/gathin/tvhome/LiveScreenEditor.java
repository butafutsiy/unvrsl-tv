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
    private TextView previewLabel;
    private String selectedWidget="weather";
    private final java.util.Map<String,android.graphics.Bitmap> wallpaperThumbs=new java.util.HashMap<>();
    private final SharedPreferences prefs;
    private final Runnable changed,closed;
    private final int oldDescendants;
    private final float oldX,oldY,oldPivotX,oldPivotY,oldScaleX,oldScaleY;
    private final android.graphics.drawable.Drawable oldParentBackground;
    private final View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->fit();
    private boolean ended,lowerPreview,wallpaperBusy;
    private String category="clock";
    LiveScreenEditor(MainActivity a,FrameLayout root,String section,Runnable changed,Runnable closed){
        if(java.util.Arrays.asList("clock","widgets","dock","glass","wallpaper","presets").contains(section))category=section;
        activity=a;home=root;parent=(FrameLayout)root.getParent();this.changed=changed;this.closed=closed;
        prefs=a.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        oldDescendants=root.getDescendantFocusability();oldX=root.getTranslationX();oldY=root.getTranslationY();
        oldPivotX=root.getPivotX();oldPivotY=root.getPivotY();oldScaleX=root.getScaleX();oldScaleY=root.getScaleY();
        oldParentBackground=parent.getBackground();parent.setBackgroundColor(0xff111113);
        home.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        overlay=new FrameLayout(a);
        overlay.setFocusable(false);
        controls=new LinearLayout(a);controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(20),dp(10),dp(20),dp(10));controls.setBackgroundResource(R.drawable.editor_tray);
        tabs=new LinearLayout(a);tabs.setGravity(Gravity.CENTER_VERTICAL);
        previewLabel=text("Предпросмотр · изменения сразу на экране",12);
        previewLabel.setTextColor(0xffb7b7bf);previewLabel.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams caption=new FrameLayout.LayoutParams(-1,dp(22),Gravity.TOP);
        caption.topMargin=dp(3);overlay.addView(previewLabel,caption);
        FrameLayout.LayoutParams tray=new FrameLayout.LayoutParams(-1,dp(200),Gravity.BOTTOM);
        tray.setMargins(dp(12),0,dp(12),dp(8));overlay.addView(controls,tray);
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
    private int scrollRestore;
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
        if(!tabs.hasFocus()){if(currentTab!=null)currentTab.requestFocus();return true;}
        return false;
    }
    private void fit(){
        if(ended||home.getWidth()<=0||home.getHeight()<=0)return;
        int w=parent.getWidth(),h=parent.getHeight();
        int tray=Math.min(Math.round(h*.54f),Math.max(dp(210),Math.round(h*.46f)));
        ViewGroup.LayoutParams lp=controls.getLayoutParams();
        if(lp.height!=tray){lp.height=tray;controls.setLayoutParams(lp);}
        int top=dp(28), available=Math.max(1,h-tray-top-dp(18));
        float scale=Math.min(Math.max(1,w-dp(40))/(float)home.getWidth(),available/(float)home.getHeight());
        scale=Math.max(.08f,Math.min(.95f,scale));
        home.setPivotX(0);home.setPivotY(0);home.setScaleX(scale);home.setScaleY(scale);
        home.setTranslationX((w-home.getWidth()*scale)/2);
        home.setTranslationY(top+(available-home.getHeight()*scale)/2);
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
        boolean horizontal=row.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p=horizontal?new LinearLayout.LayoutParams(0,dp(tab?37:42),1):new LinearLayout.LayoutParams(-1,dp(42));
        p.setMargins(dp(3),dp(2),dp(3),dp(2));row.addView(v,p);
        if(!tab&&v.isFocusable()){
            int k=entries.size();entries.add(v);
            v.setOnFocusChangeListener((view,focused)->{if(focused)index=k;});
        }
    }
    private LinearLayout row(LinearLayout into){
        LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);
        into.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;
    }
    private String cycle(String[] choices,String current,int delta){int i=SceneSettings.index(current,choices);return choices[(i+choices.length+delta)%choices.length];}
    private interface Step {void move(int delta);}
    private void option(LinearLayout row,String title,java.util.function.Supplier<String> value,Step step){
        LinearLayout cell=new LinearLayout(activity);cell.setOrientation(LinearLayout.VERTICAL);cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(10),dp(5),dp(10),dp(5));cell.setBackgroundResource(R.drawable.rail_item);cell.setFocusable(true);cell.setClickable(true);
        TextView label=text(title,11),current=text("",15);
        label.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);current.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        for(TextView t:new TextView[]{label,current}){
            t.setDuplicateParentStateEnabled(true);t.setTextColor(activity.getColorStateList(R.color.deck_ink));
            t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        label.setAlpha(.76f);
        cell.addView(label,new LinearLayout.LayoutParams(-1,0,1));
        cell.addView(current,new LinearLayout.LayoutParams(-1,0,1));
        Runnable update=()->{current.setText(value.get()+"  ›");cell.setContentDescription(title+", "+value.get());};
        Step apply=delta->{commit(()->step.move(delta));update.run();};
        cell.setOnClickListener(v->apply.move(1));
        // DPAD arrows navigate the grid; OK changes the value, long OK changes it backwards.
        cell.setOnLongClickListener(v->{apply.move(-1);return true;});
        update.run();add(row,cell);cell.getLayoutParams().height=dp(55);
    }
    private void string(LinearLayout row,String title,String key,String[] values,String[] labels,java.util.function.Supplier<String> current){
        option(row,title,()->labels[SceneSettings.index(current.get(),values)],n->prefs.edit().putString(key,cycle(values,current.get(),n)).apply());
    }
    private void number(LinearLayout row,String title,String key,int[] values,java.util.function.IntSupplier current){
        option(row,title,()->current.getAsInt()+"%",n->prefs.edit().putInt(key,EditHistory.step(values,current.getAsInt(),n)).apply());
    }
    private void render(){
        if(ended)return;
        int previousScroll=scrollRestore;scrollRestore=0;
        controls.removeAllViews();tabs.removeAllViews();entries.clear();
        LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);controls.addView(header);
        String[] ids={"clock","widgets","dock","glass","wallpaper","presets"},titles={"Часы","Виджеты","Dock","Стекло","Обои","Сцены"};
        TextView title=text("Настройка экрана",20);title.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(32),1));
        undo=button("Отменить",this::revert);undo.setContentDescription("Отменить последнее изменение оформления");
        header.addView(undo,new LinearLayout.LayoutParams(dp(86),dp(32)));updateUndo();
        TextView done=button("Готово",this::close);done.setBackgroundResource(R.drawable.editor_primary);done.setTextColor(activity.getColorStateList(R.color.editor_primary_ink));
        LinearLayout.LayoutParams finish=new LinearLayout.LayoutParams(dp(82),dp(32));finish.leftMargin=dp(6);header.addView(done,finish);
        for(int i=0;i<ids.length;i++){
            String id=ids[i];
            TextView t=button(titles[i],()->{
                if(!id.equals(category)){
                    if(lowerPreview){lowerPreview=false;activity.previewControlCenter(false);}
                    category=id;index=0;render();
                }
                if(!entries.isEmpty())entries.get(Math.min(index,entries.size()-1)).requestFocus();
            });
            t.setSingleLine(true);t.setTextSize(13);t.setBackgroundResource(R.drawable.glass_segment);t.setSelected(id.equals(category));add(tabs,t);if(id.equals(category))currentTab=t;
        }
        controls.addView(tabs,new LinearLayout.LayoutParams(-1,dp(43)));
        previewLabel.setText(lowerPreview?"Центр управления · изменения сразу":"Главный экран · изменения сразу");
        scroll=new ScrollView(activity);scroll.setVerticalScrollBarEnabled(true);scroll.setFillViewport(false);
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
            LinearLayout chooser=row(body);
            for(int i=0;i<ScenePolicy.KEYS.length;i++){
                final String k=ScenePolicy.KEYS[i];
                TextView choice=button(ScenePolicy.NAMES[i],()->{selectedWidget=k;index=SceneSettings.index(k,ScenePolicy.KEYS);render();});
                choice.setSelected(k.equals(selectedWidget));add(chooser,choice);
            }
            final String k=selectedWidget;
            LinearLayout placement=row(body);
            String[] places={"left","bottom","right","hub","off","auto"};
            String[] labels={"Слева","Под часами","Справа","Центр управления","Скрыть","Авто"};
            for(int i=0;i<places.length;i++){
                final String place=places[i];TextView choice=button(labels[i],()->{
                    commit(()->{d.put(p,k+"_place",place);d.enabled(p,k,!"off".equals(place));});
                    boolean showLower="hub".equals(d.zone(p,k,scene.layout()));
                    if(showLower!=lowerPreview){lowerPreview=showLower;activity.previewControlCenter(showLower);}
                    render();
                });
                choice.setSelected(place.equals(d.enabled(p,k)?d.place(p,k):"off"));add(placement,choice);
            }
            LinearLayout appearance=row(body);
            option(appearance,"Фон",()->ScenePolicy.STYLE_NAMES[SceneSettings.index(d.style(p,k),ScenePolicy.STYLES)],n->d.put(p,k+"_style",cycle(ScenePolicy.STYLES,d.style(p,k),n)));
            option(appearance,"Размер",()->new String[]{"S","M","L"}[SceneSettings.index(d.size(p,k),HubData.SIZES)],n->d.put(p,k+"_size",cycle(HubData.SIZES,d.size(p,k),n)));
            String[] profiles={"Основной","Семейный","Личный"};
            add(appearance,button("Профиль · "+profiles[p],()->{commit(()->d.profile((p+1)%3));render();}));
            LinearLayout extras=row(body);
            add(extras,button(lowerPreview?"Главный экран":"Центр управления",()->{lowerPreview=!lowerPreview;activity.previewControlCenter(lowerPreview);render();}));
            add(extras,button("Все под часами",()->{commit(()->d.placeAllUnderClock(p));if(lowerPreview){lowerPreview=false;activity.previewControlCenter(false);}render();}));
            if("spotify".equals(k))add(extras,button("Доступ к медиа",()->SpotifyWidget.openAccess(activity)));
        }else if("wallpaper".equals(category)){
            LinearLayout r=row(body);TextView value=text(activity.liveWallpaperName(),15);value.setMaxLines(1);value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            add(r,button("‹ Назад",()->wallpaperAction(doneAction->activity.liveWallpaperStep(-1,doneAction))));
            add(r,value);add(r,button("Дальше ›",()->wallpaperAction(doneAction->activity.liveWallpaperStep(1,doneAction))));
            add(r,button("Без обоев",()->wallpaperAction(activity::liveWallpaperClear)));
            TextView note=text(BuiltinWallpapers.modernAvailable(activity)?"UNVRSL Depth 2.0 · 10 обоев":"UNVRSL Depth · базовая коллекция",13);note.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);note.setTextColor(0xffc4c4cc);note.setPadding(dp(6),dp(4),dp(6),dp(4));body.addView(note);
            if(!BuiltinWallpapers.modernAvailable(activity)){
                TextView importHint=text("Коллекция 2.0: добавьте ZIP через мобильный пульт или настройки обоев.",12);importHint.setGravity(Gravity.START);importHint.setPadding(dp(6),dp(3),dp(6),dp(5));importHint.setTextColor(0xffc4c4cc);body.addView(importHint);
            }
            LinearLayout gallery=null;int item=0;
            java.io.File current=activity.phoneWallpaper();
            for(java.io.File file:BuiltinWallpapers.gallery(activity)){
                int columns=activity.getResources().getConfiguration().screenWidthDp>=900?5:3;
                if(item++%columns==0)gallery=row(body);
                LinearLayout tile=new LinearLayout(activity);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER);tile.setPadding(dp(5),dp(4),dp(5),dp(4));tile.setFocusable(true);tile.setClickable(true);tile.setSelected(file.equals(current));tile.setBackgroundResource(R.drawable.rail_item);
                android.widget.ImageView thumb=new android.widget.ImageView(activity);thumb.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                android.graphics.Bitmap image=wallpaperThumbs.get(file.getName());
                if(image==null){android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inSampleSize=8;image=android.graphics.BitmapFactory.decodeFile(file.getPath(),options);if(image!=null)wallpaperThumbs.put(file.getName(),image);}
                thumb.setImageBitmap(image);thumb.setBackgroundResource(R.drawable.editor_thumb);thumb.setClipToOutline(true);tile.addView(thumb,new LinearLayout.LayoutParams(-1,0,1));
                TextView label=text(BuiltinWallpapers.label(activity,file).replace(" · Depth",""),11);label.setMaxLines(2);label.setEllipsize(android.text.TextUtils.TruncateAt.END);label.setDuplicateParentStateEnabled(true);label.setTextColor(activity.getColorStateList(R.color.deck_ink));tile.addView(label,new LinearLayout.LayoutParams(-1,dp(22)));
                tile.setContentDescription(BuiltinWallpapers.label(activity,file)+(file.equals(current)?", выбрано":""));tile.setOnClickListener(v->wallpaperAction(doneAction->activity.liveWallpaperSelect(file,doneAction)));
                add(gallery,tile);tile.getLayoutParams().height=dp(101);
            }
            TextView help=text("OK – применить. Выбор обоев включает глубину; отмена оформления не меняет обои.",12);help.setGravity(Gravity.START);help.setTextColor(0xffc4c4cc);help.setPadding(dp(6),dp(4),dp(6),dp(4));body.addView(help);
        }else if("dock".equals(category)){
            DockOptions dock=new DockOptions(activity);LinearLayout r=row(body);
            number(r,"Размер","scene_dock_scale",new int[]{70,75,80,85,90,95,100},dock::scale);
            string(r,"Форма",DockOptions.SHAPE,DockOptions.SHAPES,new String[]{"Мягкая","Скруглённая","Капсула"},dock::shape);
            string(r,"Подложка",DockOptions.SURFACE,DockOptions.SURFACES,new String[]{"Стекло","Плотная","Без фона"},dock::surface);
            LinearLayout r2=row(body);
            option(r2,"Отступ",()->dock.inset()+" dp",n->prefs.edit().putInt(DockOptions.INSET,Math.min(32,Math.max(0,dock.inset()+n*8))).apply());
            string(r2,"Подписи",DockOptions.NAMES,DockOptions.NAME_MODES,new String[]{"При выборе","Всегда","Скрыть"},dock::names);
            string(r2,"Карточки","scene_tile_style",new String[]{"theme","banner","uniform"},new String[]{"По теме","Баннеры","Иконки"},()->prefs.getString("scene_tile_style","theme"));
        }else if("presets".equals(category)){
            LinearLayout r=row(body);
            add(r,button("Clean",()->preset("cinema","sans-serif-light",100,60,"soft",false)));
            add(r,button("Panorama",()->preset("horizon","sans-serif-condensed",100,75,"rounded",true)));
            add(r,button("Minimal",()->preset("compact","sans-serif-light",85,40,"capsule",false)));
            LinearLayout r2=row(body);
            add(r2,button("OLED Night",()->preset("oled","sans-serif-light",80,0,"soft",false)));
            add(r2,button("Studio Left",()->preset("studio_left","sans-serif",100,65,"rounded",false)));
            add(r2,button("Studio Right",()->preset("studio_right","sans-serif",100,65,"rounded",false)));
            LinearLayout r3=row(body);add(r3,button("Soft Glass",()->glassPreset("sans-serif-light")));add(r3,button("Nothing Dot",()->glassPreset("dot")));
            TextView note=text("Soft Glass и Nothing Dot также размещают четыре виджета. Обои, приложения и данные сохраняются.",12);note.setTextColor(0xffb7b7bf);body.addView(note);
        }else{
            LinearLayout r=row(body);number(r,"Стекло","scene_glass",new int[]{0,10,20,30,40,50,60,65,70,80,90,100},scene::glass);
            TextView note=text("Изменения интенсивности видны на Dock и стеклянных виджетах.",13);note.setTextColor(0xffc4c4cc);body.addView(note);
        }
        if(!entries.isEmpty())entries.get(Math.min(index,entries.size()-1)).requestFocus();else done.requestFocus();
        if(previousScroll>0)scroll.post(()->{if(!ended)scroll.scrollTo(0,previousScroll);});
    }
    private void wallpaperAction(java.util.function.Consumer<Runnable> action){
        if(wallpaperBusy||ended)return;wallpaperBusy=true;
        action.accept(()->{wallpaperBusy=false;if(!ended){scrollRestore=scroll.getScrollY();render();}});
    }
    void collectionChanged(){if(!ended&&"wallpaper".equals(category)){wallpaperThumbs.clear();scrollRestore=scroll.getScrollY();render();}}
    private void glassPreset(String font){
        commit(()->{prefs.edit().putString("scene_layout","horizon").putString("scene_font",font).putInt("scene_size",100).putInt("scene_glass",65).putString("scene_position","auto").putString(DockOptions.SHAPE,"rounded").putString(DockOptions.SURFACE,"glass").putString("scene_tile_style","uniform").putBoolean("scene_depth",true).apply();HubData data=new HubData(activity);data.softGlassLayout(data.profile());});render();
    }
    private void preset(String layout,String font,int size,int glass,String shape,boolean depth){
        commit(()->prefs.edit().putString("scene_layout",layout).putString("scene_font",font).putInt("scene_size",size).putInt("scene_glass",glass).putString("scene_position","auto").putString(DockOptions.SHAPE,shape).putString(DockOptions.SURFACE,"glass").putBoolean("scene_depth",depth).apply());
        render();
    }
    void close(){
        if(ended)return;ended=true;if(lowerPreview)activity.previewControlCenter(false);parent.removeOnLayoutChangeListener(resize);parent.removeView(overlay);
        home.setScaleX(oldScaleX);home.setScaleY(oldScaleY);home.setPivotX(oldPivotX);home.setPivotY(oldPivotY);
        home.setTranslationX(oldX);home.setTranslationY(oldY);home.setDescendantFocusability(oldDescendants);
        wallpaperThumbs.clear();parent.setBackground(oldParentBackground);closed.run();
    }
}