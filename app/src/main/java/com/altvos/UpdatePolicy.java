package com.altvos;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.function.IntConsumer;

/** Policy of the independent UNVRSL TV release channel. No upstream APKs. */
final class UpdatePolicy {
    static final String APP_ID = "com.unvrsl.tv.universal";
    static final String CERT = "6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff";
    static final String RELEASE_ROOT = "https://github.com/butafutsiy/unvrsl-tv/releases/download/";
    static final String MANIFEST = RELEASE_ROOT + "universal-tv-ota-v2/update.json";
    // The full multi-ABI Rust/Slint APK is substantially larger than the previous launcher.
    static final long MAX_BYTES = 160L * 1024 * 1024;

    static final class UpdateError extends IOException {
        UpdateError(String message) { super(message); }
    }

    static long integer(Object value) throws UpdateError {
        if (!(value instanceof Long || value instanceof Integer))
            throw new UpdateError("Размер и версия должны быть целыми числами");
        return ((Number)value).longValue();
    }

    static String string(Object value) throws UpdateError {
        if (!(value instanceof String)) throw new UpdateError("Некорректные данные обновления");
        return (String)value;
    }

    static String immutableUrl(long code) {
        return RELEASE_ROOT + "universal-tv-code-" + code + "/Universal-TV.apk";
    }

    static void validateMetadata(Object schema, String app, String signer, long code,
                                 String version, long size, String hash, String url, String changelog)
            throws UpdateError {
        if (integer(schema) != 1L || !APP_ID.equals(app) || !CERT.equals(signer)
                || code < 1 || code > 2100000000L || size < 10000 || size > MAX_BYTES
                || !version.matches("[0-9][A-Za-z0-9._-]{0,62}") || !hash.matches("[a-f0-9]{64}")
                || !immutableUrl(code).equals(url) || changelog.length() > 8000)
            throw new UpdateError("Некорректный канал или описание обновления");
    }

    static boolean newer(long candidate, long installed) {
        return candidate > installed;
    }

    static boolean trustedHost(URL address, String canonical) {
        String host = address.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(address.getProtocol()) || address.getUserInfo() != null
                || (address.getPort() != -1 && address.getPort() != 443)
                || address.getRef() != null) return false;
        if ("github.com".equals(host)) return canonical.equals(address.toExternalForm());
        return host.equals("release-assets.githubusercontent.com")
                || host.equals("objects.githubusercontent.com")
                || host.equals("github-releases.githubusercontent.com");
    }

    static void validateInstalled(String app, String signer) throws UpdateError {
        if (!APP_ID.equals(app) || !CERT.equals(signer))
            throw new UpdateError("Установленное приложение не принадлежит каналу UNVRSL TV");
    }

    static void validateArchive(String app, String signer, long code, String version,
                                long expectedCode, String expectedVersion, long installedCode,
                                int minSdk, int deviceSdk) throws UpdateError {
        if (!APP_ID.equals(app) || !CERT.equals(signer) || code != expectedCode
                || !newer(code, installedCode) || !expectedVersion.equals(version) || minSdk > deviceSdk)
            throw new UpdateError("APK имеет другую подпись, пакет или неподходящую версию Android");
    }

    static String hex(byte[] digest) {
        StringBuilder out = new StringBuilder(digest.length * 2);
        for (byte b : digest) out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }

    static void validateDigest(String actual, String expected) throws UpdateError {
        if (!expected.equals(actual)) throw new UpdateError("Контрольная сумма APK не совпадает");
    }

    static void copy(InputStream input, OutputStream output, long size, IntConsumer progress,
                     MessageDigest digest) throws IOException {
        byte[] buffer = new byte[65536];
        long total = 0;
        int previous = -1;
        for (int count; (count = input.read(buffer)) != -1;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            total += count;
            if (total > size) throw new UpdateError("Размер APK не совпадает с релизом");
            output.write(buffer, 0, count);
            digest.update(buffer, 0, count);
            int percent = (int) (total * 100 / size);
            if (percent != previous) progress.accept(percent);
            previous = percent;
        }
        if (total != size) throw new UpdateError("Загрузка прервана");
    }
}
