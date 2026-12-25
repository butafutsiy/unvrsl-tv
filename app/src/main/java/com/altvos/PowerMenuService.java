package com.altvos;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

public final class PowerMenuService extends AccessibilityService {
    private static volatile PowerMenuService connected;

    @Override protected void onServiceConnected() { connected = this; }
    @Override public boolean onUnbind(android.content.Intent intent) {
        if (connected == this) connected = null;
        return super.onUnbind(intent);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}

    static boolean ready() { return connected != null; }

    static boolean showMenu() {
        PowerMenuService service = connected;
        return service != null && service.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
    }
}
