package com.altvos;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;
import java.io.File;

final class UpdateCenter {
    private static final int ACCESS = 7461, INSTALL = 7462;
    private final LauncherActivity host;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (prefs, key) -> { if ("pending".equals(key)) offerPending(); };
    private SharedPreferences prefs;
    private AlertDialog dialog;
    private Thread worker;
    private boolean active, installing;
    private GithubRelease awaitingAccess;
    private File installingApk;
    private Runnable deferred;

    UpdateCenter(LauncherActivity host) { this.host = host; }

    void resume() {
        active = true;
        if (prefs == null) {
            prefs = UpdateJob.preferences(host);
            UpdateJob.schedule(host);
            UpdateProvider.clean(host);
        }
        prefs.registerOnSharedPreferenceChangeListener(listener);
        if (deferred != null) {
            Runnable next = deferred;
            deferred = null;
            next.run();
        } else offerPending();
    }

    void pause() {
        active = false;
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    void destroy() {
        cancel();
        if (dialog != null) dialog.dismiss();
    }

    private void offerPending() {
        if (!active || !UpdateJob.enabled(host) || worker != null || installing || awaitingAccess != null
                || (dialog != null && dialog.isShowing())) return;
        String json = prefs.getString("pending", null);
        if (json == null) return;
        prefs.edit().remove("pending").apply();
        try {
            GithubRelease release = new GithubRelease(json);
            PackageInfo current = GithubRelease.installed(host);
            if (UpdatePolicy.newer(release.code, GithubRelease.code(current))) offer(release, current.versionName);
        } catch (Exception ignored) { /* A manual check always fetches fresh metadata. */ }
    }

    private AlertDialog.Builder panel(String message) {
        if (dialog != null) dialog.dismiss();
        return new AlertDialog.Builder(host).setTitle("Центр обновления UNVRSL TV").setMessage(message);
    }

    private void failure(String message) {
        dialog = panel(message).setPositiveButton("Повторить", (d, i) -> check())
                .setNegativeButton("Закрыть", null).show();
    }

    private void cancel() {
        if (worker != null) worker.interrupt();
        worker = null;
        deferred = null;
    }

    private void start(String message, Runnable task) {
        cancel();
        dialog = panel(message).setNegativeButton("Отмена", (d, i) -> cancel())
                .setOnCancelListener(d -> cancel()).show();
        worker = new Thread(task, "altvos-update");
        worker.start();
    }

    private void foreground(Runnable action) {
        if (host.isDestroyed() || host.isFinishing()) return;
        if (active) action.run();
        else deferred = action;
    }

    private void finish(Runnable action) {
        Thread source = Thread.currentThread();
        host.runOnUiThread(() -> {
            if (worker != source) return;
            worker = null;
            foreground(action);
        });
    }

    void check() {
        if (!active || installing || awaitingAccess != null) return;
        prefs.edit().remove("pending").apply();
        start("Проверяем обновления на GitHub…", () -> {
            try {
                PackageInfo current = GithubRelease.installed(host);
                GithubRelease release = new GithubRelease(GithubRelease.latest());
                long installedCode = GithubRelease.code(current);
                if (UpdatePolicy.newer(release.code, installedCode)) finish(() -> offer(release, current.versionName));
                else if (release.code < installedCode) finish(() -> failure("Доступный релиз старее установленной версии. Обновление не требуется."));
                else if (!release.version.equals(current.versionName)) finish(() -> failure("Версия релиза не соответствует установленной."));
                else finish(() -> dialog = panel("Установлена актуальная версия UNVRSL TV " + current.versionName)
                        .setPositiveButton("Закрыть", null).show());
            } catch (Exception error) { report(error); }
        });
    }

    private void report(Exception error) {
        String reason = error instanceof UpdatePolicy.UpdateError ? error.getMessage()
                : "Не удалось получить обновление. Проверьте сеть и свободное место.";
        finish(() -> failure(reason));
    }

    private void offer(GithubRelease release, String current) {
        String versions = "Установлена " + current + "    →    Доступна " + release.version;
        if (release.size <= 0) {
            failure(versions + "\n\nВ релизе нет подходящего APK для этого устройства.");
            return;
        }
        dialog = panel(versions + "\n\n" + (release.notes.isEmpty() ? "Описание изменений отсутствует." : release.notes) + "\n\nУстановка требует подтверждения в системном установщике Android.")
                .setPositiveButton("Обновить", (d, i) -> authorize(release))
                .setNegativeButton("Позже", null).show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }

    private void authorize(GithubRelease release) {
        if (host.getPackageManager().canRequestPackageInstalls()) {
            download(release);
            return;
        }
        dialog = panel("Разрешите установку приложений из UNVRSL TV в настройках Android. После возврата можно повторить проверку и подтвердить загрузку.")
                .setPositiveButton("Настройки", (d, i) -> {
                    awaitingAccess = release;
                    try {
                        host.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + host.getPackageName())), ACCESS);
                    } catch (RuntimeException unavailable) {
                        awaitingAccess = null;
                        failure("Откройте настройки безопасности Android и разрешите установку из UNVRSL TV.");
                    }
                }).setNegativeButton("Позже", null).show();
    }

    private void download(GithubRelease release) {
        start("Загрузка UNVRSL TV " + release.version + " · 0%", () -> {
            Thread source = Thread.currentThread();
            File temp = null;
            try {
                UpdateProvider.clean(host);
                temp = File.createTempFile("update-", ".apk", UpdateProvider.folder(host));
                release.download(host, temp, percent -> host.runOnUiThread(() -> {
                    if (worker == source) dialog.setMessage(percent == 100 ? "Проверяем APK…"
                            : "Загрузка UNVRSL TV " + release.version + " · " + percent + "%");
                }));
                File verified = temp;
                host.runOnUiThread(() -> {
                    if (worker != source) { verified.delete(); return; }
                    worker = null;
                    dialog.dismiss();
                    File approved = new File(UpdateProvider.folder(host), "Universal-TV-"
                            + java.util.UUID.randomUUID() + ".apk");
                    if (verified.renameTo(approved)) foreground(() -> install(approved));
                    else {
                        verified.delete();
                        foreground(() -> failure("Не удалось сохранить APK"));
                    }
                });
            } catch (Exception error) {
                if (temp != null) temp.delete();
                report(error);
            }
        });
    }

    private void install(File approved) {
        if (!active || host.isDestroyed() || host.isFinishing()
                || !host.getPackageManager().canRequestPackageInstalls()) {
            approved.delete();
            return;
        }
        Uri uri = UpdateProvider.uri(host, approved);
        try {
            Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putExtra(Intent.EXTRA_RETURN_RESULT, true);
            ResolveInfo target = host.getPackageManager().resolveActivity(intent,
                    PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);
            if (target == null || target.activityInfo == null)
                throw new IllegalStateException("System package installer unavailable");
            intent.setClassName(target.activityInfo.packageName, target.activityInfo.name);
            installing = true;
            installingApk = approved;
            host.startActivityForResult(intent, INSTALL);
        } catch (RuntimeException error) {
            installing = false;
            installingApk = null;
            host.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            approved.delete();
            failure("Не удалось открыть системный установщик Android");
        }
    }

    void result(int request, int result) {
        if (request == ACCESS && awaitingAccess != null) {
            awaitingAccess = null;
            foreground(() -> {
                if (host.getPackageManager().canRequestPackageInstalls()) check();
                else failure("Android не разрешил установку из UNVRSL TV");
            });
        } else if (request == INSTALL) {
            installing = false;
            if (installingApk != null) {
                host.revokeUriPermission(UpdateProvider.uri(host, installingApk), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                installingApk.delete();
                installingApk = null;
            }
            if (result != Activity.RESULT_OK)
                foreground(() -> failure("Установка отменена или отклонена Android"));
        }
    }
}
