package top.rootu.lampa;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.media.tv.TvContract;
import android.os.Bundle;
import android.widget.TextView;

/** Disposable emulator mock publisher only. No account, media, network or protected assets. */
public final class MainActivity extends Activity {
    private void publish(String title,Intent intent) {
        ContentValues v=new ContentValues();
        v.put("title",title);v.put("intent_uri",intent.toUri(Intent.URI_INTENT_SCHEME));
        v.put("watch_next_type",TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE);
        v.put("last_engagement_time_utc_millis",System.currentTimeMillis());
        v.put("type",0);v.put("searchable",1);
        // browsable is provider/OEM-controlled; don't override it or use elevated permissions.
        Uri id=getContentResolver().insert(TvContract.WatchNextPrograms.CONTENT_URI,v);
        if(id==null)throw new IllegalStateException("Provider returned no new row");
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t=new TextView(this);t.setText("QA synthetic media publisher, no network");setContentView(t);
        if(Intent.ACTION_VIEW.equals(getIntent().getAction())){
            getSharedPreferences("qa",MODE_PRIVATE).edit().putString("last_id",getIntent().getStringExtra("id"))
                .putString("last_media",getIntent().getStringExtra("media")).putString("last_source",getIntent().getStringExtra("source"))
                .putBoolean("unsafe_extra",getIntent().hasExtra("fixture_extra_never_forward")).apply();
        }else if(getIntent().getBooleanExtra("publish",false)){
            try{
                Intent good=new Intent(Intent.ACTION_VIEW).setClass(this,MainActivity.class)
                    .putExtra("id","12345").putExtra("media","movie").putExtra("source","tmdb")
                    .putExtra("fixture_extra_never_forward","ignore");
                publish("QA Native Allowed Card",good);
                Intent denied=new Intent(Intent.ACTION_VIEW).setClass(this,MainActivity.class)
                    .putExtra("id","not-numeric").putExtra("media","movie").putExtra("source","tmdb");
                publish("QA Native Rejected Card",denied);
                getSharedPreferences("qa",MODE_PRIVATE).edit().putString("provider","inserted").apply();
            }catch(RuntimeException refused){
                getSharedPreferences("qa",MODE_PRIVATE).edit().putString("provider","unavailable").apply();
            }
        }
    }
}
