package com.techgenius.tvoslauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;

/** Universal TV's independent signed OTA channel. The user must confirm in Android. */
public final class AppUpdater {
    static final String APP_ID = "com.unvrsl.tv.universal";
    static final String CERT = "6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff";
    static final String RELEASE_ROOT = "https://github.com/butafutsiy/unvrsl-tv/releases/download/";
    static final String MANIFEST = RELEASE_ROOT + "universal-tv-ota-v2/update.json";
    static final int MAX_BYTES = 160 * 1024 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean checking, downloading;
    private static volatile Manifest available;
    private static volatile java.lang.ref.WeakReference<AlertDialog> currentDialog;
    private AppUpdater() { }

    public interface CheckCallback {
        void onResult(boolean success, String latestVersion, String downloadUrl, boolean updateAvailable, String errorMsg);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("updates", Context.MODE_PRIVATE);
    }
    public static boolean isAutoUpdateEnabled(Context c) {
        return prefs(c).getBoolean("auto_update", true);
    }
    public static void setAutoUpdateEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("auto_update", on).apply();
    }
    public static String getCurrentVersion(Context c) {
        try { return packageInfo(c).versionName; } catch(Exception e) { return ""; }
    }
    public static String getCachedLatestVersion(Context c) {
        return prefs(c).getString("verified_latest_version_v2", "");
    }
    public static String getCachedDownloadUrl(Context c) {
        return available == null ? "" : available.url;
    }
    public static String getCachedChangelog(Context c) {
        return available == null ? "" : available.changelog;
    }
    public static boolean isChecking() { return checking; }
    public static boolean isDownloading() { return downloading; }
    private static PackageInfo packageInfo(Context c) throws Exception {
        return c.getPackageManager().getPackageInfo(c.getPackageName(), signerFlags());
    }
    private static int signerFlags() {
        return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
    }
    @SuppressWarnings("deprecation") static String signer(PackageInfo p) throws Exception {
        Signature[] sig = Build.VERSION.SDK_INT >= 28 ? (p.signingInfo == null ? null : p.signingInfo.getApkContentsSigners()) : p.signatures;
        if (sig == null || sig.length != 1) throw new IOException("Unexpected signer");
        return hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray()));
    }
    @SuppressWarnings("deprecation") static long code(PackageInfo p) {
        return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
    }
    static String hex(byte[] digest) {
        StringBuilder s = new StringBuilder(digest.length * 2);
        for (byte b : digest) s.append(String.format(Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }
    /** Strict manifest binding: fixed package, cert and immutable release tag per integer versionCode. */
    static final class Manifest {
        final long code, size;
        final String version, hash, url, changelog;
        Manifest(JSONObject j) throws Exception {
            if (!(j.get("schema") instanceof Integer) || j.getInt("schema") != 1
                    || !APP_ID.equals(j.getString("package")) || !CERT.equals(j.getString("signer"))) {
                throw new IOException("Wrong update channel");
            }
            Object vc = j.get("versionCode"), sz = j.get("size");
            if (!(vc instanceof Integer || vc instanceof Long) || !(sz instanceof Integer || sz instanceof Long))
                throw new IOException("Update size/version must be integers");
            code = j.getLong("versionCode");
            size = j.getLong("size");
            version = j.getString("versionName");
            hash = j.getString("sha256");
            url = j.getString("apkUrl");
            changelog = j.optString("changelog", "");
            if (code < 1 || code > 2100000000L || size < 10000 || size > MAX_BYTES
                    || !version.matches("[0-9][A-Za-z0-9._-]{0,62}") || !hash.matches("[a-f0-9]{64}")
                    || !url.equals(RELEASE_ROOT + "universal-tv-code-" + code + "/Universal-TV.apk")
                    || changelog.length() > 8000) throw new IOException("Invalid update metadata");
        }
    }
    private static boolean trustedHost(URL u) {
        String host = u.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(u.getProtocol()) && (u.getPort() == -1 || u.getPort() == 443)
                && u.getUserInfo() == null && (host.equals("github.com")
                || host.equals("release-assets.githubusercontent.com") || host.equals("objects.githubusercontent.com")
                || host.equals("github-releases.githubusercontent.com"));
    }
    /** Follow only HTTPS GitHub release-asset redirects; never access arbitrary remote URLs. */
    static void fetch(String url, java.io.OutputStream out, long limit, MessageDigest digest) throws Exception {
        URL next = new URL(url);
        for (int redirect=0; redirect<=5; redirect++) {
            if (!trustedHost(next)) throw new IOException("Untrusted update host");
            HttpURLConnection conn = (HttpURLConnection) next.openConnection();
            try {
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000); conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent","Universal-TV-Updater");
                conn.setRequestProperty("Accept-Encoding","identity");
                int status=conn.getResponseCode();
                if (status==301 || status==302 || status==303 || status==307 || status==308) {
                    String target=conn.getHeaderField("Location");
                    if (target == null) throw new IOException("Missing redirect");
                    next=new URL(next,target);
                    continue;
                }
                if (status != 200) throw new IOException("HTTP " + status);
                long declared=conn.getContentLength();
                if (declared > limit) throw new IOException("Update too large");
                try (InputStream in=conn.getInputStream()) {
                    byte[] buf=new byte[32768]; int n; long total=0;
                    while ((n=in.read(buf))!=-1) {
                        total += n;
                        if (total > limit) throw new IOException("Update too large");
                        out.write(buf,0,n);
                        if (digest!=null) digest.update(buf,0,n);
                    }
                }
                return;
            } finally { conn.disconnect(); }
        }
        throw new IOException("Too many redirects");
    }
    private static Manifest requestManifest() throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        fetch(MANIFEST,out,65536,null);
        return new Manifest(new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8)));
    }
    /** The published release certificate must match the installed app and archive. */
    private static void validateArchive(Context c, Manifest m, File apk, String hash) throws Exception {
        PackageInfo installed=packageInfo(c);
        PackageInfo archive=c.getPackageManager().getPackageArchiveInfo(apk.getPath(),signerFlags());
        if (!APP_ID.equals(c.getPackageName()) || !CERT.equals(signer(installed))
                || archive==null || !APP_ID.equals(archive.packageName) || !CERT.equals(signer(archive))
                || code(archive)!=m.code || m.code<=code(installed) || !m.version.equals(archive.versionName)
                || apk.length()!=m.size || !m.hash.equals(hash) || archive.applicationInfo==null
                || archive.applicationInfo.minSdkVersion>Build.VERSION.SDK_INT)
            throw new IOException("Update identity, version, size or digest mismatch");
    }
    public static synchronized void checkForUpdates(Context c, CheckCallback callback) {
        if (c==null || checking) return;
        Context app=c.getApplicationContext();
        checking=true;
        new Thread(() -> {
            boolean ok=false,newer=false; String err=null,v="",url="";
            try {
                Manifest m=requestManifest(); PackageInfo p=packageInfo(app);
                if (m.code >= 24 && Build.VERSION.SDK_INT < 26) throw new IOException("Universal TV 3 requires Android 8 or newer");
                if (!APP_ID.equals(app.getPackageName()) || !CERT.equals(signer(p))) throw new IOException("Wrong installed signer");
                available=m; v=m.version; url=m.url; newer=m.code>code(p); ok=true;
                prefs(app).edit().putString("verified_latest_version_v2",v).apply();
            } catch(Exception e) { available=null; err=e.getMessage(); }
            prefs(app).edit().putLong("last_check_ms_v2",System.currentTimeMillis()).apply();
            checking=false;
            final boolean success=ok, update=newer; final String ver=v,address=url,error=err;
            if (callback!=null) MAIN.post(() -> callback.onResult(success,ver,address,update,error));
        },"universal-update-check").start();
    }
    private static boolean live(Activity a) { return a!=null&&!a.isFinishing()&&!a.isDestroyed()&&a.hasWindowFocus(); }
    private static String t(Context c,int id) { return I18n.resourceString(c,id); }
    private static void toast(Context c,int id) { Toast.makeText(c,t(c,id),Toast.LENGTH_LONG).show(); }
    public static void checkAutoUpdateIfNeeded(Activity a) {
        if (a==null || !isAutoUpdateEnabled(a) || checking || downloading) return;
        if(System.currentTimeMillis()-prefs(a).getLong("last_check_ms_v2",0)<15*60*1000L)return;
        checkForUpdates(a,(success,v,url,newer,error)->{
            if(success&&newer&&live(a))showUpdateAvailableDialog(a,v,url,getCachedChangelog(a),null);
        });
    }
    public static void manualCheckAndPrompt(Activity a,Runnable refresh) {
        if(a==null || checking || downloading)return;
        checkForUpdates(a,(success,v,url,newer,error)->{
            if(refresh!=null)refresh.run();
            if(!live(a))return;
            if(!success)toast(a,R.string.text_could_not_check_for_updates);
            else if(newer)showUpdateAvailableDialog(a,v,url,getCachedChangelog(a),refresh);
            else Toast.makeText(a,I18n.resourceString(a,R.string.message_update_current,getCurrentVersion(a)),Toast.LENGTH_SHORT).show();
        });
    }
    public static void showUpdateAvailableDialog(Activity a,String v,String url,String notes,Runnable refresh) {
        Manifest m=available;
        if(!live(a)||m==null||!m.version.equals(v)||!m.url.equals(url)||downloading)return;
        AlertDialog old=currentDialog==null?null:currentDialog.get();
        if(old!=null&&old.isShowing())return;
        AlertDialog d=new AlertDialog.Builder(a,android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(t(a,R.string.text_update_available)+" · "+v)
                .setMessage(getCurrentVersion(a)+" → "+v+"\n\n"+t(a,R.string.universal_ota_confirm)
                        +(notes.isEmpty()?"":"\n\n"+notes))
                .setPositiveButton(t(a,R.string.text_install),(dialog,w)->downloadAndInstall(a,m,refresh))
                .setNegativeButton(t(a,R.string.text_cancel),null).create();
        currentDialog=new java.lang.ref.WeakReference<>(d);
        d.show();d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }
    static File getUpdatesFolder(Context c) {
        File dir=new File(c.getCacheDir(),"approved-universal-updates");
        if(!dir.isDirectory())dir.mkdirs();
        return dir;
    }
    public static void cleanupUpdatesFolderOnStartup(Context c) {
        if(downloading)return;
        File[] files=getUpdatesFolder(c).listFiles();
        if(files==null)return;
        for(File f:files)if(f.isFile()&&f.getName().startsWith("Universal-TV-")
                &&System.currentTimeMillis()-f.lastModified()>24L*60*60*1000)f.delete();
    }
    private static void downloadAndInstall(Activity a,Manifest m,Runnable refresh) {
        if(a.isFinishing()||a.isDestroyed()||downloading)return;
        if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a,android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage(t(a,R.string.universal_ota_unknown_source))
                    .setPositiveButton(t(a,R.string.universal_ota_settings),(d,w)->{
                        try {a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}
                        catch(Exception e){toast(a,R.string.text_update_download_failed);}
                    }).setNegativeButton(t(a,R.string.text_cancel),null).show();return;
        }
        downloading=true;
        Toast.makeText(a,I18n.resourceString(a,R.string.message_update_downloading,m.version),Toast.LENGTH_SHORT).show();
        Context app=a.getApplicationContext();
        new Thread(() -> {
            File f=null;
            try {
                // Refetch manifest: a new release must get a new user-reviewed prompt.
                Manifest actual=requestManifest();
                if(actual.code!=m.code||!actual.hash.equals(m.hash)||!actual.version.equals(m.version)||actual.size!=m.size)
                    throw new IOException("Update changed");
                f=new File(getUpdatesFolder(app),"Universal-TV-"+UUID.randomUUID()+".apk");
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(FileOutputStream out=new FileOutputStream(f)){fetch(m.url,out,m.size,digest);}
                validateArchive(app,m,f,hex(digest.digest()));
                final File validated=f; f=null;
                MAIN.post(()->{downloading=false;handoff(a,validated,refresh);});
            } catch(Exception e){
                if(f!=null)f.delete();
                MAIN.post(()->{downloading=false;toast(app,R.string.text_update_download_failed);if(refresh!=null)refresh.run();});
            }
        },"universal-update-download").start();
    }
    private static void handoff(Activity a,File apk,Runnable refresh) {
        if(!live(a)||(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls())) {apk.delete();return;}
        try {
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFileProvider.getUriForApk(apk),UpdateFileProvider.APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ResolveInfo r=a.getPackageManager().resolveActivity(i,PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_SYSTEM_ONLY);
            if(r==null||r.activityInfo==null)throw new IOException("No system package installer");
            i.setClassName(r.activityInfo.packageName,r.activityInfo.name);a.startActivity(i);
        } catch(Exception e){apk.delete();toast(a,R.string.text_update_download_failed);}
        if(refresh!=null)refresh.run();
    }
}
