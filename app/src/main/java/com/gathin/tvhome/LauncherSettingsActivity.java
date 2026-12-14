package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Remote-friendly settings owned by the launcher; system settings stay one row away. */
public final class LauncherSettingsActivity extends Activity {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    static final String EXTRA_REORDER = "com.gathin.tvhome.extra.REORDER_FROM_SETTINGS";
    static final String EXTRA_LIVE_EDITOR="com.gathin.tvhome.extra.LIVE_SCREEN_EDITOR";
    static final String EXTRA_EDITOR_SECTION="com.gathin.tvhome.extra.EDITOR_SECTION";
    private SharedPreferences choices;
    private final int[] navIds={R.id.settingsNav0,R.id.settingsNav1,R.id.settingsNav2,R.id.settingsNav3,R.id.settingsNav4,R.id.settingsNav5,R.id.settingsNav6};
    private final int[] pageIds={R.id.settingsPage0,R.id.settingsPage1,R.id.settingsPage2,R.id.settingsPage3,R.id.settingsPage4,R.id.settingsPage5,R.id.settingsPage6};
    private int category=0;
    private final View[] lastRow=new View[pageIds.length];
    private void enterPage(int n){
        if(n!=category)showCategory(n);
        View last=lastRow[n];
        if(last!=null&&last.isShown()&&last.requestFocus())return;
        for(View item:findViewById(pageIds[n]).getFocusables(View.FOCUS_FORWARD)){
            if(item.isShown()&&item.requestFocus())break;
        }
    }
    private void returnToRail(){
        View focus=getCurrentFocus();
        if(focus!=null)lastRow[category]=focus;
        findViewById(navIds[category]).requestFocus();
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        int key=event.getKeyCode();
        if(key==android.view.KeyEvent.KEYCODE_BACK&&findViewById(R.id.settingsContentScroll).hasFocus()){
            if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled())returnToRail();
            return true;
        }
        if(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT&&event.getAction()==android.view.KeyEvent.ACTION_DOWN
                &&findViewById(R.id.settingsContentScroll).hasFocus()){
            View v=getCurrentFocus(),next=v==null?null:v.focusSearch(View.FOCUS_LEFT);
            for(int id:navIds)if(next==null||next.getId()==id){returnToRail();return true;}
        }
        return super.dispatchKeyEvent(event);
    }
    private void showCategory(int selected){
        category=Math.max(0,Math.min(pageIds.length-1,selected));
        for(int i=0;i<pageIds.length;i++){
            findViewById(pageIds[i]).setVisibility(i==category?View.VISIBLE:View.GONE);
            findViewById(navIds[i]).setSelected(i==category);
        }
        android.widget.ScrollView scroll=findViewById(R.id.settingsContentScroll);scroll.scrollTo(0,0);
    }
    private void editor(String section){
        setResult(RESULT_OK,new Intent().putExtra(EXTRA_LIVE_EDITOR,true).putExtra(EXTRA_EDITOR_SECTION,section));finish();
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("settings_category",category);}
    private final TextView[] columnChoices = new TextView[4];
    private final TextView[] rowChoices = new TextView[4];
    private static final int[] DOCK_OPACITIES = {100, 70, 50, 30};
    private final TextView[] dockChoices = new TextView[DOCK_OPACITIES.length];
    private static final String[] CLOCK_FORMATS = {"system", "12", "24"};
    private final TextView[] clockChoices = new TextView[CLOCK_FORMATS.length];
    private TextView wallpaperChoice;
    private TextView animationsChoice;
    private TextView advancedChoice;
    private TextView followThemeChoice;
    private TextView openOnStartChoice;
    private int columns;
    private int rowsBelowDock;
    private int dockOpacity;
    private String clockFormat;
    private boolean animations;
    private boolean advancedEffects;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_launcher_settings);
        applyDesign();
        choices = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        Config config = Config.load(this);
        View reorderChoice = findViewById(R.id.reorderChoice);
        reorderChoice.setVisibility(config.launcherSettingsButton ? View.VISIBLE : View.GONE);
        reorderChoice.setOnClickListener(v -> {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_REORDER, true));
            finish();
        });
        columns = config.columns;
        rowsBelowDock = config.rowsBelowDock;
        dockOpacity = config.dockOpacity;
        clockFormat = config.clockFormat;
        animations = config.animations;
        advancedEffects = config.animations && config.advancedEffects;

        int[] ids = {R.id.columns4, R.id.columns5, R.id.columns6, R.id.columns7};
        for (int i = 0; i < ids.length; i++) {
            final int value = i + 4;
            columnChoices[i] = findViewById(ids[i]);
            columnChoices[i].setOnClickListener(v -> {
                if (columns == value) return;
                columns = value;
                choices.edit().putInt("columns", value).apply();
                changed();
                refresh();
            });
        }
        int[] rowIds = {R.id.rows0, R.id.rows1, R.id.rows2, R.id.rows3};
        for (int i = 0; i < rowIds.length; i++) {
            final int value = i;
            rowChoices[i] = findViewById(rowIds[i]);
            rowChoices[i].setOnClickListener(v -> {
                if (rowsBelowDock == value) return;
                rowsBelowDock = value;
                choices.edit().putInt(Config.ROWS_BELOW_DOCK_KEY, value).apply();
                changed();
                refresh();
            });
        }
        int[] dockIds = {R.id.dock100, R.id.dock70, R.id.dock50, R.id.dock30};
        for (int i = 0; i < dockIds.length; i++) {
            final int value = DOCK_OPACITIES[i];
            dockChoices[i] = findViewById(dockIds[i]);
            dockChoices[i].setOnClickListener(v -> {
                if (dockOpacity == value) return;
                dockOpacity = value;
                choices.edit().putInt(Config.DOCK_OPACITY_KEY, value).apply();
                changed();
                refresh();
            });
        }
        int[] clockIds = {R.id.clockSystem, R.id.clock12, R.id.clock24};
        for (int i = 0; i < clockIds.length; i++) {
            final String value = CLOCK_FORMATS[i];
            clockChoices[i] = findViewById(clockIds[i]);
            clockChoices[i].setOnClickListener(v -> {
                if (value.equals(clockFormat)) return;
                clockFormat = value;
                choices.edit().putString(Config.CLOCK_FORMAT_KEY, value).apply();
                changed();
                refresh();
            });
        }
        // Mirror text alignment without globally opting the launcher into RTL. Numeric rows
        // still need explicit ordering in Android's no-supportsRtl compatibility mode.
        if (getResources().getBoolean(R.bool.rtl_menu_bar))
            findViewById(android.R.id.content).setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        if (getResources().getBoolean(R.bool.rtl_app_grid)) {
            reverseRow(columnChoices);
            reverseRow(rowChoices);
            reverseRow(dockChoices);
            reverseRow(clockChoices);
        }
        wallpaperChoice = findViewById(R.id.wallpaperChoice);
        wallpaperChoice.setOnClickListener(v -> showWallpaperPicker());
        findViewById(R.id.unvrslIdleChoice).setOnClickListener(v->IdleOptions.open(this,()->changed()));
        findViewById(R.id.unvrslFontChoice).setOnClickListener(v->{
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try{startActivityForResult(pick,815);}catch(ActivityNotFoundException e){Toast.makeText(this,"Выбор файлов недоступен",Toast.LENGTH_SHORT).show();}
        });
        findViewById(R.id.unvrslImportWallpaper).setOnClickListener(v->{
            new Design.Dialog(this).setTitle("Добавление обоев").setItems(new String[]{"Изображение","UNVRSL Depth 2.0 · ZIP"},(d,i)->{
                Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(i==0?"image/*":"application/zip");
                try{startActivityForResult(pick,i==0?812:816);}catch(ActivityNotFoundException e){Toast.makeText(this,"Выбор файлов недоступен",Toast.LENGTH_SHORT).show();}
            }).setNegativeButton("Отмена",null).show();
        });
        animationsChoice = findViewById(R.id.animationsChoice);
        animationsChoice.setOnClickListener(v -> {
            animations = !animations;
            if (!animations) advancedEffects = false;
            choices.edit().putBoolean("animations", animations)
                    .putBoolean("advanced_effects", advancedEffects).apply();
            changed();
            refresh();
        });
        advancedChoice = findViewById(R.id.advancedChoice);
        advancedChoice.setOnClickListener(v -> {
            if (advancedEffects) {
                setAdvanced(false);
            } else {
                new Design.Dialog(this)
                        .setTitle(R.string.advanced_effects)
                        .setMessage(R.string.advanced_effects_warning)
                        .setPositiveButton(R.string.enable, (dialog, which) -> setAdvanced(true))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
        });
        openOnStartChoice = findViewById(R.id.openOnStartChoice);
        if (config.openOnStartChoice) {
            openOnStartChoice.setVisibility(View.VISIBLE);
            openOnStartChoice.setOnClickListener(v -> showOpenOnStartPicker());
        }
        followThemeChoice = findViewById(R.id.followThemeChoice);
        followThemeChoice.setOnClickListener(v -> {
            if (!hasOnTvChoices()) return;
            choices.edit().remove("columns").remove(Config.ROWS_BELOW_DOCK_KEY).remove("animations")
                    .remove("advanced_effects").remove(Config.WALLPAPER_CHOICE_KEY)
                    .remove(Config.DOCK_OPACITY_KEY).remove(Config.CLOCK_FORMAT_KEY).remove(OpenOnStart.KEY).commit();
            Config current = Config.load(this);
            columns = current.columns;
            rowsBelowDock = current.rowsBelowDock;
            dockOpacity = current.dockOpacity;
            clockFormat = current.clockFormat;
            animations = current.animations;
            advancedEffects = current.animations && current.advancedEffects;
            changed();
            refresh();
        });
        findViewById(R.id.unvrslPerformanceChoice).setOnClickListener(v->PerformanceMode.open(this,()->changed()));
        findViewById(R.id.unvrslDiagnosticsChoice).setOnClickListener(v->PerformanceMode.diagnostics(this));
        findViewById(R.id.unvrslRatesChoice).setOnClickListener(v->{HubData data=new HubData(this);RateOptions.open(this,data,data.profile(),()->changed());});
        findViewById(R.id.unvrslDockChoice).setOnClickListener(v->DockOptions.open(this,()->changed()));
        TextView greeting=findViewById(R.id.greetingChoice);
        HubData hubData=new HubData(this);
        Runnable greetingLabel=()->{
            String name=hubData.get(hubData.profile(),"greetingName");
            greeting.setText("Имя для приветствия · "+(name.isEmpty()?"Без имени":name));
        };
        greetingLabel.run();
        greeting.setOnClickListener(v->{
            int p=hubData.profile();
            android.widget.EditText field=new android.widget.EditText(this);
            field.setSingleLine();field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
            field.setText(hubData.get(p,"greetingName"));
            new Design.Dialog(this).setTitle("Приветствие в «Панораме»").setView(field)
                .setPositiveButton("Сохранить",(d,n)->{hubData.put(p,"greetingName",field.getText().toString().trim());greetingLabel.run();changed();})
                .setNegativeButton("Отмена",null).show();
        });
        findViewById(R.id.horizonChoice).setOnClickListener(v->LookCatalog.colors(this,()->{changed();applyDesign();}));
        findViewById(R.id.unvrslCatalogChoice).setOnClickListener(v->LookCatalog.open(this,()->changed()));
        findViewById(R.id.unvrslUpdateChoice).setOnClickListener(v->OtaUpdate.menu(this));
        findViewById(R.id.unvrslKeyboardChoice).setOnClickListener(v->PhoneKeyboard.setup(this));
        findViewById(R.id.unvrslRecoveryChoice).setOnClickListener(v->startActivity(new Intent(this,RecoveryActivity.class)));
        findViewById(R.id.unvrslRemoteChoice).setOnClickListener(v->ShortcutSettings.open(this));
        findViewById(R.id.unvrslNetworkChoice).setOnClickListener(v->new HubNetwork(this).open(()->{},()->{}));
        findViewById(R.id.unvrslBackupChoice).setOnClickListener(v -> new Design.Dialog(this)
                .setTitle("Резервное копирование")
                .setItems(new String[]{"Экспорт оформления JSON","Импорт оформления JSON","Копия для переноса ZIP","Восстановить из ZIP"},(d,i)-> {
                    if(i>=2){
                        boolean export=i==2;
                        new Design.Dialog(this).setTitle(export?"Создать копию для переноса?":"Восстановить пользовательские данные?")
                            .setMessage(export?"ZIP содержит заметки, города, избранное, порядок приложений, локальные обои и оформления. Храните его в безопасном месте. VPN-ключи, токены и APK не включены.":"Настройки, заметки и избранное будут заменены данными копии. Локальные обои будут добавлены без перезаписи существующих файлов.")
                            .setPositiveButton("Продолжить",(dd,n)->pickBackup(export,true)).setNegativeButton("Отмена",null).show();
                    }else pickBackup(i==0,false);
                }).setNegativeButton("Назад",null).show());
        findViewById(R.id.unvrslSceneChoice).setOnClickListener(v->editor("presets"));
        findViewById(R.id.liveDockChoice).setOnClickListener(v->editor("dock"));
        findViewById(R.id.liveWidgetsChoice).setOnClickListener(v->editor("widgets"));
        findViewById(R.id.liveWallpaperChoice).setOnClickListener(v->editor("wallpaper"));
        findViewById(R.id.unvrslAdvancedSceneChoice).setOnClickListener(v->SceneSettings.open(this,()->changed()));
        findViewById(R.id.unvrslHubChoice).setOnClickListener(v ->
                UnvrslHub.configure(this, () -> changed()));
        findViewById(R.id.defaultHomeChoice).setOnClickListener(v ->
                open(new Intent(this, HomeSettingsActivity.class)));
        findViewById(R.id.tvSettingsChoice).setOnClickListener(v ->
                open(SystemSettings.intent(this, Settings.ACTION_SETTINGS)));
        refresh();
        for(int i=0;i<navIds.length;i++){
            final int n=i;View nav=findViewById(navIds[i]);nav.setOnClickListener(v->enterPage(n));
            nav.setOnKeyListener((v,key,e)->{
                if(key!=android.view.KeyEvent.KEYCODE_DPAD_RIGHT)return false;
                if(e.getAction()==android.view.KeyEvent.ACTION_DOWN)enterPage(n);
                return true;
            });
            nav.setOnFocusChangeListener((v,focused)->{if(focused&&n!=category)showCategory(n);});
        }
        showCategory(state==null?0:state.getInt("settings_category",0));findViewById(navIds[category]).requestFocus();
    }

    private void pickBackup(boolean export,boolean full){
        Intent pick=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE).setType(full?"application/zip":"application/json");
        if(export)pick.putExtra(Intent.EXTRA_TITLE,full?"UNVRSL-TV-migration.zip":"UNVRSL-TV-settings.json");
        try{startActivityForResult(pick,full?(export?813:814):(export?810:811));}catch(ActivityNotFoundException e){Toast.makeText(this,"Системный выбор файла недоступен",Toast.LENGTH_SHORT).show();}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==813||requestCode==814){
            if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
            android.net.Uri uri=data.getData();boolean export=requestCode==813;
            AlertDialog progress=new Design.Dialog(this).setTitle(export?"Создание копии":"Восстановление").setMessage("Обработка данных…").setCancelable(false).create();progress.show();
            new Thread(()->{
                boolean ok=false;
                try{
                    if(export)try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new java.io.IOException();MigrationBackup.export(this,out);}
                    else try(java.io.InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new java.io.IOException();MigrationBackup.restore(this,in);}
                    ok=true;
                }catch(Exception|OutOfMemoryError ignored){}
                final boolean success=ok;
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;progress.dismiss();
                    Toast.makeText(this,success?(export?"Копия сохранена":"Данные восстановлены"):"Не удалось завершить копирование",Toast.LENGTH_LONG).show();
                    if(success&&!export){changed();recreate();}
                });
            },"unvrsl-migration").start();return;
        }
        if(requestCode==816){
            if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
            android.net.Uri uri=data.getData();
            new Thread(()->{
                try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new java.io.IOException();
                    DepthPackImport.install(this,in,()->!isFinishing()&&!isDestroyed());
                    runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){changed();refresh();Toast.makeText(this,"Коллекция Depth 2.0 добавлена",Toast.LENGTH_LONG).show();showWallpaperPicker();}});
                }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())Toast.makeText(this,"Нужен оригинальный архив UNVRSL Depth 2.0",Toast.LENGTH_LONG).show();});}
            },"unvrsl-depth-import").start();return;
        }
        if(requestCode==815){
            if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
            android.net.Uri uri=data.getData();
            new Thread(()->{
                try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new java.io.IOException();LocalClockFont.install(this,in);
                    runOnUiThread(()->{if(isFinishing()||isDestroyed())return;choices.edit().putString("scene_font","custom").apply();changed();Toast.makeText(this,"Шрифт часов установлен",Toast.LENGTH_SHORT).show();});
                }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())Toast.makeText(this,"Нужен корректный TTF или OTF до 8 МБ",Toast.LENGTH_LONG).show();});}
            },"unvrsl-font-import").start();return;
        }
        if(requestCode==812){
            if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null)importWallpaper(data.getData());
            return;
        }
        if((requestCode!=810&&requestCode!=811)||resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        try{
            if(requestCode==810)try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new java.io.IOException();
                out.write(UnvrslBackup.export(this).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }else{
                try(java.io.InputStream in=getContentResolver().openInputStream(data.getData())){
                    if(in==null)throw new java.io.IOException();
                    UnvrslBackup.restore(this,in);
                }
                changed();recreate();
            }
            Toast.makeText(this,requestCode==810?"Копия сохранена":"Настройки восстановлены",Toast.LENGTH_SHORT).show();
        }catch(Exception e){Toast.makeText(this,"Не удалось обработать файл",Toast.LENGTH_LONG).show();}
    }

    private void importWallpaper(android.net.Uri uri){
        Toast.makeText(this,"Добавление обоев",Toast.LENGTH_SHORT).show();
        new Thread(()->{
            File temp=null;
            try{
                File dir=new File(getFilesDir(),"unvrsl-wallpapers");if(!dir.exists()&&!dir.mkdirs())throw new java.io.IOException();
                temp=File.createTempFile("photo-",".tmp",dir);
                try(java.io.InputStream in=getContentResolver().openInputStream(uri);java.io.FileOutputStream out=new java.io.FileOutputStream(temp)){
                    if(in==null)throw new java.io.IOException();byte[] b=new byte[32768];int n;long size=0;
                    while((n=in.read(b))!=-1){size+=n;if(size>32L*1024*1024)throw new java.io.IOException("Large photo");out.write(b,0,n);}
                }
                android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;
                android.graphics.BitmapFactory.decodeFile(temp.getPath(),options);
                if(options.outWidth<=0||options.outHeight<=0)throw new java.io.IOException("Not image");
                options.inSampleSize=1;while(options.outWidth/options.inSampleSize>3840||options.outHeight/options.inSampleSize>2160)options.inSampleSize*=2;
                options.inJustDecodeBounds=false;
                android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeFile(temp.getPath(),options);
                if(bitmap==null)throw new java.io.IOException("Decode");
                File target=new File(dir,"unvrsl-"+System.currentTimeMillis()+".jpg"),staged=new File(target.getPath()+".part");
                try{
                    try(java.io.FileOutputStream out=new java.io.FileOutputStream(staged)){if(!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,out))throw new java.io.IOException("Encode");}
                    if(!staged.renameTo(target))throw new java.io.IOException("Save");
                }finally{bitmap.recycle();staged.delete();}
                final String name=target.getName();
                runOnUiThread(()->{
                    choices.edit().putString(Config.WALLPAPER_CHOICE_KEY,name).apply();
                    changed();refresh();Toast.makeText(this,"Обои добавлены",Toast.LENGTH_SHORT).show();
                });
            }catch(Exception|OutOfMemoryError failure){runOnUiThread(()->Toast.makeText(this,"Не удалось загрузить изображение",Toast.LENGTH_LONG).show());}
            finally{if(temp!=null)temp.delete();}
        },"unvrsl-wallpaper-import").start();
    }

    private void reverseRow(TextView[] views) {
        LinearLayout row = (LinearLayout) views[0].getParent();
        row.removeAllViews();
        for (int i = views.length - 1; i >= 0; i--) row.addView(views[i]);
    }

    private void showWallpaperPicker() {
        File dir = Config.dir(this);
        List<File> images = new java.util.ArrayList<>(WallpaperRotation.images(
                dir == null ? null : new File(dir, "wallpapers")));
        // A theme with a single wallpaper.jpg offers that picture too (Config maps the choice back to it).
        File single = dir == null ? null : new File(dir, Config.WALLPAPER_NAME);
        if (single != null && single.isFile()) images.add(0, single);
        images.addAll(WallpaperRotation.images(new File(getFilesDir(),"unvrsl-wallpapers")));
        images.addAll(BuiltinWallpapers.files(this));
        String[] labels = new String[images.size() + 1];
        for (int i = 0; i < images.size(); i++) labels[i] = BuiltinWallpapers.label(this,images.get(i));
        labels[images.size()] = getString(R.string.wallpaper_none);
        String current = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        int checked = "none".equals(current) ? images.size()
                : indexOf(images, current);
        new Design.Dialog(this)
                .setTitle(R.string.wallpaper_label)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == images.size()) {
                        choices.edit().putString(Config.WALLPAPER_CHOICE_KEY, "none").apply();
                    } else {
                        choices.edit().putString(Config.WALLPAPER_CHOICE_KEY,
                                images.get(which).getName()).apply();
                        BuiltinWallpapers.enableDepth(this,images.get(which));
                    }
                    changed();
                    Toast.makeText(this, R.string.wallpaper_applied, Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNeutralButton(R.string.wallpaper_theme_default, (dialog, which) -> {
                    choices.edit().remove(Config.WALLPAPER_CHOICE_KEY).apply();
                    changed();
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Off, then every app with a TV entry point by name. Saved at once; it is read on the next boot. */
    private void showOpenOnStartPicker() {
        PackageManager pm = getPackageManager();
        List<String[]> apps = new ArrayList<>();
        Intent tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(tv, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            boolean seen = false;
            for (String[] a : apps) seen |= a[1].equals(pkg);
            if (!seen) apps.add(new String[]{r.loadLabel(pm).toString(), pkg});
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        String[] labels = new String[apps.size() + 1];
        labels[0] = getString(R.string.off);
        String current = choices.getString(OpenOnStart.KEY, "");
        int checked = 0;
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 1] = apps.get(i)[0];
            if (apps.get(i)[1].equals(current)) checked = i + 1;
        }
        new Design.Dialog(this)
                .setTitle(R.string.open_on_start_label)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == 0) choices.edit().remove(OpenOnStart.KEY).apply();
                    else {
                        OpenOnStart.skipThisBoot(this);
                        choices.edit().putString(OpenOnStart.KEY, apps.get(which - 1)[1]).apply();
                    }
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** The picked app's name, its package when it is gone, or Off. */
    private String openOnStartLabel() {
        String pkg = choices.getString(OpenOnStart.KEY, "");
        if (pkg.isEmpty()) return getString(R.string.off);
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private static int indexOf(List<File> images, String name) {
        if (name == null) return -1;
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i).getName().equals(name)) return i;
        }
        return -1;
    }

    /**
     * A choice was saved. Home rebuilds when it next resumes because the change count moved, whether these
     * settings are left with Back or with the remote's Home button (which cancels the activity result).
     */
    private void applyDesign(){
        Design theme=new Design(this);
        android.view.View root=((android.view.ViewGroup)findViewById(android.R.id.content)).getChildAt(0);
        root.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            new int[]{0xff000000|theme.tint,0xff141519,0xff0f1014}));
        theme.style(root,true);
    }

    private void changed() {
        setResult(RESULT_OK);
        choices.edit().putLong(Config.SETTINGS_REVISION_KEY,
                choices.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
    }

    private void setAdvanced(boolean enabled) {
        advancedEffects = enabled;
        choices.edit().putBoolean("advanced_effects", enabled).apply();
        changed();
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < columnChoices.length; i++) {
            columnChoices[i].setSelected(columns == i + 4);
        }
        for (int i = 0; i < rowChoices.length; i++) {
            rowChoices[i].setSelected(rowsBelowDock == i);
        }
        for (int i = 0; i < dockChoices.length; i++) {
            dockChoices[i].setSelected(dockOpacity == DOCK_OPACITIES[i]);
        }
        for (int i = 0; i < clockChoices.length; i++) {
            clockChoices[i].setSelected(CLOCK_FORMATS[i].equals(clockFormat));
        }
        animationsChoice.setText(getString(R.string.animations_state,
                getString(animations ? R.string.on : R.string.off)));
        advancedChoice.setText(getString(R.string.advanced_effects_state,
                getString(advancedEffects ? R.string.on : R.string.off)));
        advancedChoice.setEnabled(animations);
        advancedChoice.setAlpha(animations ? 1f : 0.5f);
        String wallpaperCurrent = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        wallpaperChoice.setText(getString(R.string.wallpaper_state,
                "none".equals(wallpaperCurrent) ? getString(R.string.wallpaper_none)
                        : wallpaperCurrent != null ? wallpaperCurrent
                        : getString(R.string.wallpaper_theme_default)));
        openOnStartChoice.setText(getString(R.string.open_on_start_state, openOnStartLabel()));
        followThemeChoice.setSelected(!hasOnTvChoices());
    }

    private boolean hasOnTvChoices() {
        return choices.contains("columns") || choices.contains(Config.ROWS_BELOW_DOCK_KEY)
                || choices.contains("animations") || choices.contains("advanced_effects")
                || choices.contains(Config.WALLPAPER_CHOICE_KEY) || choices.contains(Config.DOCK_OPACITY_KEY)
                || choices.contains(Config.CLOCK_FORMAT_KEY) || choices.contains(OpenOnStart.KEY);
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
        }
    }
}
