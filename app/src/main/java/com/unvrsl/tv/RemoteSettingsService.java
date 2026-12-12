package com.unvrsl.tv;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

/** Optional, only filters the two configured gear keycodes. Does not read screen content. */
public class RemoteSettingsService extends AccessibilityService {
    private int captured = -1;
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { captured=-1; }
    @Override protected boolean onKeyEvent(KeyEvent event) {
        int key=event.getKeyCode();
        if(event.getAction()==KeyEvent.ACTION_UP && captured==key){captured=-1;return true;}
        SharedPreferences p=getSharedPreferences("unvrsl_tv",MODE_PRIVATE);
        if(!p.getBoolean("globalGear",false) || !TvSettings.isSettingsKey(key,p.getBoolean("map83",TvSettings.isTcl()))) return false;
        if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
        if(event.getRepeatCount()==0){boolean opened=TvSettings.open(this);p.edit().putInt("gearCode",key).putString("gearResult",opened?"Android принял запрос открытия (сервис)":"Не удалось открыть (сервис)").apply();if(!opened)return false;captured=key;}
        return captured==key;
    }
}
