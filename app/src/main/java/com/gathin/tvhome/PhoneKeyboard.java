package com.gathin.tvhome;

import android.inputmethodservice.InputMethodService;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Optional user-selected Android IME. Accepts text only in an explicitly visible, non-password editor. */
public final class PhoneKeyboard extends InputMethodService {
    private static PhoneKeyboard visible;
    private boolean windowShown, editorShown;
    private int inputType;
    static boolean allowed(int type){
        if((type&InputType.TYPE_MASK_CLASS)!=InputType.TYPE_CLASS_TEXT)return false;
        int v=type&InputType.TYPE_MASK_VARIATION;
        return v!=InputType.TYPE_TEXT_VARIATION_PASSWORD&&v!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            &&v!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }
    static boolean validText(String text){
        if(text==null||text.isEmpty()||text.length()>2048)return false;
        for(int i=0;i<text.length();i++)if(Character.isISOControl(text.charAt(i))&&text.charAt(i)!='\n'&&text.charAt(i)!='\t')return false;
        return true;
    }
    static boolean send(String text){
        PhoneKeyboard k=visible;
        if(k==null||!k.windowShown||!k.editorShown||!allowed(k.inputType)||!validText(text))return false;
        InputConnection ic=k.getCurrentInputConnection();
        return ic!=null&&ic.commitText(text,1);
    }
    private void update(){if(windowShown&&editorShown&&allowed(inputType))visible=this;else if(visible==this)visible=null;}
    @Override public boolean onEvaluateFullscreenMode(){return false;}
    @Override public View onCreateInputView(){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        float density=getResources().getDisplayMetrics().density;
        int inset=Math.round(20*density);panel.setPadding(inset,Math.round(12*density),inset,Math.round(12*density));panel.setBackgroundResource(R.drawable.editor_tray);
        TextView title=new TextView(this);title.setText("UNVRSL Keyboard");title.setTextColor(0xfff7f7fa);title.setTextSize(19);title.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));panel.addView(title);
        TextView info=new TextView(this);info.setText("Введите текст с мобильного пульта. Парольные поля не поддерживаются.");info.setTextColor(0xffc4c4cc);info.setTextSize(14);info.setPadding(0,Math.round(6*density),0,Math.round(12*density));panel.addView(info);
        Button switcher=new Button(this);switcher.setText("Выбрать обычную клавиатуру");switcher.setAllCaps(false);switcher.setBackgroundResource(R.drawable.rail_item);switcher.setTextColor(getColorStateList(R.color.deck_ink));
        switcher.setOnClickListener(v->{InputMethodManager manager=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(manager!=null)manager.showInputMethodPicker();});
        panel.addView(switcher);return panel;
    }
    @Override public void onStartInput(EditorInfo info,boolean restarting){super.onStartInput(info,restarting);inputType=info==null?0:info.inputType;editorShown=false;update();}
    @Override public void onStartInputView(EditorInfo info,boolean restarting){super.onStartInputView(info,restarting);inputType=info==null?0:info.inputType;editorShown=true;update();}
    @Override public void onFinishInputView(boolean finishingInput){editorShown=false;update();super.onFinishInputView(finishingInput);}
    @Override public void onWindowShown(){super.onWindowShown();windowShown=true;update();}
    @Override public void onWindowHidden(){windowShown=false;update();super.onWindowHidden();}
    @Override public void onFinishInput(){editorShown=false;inputType=0;update();super.onFinishInput();}
    @Override public void onDestroy(){windowShown=false;editorShown=false;update();super.onDestroy();}
    static void setup(android.app.Activity a){
        new android.app.AlertDialog.Builder(a).setTitle("Клавиатура с телефона")
            .setMessage("Включите UNVRSL Keyboard в системном списке клавиатур и выберите её для ввода. Включите сохранение QR-сеанса при выходе из Home. Откройте поле поиска на ТВ и отправьте текст с телефона. Пароли не поддерживаются. Для обычного ввода верните прежнюю клавиатуру.")
            .setItems(new String[]{"Настройки клавиатур","Выбрать клавиатуру"},(d,i)->{
                try{if(i==0)a.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                    else{InputMethodManager m=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);if(m!=null)m.showInputMethodPicker();}
                }catch(Exception e){android.widget.Toast.makeText(a,"Настройки недоступны на этом ТВ",android.widget.Toast.LENGTH_SHORT).show();}
            }).setNegativeButton("Закрыть",null).show();
    }
}