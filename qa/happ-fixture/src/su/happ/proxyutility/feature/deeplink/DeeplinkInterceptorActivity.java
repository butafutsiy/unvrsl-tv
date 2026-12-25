package su.happ.proxyutility.feature.deeplink;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
/** Disposable emulator-only receiver, records intent then finishes. No networking. */
public final class DeeplinkInterceptorActivity extends Activity {
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        Intent i=getIntent();Uri u=i.getData();
        SharedPreferences p=getSharedPreferences("qa",MODE_PRIVATE);
        p.edit().putInt("dispatch_count",p.getInt("dispatch_count",0)+1)
            .putString("last_action",i.getAction())
            .putString("last_scheme",u==null?"":u.getScheme())
            .putString("last_host",u==null?"":u.getHost())
            .putString("last_package",i.getPackage())
            .apply();
        finish();
    }
}
