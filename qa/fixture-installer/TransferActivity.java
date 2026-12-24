package qa.unvrsl.filetransfer;
import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.content.ClipData;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import android.view.Gravity;
import android.content.pm.ResolveInfo;
import android.content.pm.PackageManager;
import java.io.*;

public class TransferActivity extends Activity {
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.CENTER);
        TextView title=new TextView(this); title.setText("Disposable QA: signed APK file");
        title.setTextSize(24); l.addView(title);
        Button allow=new Button(this); allow.setText("Allow installation source");
        allow.setOnClickListener(v -> {
            if (android.os.Build.VERSION.SDK_INT>=26 && !getPackageManager().canRequestPackageInstalls())
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+getPackageName())));
        }); l.addView(allow);
        Button install=new Button(this); install.setText("Open signed APK in Android");
        install.setOnClickListener(v -> {
            try {
                File f=new File(getCacheDir(),"candidate.apk");
                try(InputStream in=getAssets().open("candidate.apk"); OutputStream out=new FileOutputStream(f)) {
                    byte[] buf=new byte[32768]; int n; while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }
                Uri uri=Uri.parse("content://qa.unvrsl.filetransfer.apk/candidate.apk");
                Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri("Signed candidate",uri));
                ResolveInfo ri=getPackageManager().resolveActivity(i,PackageManager.MATCH_SYSTEM_ONLY);
                if(ri==null)throw new IOException("No system package installer");
                i.setClassName(ri.activityInfo.packageName,ri.activityInfo.name);
                startActivity(i);
            } catch(Exception e) { title.setText("Installer error: "+e); }
        }); l.addView(install); setContentView(l);
    }
}
