package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

final class GitHubUpdates {
    private static final String REPO = BuildConfig.UPDATE_REPOSITORY;
    private static final String ASSET = "LotteDeliveryPlus.apk";
    private static final String LEGACY_ASSET = "CameraAddressAddon.apk";
    private static final String DOWNLOAD_ID = "githubUpdateDownload";
    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::pollDownload;
    private boolean checked;
    private boolean active;
    private boolean askedForPermission;
    private String availableVersion, availableAsset;

    GitHubUpdates(Activity activity) { this.activity = activity; }

    void resume() {
        if (REPO.isEmpty()) return;
        active = true;
        if (downloadId() >= 0) handler.post(poll);
        else if (availableVersion != null) offerUpdate();
        if (checked) return;
        checked = true;
        new Thread(this::check, "github-update").start();
    }

    void pause() {
        active = false;
        handler.removeCallbacks(poll);
    }

    private void check() {
        String[] found = latest();
        if (found == null) return;
        handler.post(() -> {
            availableVersion = found[0];
            availableAsset = found[1];
            if (active && !activity.isFinishing() && downloadId() < 0) offerUpdate();
        });
    }

    /** The newer published release and its asset name, or null (none, offline or not newer). */
    static String[] latest() {
        if (REPO.isEmpty()) return null;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", "SMBiseo");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            if (connection.getResponseCode() != 200) return null;
            JSONObject release;
            try (var input = connection.getInputStream(); var data = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                int count;
                while ((count = input.read(chunk)) != -1) {
                    if (data.size() + count > 262144) return null;
                    data.write(chunk, 0, count);
                }
                release = new JSONObject(new String(data.toByteArray(), StandardCharsets.UTF_8));
            }
            String tag = release.optString("tag_name");
            if (release.optBoolean("draft") || release.optBoolean("prerelease")
                    || !isNewer(tag, BuildConfig.VERSION_NAME)) return null;
            JSONArray assets = release.optJSONArray("assets");
            if (assets == null) return null;
            for (String filename : new String[]{ASSET, LEGACY_ASSET}) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset != null && filename.equals(asset.optString("name"))
                            && downloadUrl(tag, filename).equals(asset.optString("browser_download_url")))
                        return new String[]{tag, filename};
                }
            }
        } catch (Exception unavailable) {
            // Offline delivery stays available even when GitHub cannot be reached.
        } finally {
            if (connection != null) connection.disconnect();
        }
        return null;
    }

    static boolean isNewer(String tag, String installed) {
        if (!tag.matches("v[0-9]{1,6}(?:[.][0-9]{1,6}){2}")
                || !installed.matches("[0-9]{1,6}(?:[.][0-9]{1,6}){1,2}")) return false;
        String[] next = tag.substring(1).split("[.]");
        String[] current = installed.split("[.]");
        for (int i = 0; i < 3; i++) {
            int compare = Integer.compare(Integer.parseInt(next[i]), (i < current.length ? Integer.parseInt(current[i]) : 0));
            if (compare != 0) return compare > 0;
        }
        return false;
    }

    private static String downloadUrl(String tag, String filename) {
        return "https://github.com/" + REPO + "/releases/download/" + tag + "/" + filename;
    }

    private void offerUpdate() {
        String tag = availableVersion;
        String filename = availableAsset;
        availableVersion = null;
        UpdateNotice.markShown(activity, tag);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.app_name) + " 새 버전 " + tag)
                .setIcon(R.drawable.ic_brand_badge)
                .setMessage("GitHub에서 업데이트를 내려받고 설치를 확인하세요.")
                .setNegativeButton("나중에", null)
                .setPositiveButton("업데이트", (dialog, which) -> download(tag, filename))
                .show();
    }

    private long downloadId() {
        return AddonState.preferences(activity).getLong(DOWNLOAD_ID, -1);
    }

    private void download(String tag, String filename) {
        try {
            var request = new DownloadManager.Request(Uri.parse(downloadUrl(tag, filename)))
                    .setTitle(activity.getString(R.string.app_name) + " " + tag)
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS,
                            "SMBiseo-" + tag + "-" + System.currentTimeMillis() + ".apk");
            long id = activity.getSystemService(DownloadManager.class).enqueue(request);
            AddonState.preferences(activity).edit().putLong(DOWNLOAD_ID, id).apply();
            askedForPermission = false;
            handler.post(poll);
        } catch (RuntimeException failure) {
            show("업데이트를 다운로드하지 못했습니다.");
        }
    }

    private void pollDownload() {
        if (!active || activity.isFinishing()) return;
        long id = downloadId();
        if (id < 0) return;
        DownloadManager downloads = activity.getSystemService(DownloadManager.class);
        try (var cursor = downloads.query(new DownloadManager.Query().setFilterById(id))) {
            if (cursor == null || !cursor.moveToFirst()) {
                forgetDownload();
                return;
            }
            int status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (status == DownloadManager.STATUS_FAILED) {
                forgetDownload();
                show("업데이트를 다운로드하지 못했습니다.");
            } else if (status == DownloadManager.STATUS_SUCCESSFUL) {
                String file = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
                if (!matchesInstalledApp(file)) {
                    forgetDownload();
                    downloads.remove(id);
                    show("이 앱의 서명과 일치하는 업데이트 파일이 아닙니다.");
                    return;
                }
                install(downloads.getUriForDownloadedFile(id));
            } else {
                handler.postDelayed(poll, 750);
            }
        } catch (RuntimeException failure) {
            forgetDownload();
            show("업데이트 파일을 열 수 없습니다.");
        }
    }

    @SuppressWarnings("deprecation") // GET_SIGNATURES supports both API 26 and the existing single signer.
    private boolean matchesInstalledApp(String file) {
        if (file == null) return false;
        Uri local = Uri.parse(file);
        if (!"file".equals(local.getScheme()) || local.getPath() == null) return false;
        PackageManager packages = activity.getPackageManager();
        try {
            var installed = packages.getPackageInfo(activity.getPackageName(), PackageManager.GET_SIGNATURES);
            var update = packages.getPackageArchiveInfo(local.getPath(), PackageManager.GET_SIGNATURES);
            return update != null && activity.getPackageName().equals(update.packageName)
                    && update.versionCode > installed.versionCode && installed.signatures != null
                    && installed.signatures.length == 1 && Arrays.equals(installed.signatures, update.signatures);
        } catch (PackageManager.NameNotFoundException failure) {
            return false;
        }
    }

    private void install(Uri apk) {
        if (apk == null) {
            forgetDownload();
            show("업데이트 파일을 찾을 수 없습니다.");
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            if (askedForPermission) {
                forgetDownload();
                return;
            }
            askedForPermission = true;
            new AlertDialog.Builder(activity).setTitle("업데이트 설치 허용")
                    .setMessage("설정에서 SM비서의 앱 설치를 허용하면 설치 확인 화면이 열려요.")
                    .setNegativeButton("나중에", (dialog, action) -> forgetDownload())
                    .setOnCancelListener(dialog -> forgetDownload())
                    .setPositiveButton("설정 열기", (dialog, action) -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                        } catch (RuntimeException unavailable) {
                            forgetDownload();
                            show("설치 권한 설정을 열 수 없습니다.");
                        }
                    }).show();
            return;
        }
        forgetDownload();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(apk, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException blocked) {
            show("안드로이드에서 설치 화면을 열 수 없습니다.");
        }
    }

    private void forgetDownload() {
        AddonState.preferences(activity).edit().remove(DOWNLOAD_ID).apply();
    }

    private void show(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}

