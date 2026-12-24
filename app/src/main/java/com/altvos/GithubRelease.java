package com.altvos;

import com.altvos.UpdatePolicy.UpdateError;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

/** Fork-specific manifest; the original altvOS Github releases are not consulted. */
final class GithubRelease {
    final String version, notes, url, hash;
    final long size, code;

    GithubRelease(String json) throws JSONException, IOException {
        JSONObject manifest = new JSONObject(json);
        version = UpdatePolicy.string(manifest.get("versionName"));
        notes = manifest.has("changelog") ? UpdatePolicy.string(manifest.get("changelog")) : "";
        size = UpdatePolicy.integer(manifest.get("size"));
        code = UpdatePolicy.integer(manifest.get("versionCode"));
        hash = UpdatePolicy.string(manifest.get("sha256"));
        url = UpdatePolicy.string(manifest.get("apkUrl"));
        UpdatePolicy.validateMetadata(manifest.get("schema"), UpdatePolicy.string(manifest.get("package")),
                UpdatePolicy.string(manifest.get("signer")), code, version, size, hash, url, notes);
    }

    private static HttpsURLConnection connect(String address) throws IOException {
        URL next = new URL(address);
        for (int redirects = 0; redirects < 6; redirects++) {
            if (!UpdatePolicy.trustedHost(next, address)) throw new UpdateError("Недоверенный адрес обновления");
            HttpsURLConnection connection = (HttpsURLConnection) next.openConnection();
            boolean retain = false;
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", "UNVRSL-TV-Updater");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setUseCaches(false);
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String target = connection.getHeaderField("Location");
                    if (target == null) throw new UpdateError("Некорректное перенаправление");
                    next = new URL(next, target);
                    continue;
                }
                if (status != 200) throw new UpdateError("GitHub вернул ошибку " + status);
                retain = true;
                return connection;
            } finally { if (!retain) connection.disconnect(); }
        }
        throw new UpdateError("Слишком много перенаправлений");
    }

    static String latest() throws IOException {
        HttpsURLConnection connection = connect(UpdatePolicy.MANIFEST);
        try {
            if (connection.getContentLengthLong() > 65536) throw new UpdateError("Слишком большой ответ GitHub");
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (data.size() + count > 65536) throw new UpdateError("Слишком большой ответ GitHub");
                    data.write(buffer, 0, count);
                }
                return new String(data.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally { connection.disconnect(); }
    }

    static PackageInfo installed(Context context) throws Exception {
        PackageInfo installed = context.getPackageManager().getPackageInfo(context.getPackageName(), flags());
        UpdatePolicy.validateInstalled(installed.packageName, signer(installed));
        return installed;
    }

    void download(Context context, File apk, IntConsumer progress) throws Exception {
        PackageInfo installed = installed(context);
        if (!UpdatePolicy.newer(code, code(installed))) throw new UpdateError("Версия не подходит для обновления");
        // A changed rolling manifest must be reviewed again, not silently installed.
        GithubRelease actual = new GithubRelease(latest());
        if (code != actual.code || size != actual.size || !hash.equals(actual.hash)
                || !version.equals(actual.version) || !url.equals(actual.url) || !notes.equals(actual.notes))
            throw new UpdateError("Релиз изменился. Проверьте обновления ещё раз.");
        HttpsURLConnection connection = connect(url);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try {
            long length = connection.getContentLengthLong();
            if (length >= 0 && length != size) throw new UpdateError("Размер APK не совпадает с релизом");
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(apk)) {
                UpdatePolicy.copy(input, output, size, progress, digest);
            }
        } finally { connection.disconnect(); }
        if (apk.length() != size) throw new UpdateError("Размер APK не совпадает с релизом");
        UpdatePolicy.validateDigest(UpdatePolicy.hex(digest.digest()), hash);

        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk)) {
            boolean compatible = false;
            for (String abi : Build.SUPPORTED_ABIS) {
                if (zip.getEntry("lib/" + abi + "/libaltvos.so") != null) {
                    compatible = true;
                    break;
                }
            }
            if (!compatible) throw new UpdateError("APK не поддерживает архитектуру устройства");
        } catch (java.util.zip.ZipException invalid) {
            throw new UpdateError("Загруженный APK повреждён");
        }

        PackageInfo candidate = context.getPackageManager().getPackageArchiveInfo(apk.getPath(), flags());
        if (candidate == null || candidate.applicationInfo == null) throw new UpdateError("APK повреждён");
        UpdatePolicy.validateArchive(candidate.packageName, signer(candidate), code(candidate),
                candidate.versionName, code, version, code(installed), candidate.applicationInfo.minSdkVersion,
                Build.VERSION.SDK_INT);
    }

    private static int flags() {
        return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
    }

    @SuppressWarnings("deprecation") private static String signer(PackageInfo info) throws Exception {
        Signature[] sig = Build.VERSION.SDK_INT >= 28
                ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners()) : info.signatures;
        if (sig == null || sig.length != 1) throw new UpdateError("Некорректная подпись APK");
        return UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray()));
    }

    @SuppressWarnings("deprecation") static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
}
