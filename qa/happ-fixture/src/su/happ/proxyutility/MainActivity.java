package su.happ.proxyutility;
import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        android.content.SharedPreferences p=getSharedPreferences("qa",MODE_PRIVATE);
        p.edit().putInt("main_count",p.getInt("main_count",0)+1).apply();
        TextView t=new TextView(this);t.setText("QA synthetic Happ app — no VPN");setContentView(t);
    }
}
