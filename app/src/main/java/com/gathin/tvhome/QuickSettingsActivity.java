package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/**
 * The panel the remote's Settings button opens when {@code settings_key_panel} is on (HomeKeyService):
 * a few glass rows under the Settings pill, over Home or whatever app is playing. Translucent and in a
 * task of its own, so the app behind keeps running and Back returns to it. Pressing Settings again
 * closes the panel.
 */
public final class QuickSettingsActivity extends Activity {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }


    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(new GlassDeck(this,null,this::finish,
            ()->openTarget(new Intent(this,MainActivity.class).setAction(MainActivity.ACTION_VIEW_INPUTS)),
            null,
            ()->openTarget(new Intent(this,MainActivity.class).setAction(MainActivity.ACTION_LAUNCHER_SETTINGS)),
            ()->openTarget(SystemSettings.intent(this,Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))));
    }
    private void openTarget(Intent target){
        try{startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
        catch(RuntimeException e){Toast.makeText(this,R.string.not_available,Toast.LENGTH_SHORT).show();}
    }

    /** Settings pressed again while the panel is up. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        finish();
    }

    /** Anything else taking the screen (Home, an app, a screensaver) closes the panel. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }

}
