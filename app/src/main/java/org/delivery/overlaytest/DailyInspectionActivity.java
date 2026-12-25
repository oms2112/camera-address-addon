package org.delivery.overlaytest;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.time.LocalDate;
import java.util.Base64;

/**
 * 일상 점검: the driver's daily vehicle inspection log (formerly a standalone app),
 * shown as a bundled web page under an SM비서 header.
 */
public final class DailyInspectionActivity extends Activity {
    static final String EXTRA_QUICK_CHECK = "inspection_quick_check";
    static final String WEB_PREFS = "daily_inspection_web";
    static final String WEB_DB_KEY = "database";
    private static final String PAGE = "file:///android_asset/inspection/index.html";
    private static final String FOLDER = "SM비서 일상점검";
    private static final int BACKGROUND = 0xFFF7F8FA, INK = 0xFF1F2937, RECORD = 0xFF2563EB;
    private static final int REQUEST_NOTIFICATIONS = 73, REQUEST_BACKUP_FILE = 74;
    private DashboardUi ui;
    private WebView webView;
    private boolean quickCheckShown;
    private ValueCallback<Uri[]> fileChooser;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        var root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);
        var header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        var back = headerButton(header);
        back.setContentDescription("뒤로 가기");
        back.setOnClickListener(v -> finish());
        var title = new TextView(this);
        title.setText("일상 점검");
        title.setTextColor(INK);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        var balance = headerButton(header);
        balance.setVisibility(View.INVISIBLE);
        balance.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        webView = new WebView(this);
        webView.setBackgroundColor(BACKGROUND);
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !request.getUrl().toString().startsWith(PAGE);
            }

            @Override public void onPageFinished(WebView view, String url) {
                maybePromptQuickCheck();
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileChooser != null) fileChooser.onReceiveValue(null);
                fileChooser = callback;
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json")
                        .putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[]{"application/json", "text/json", "application/octet-stream"});
                try {
                    startActivityForResult(pick, REQUEST_BACKUP_FILE);
                    return true;
                } catch (Exception ex) {
                    fileChooser = null;
                    return false;
                }
            }
        });
        webView.addJavascriptInterface(new Bridge(), "AndroidDownloads");
        webView.loadUrl(PAGE);
    }

    private Button headerButton(LinearLayout parent) {
        var view = new Button(this);
        ui.action(view, RECORD, Color.TRANSPARENT, false);
        view.setText("뒤로");
        view.setTextSize(15);
        view.setCompoundDrawablePadding(ui.dp(6));
        view.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_back, RECORD, 18), null, null, null);
        parent.addView(view, new LinearLayout.LayoutParams(-2, -2));
        return view;
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        quickCheckShown = false;
        if (webView != null) webView.post(this::maybePromptQuickCheck);
    }

    @Override protected void onDestroy() {
        if (fileChooser != null) {
            fileChooser.onReceiveValue(null);
            fileChooser = null;
        }
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_BACKUP_FILE) {
            if (fileChooser != null) {
                Uri selected = resultCode == RESULT_OK && data != null ? data.getData() : null;
                fileChooser.onReceiveValue(selected == null ? null : new Uri[]{selected});
                fileChooser = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /** The widget's 모두 양호 button lands here; nothing is saved without this confirmation. */
    private void maybePromptQuickCheck() {
        if (quickCheckShown || !getIntent().getBooleanExtra(EXTRA_QUICK_CHECK, false)) return;
        quickCheckShown = true;
        new AlertDialog.Builder(this)
                .setTitle("모두 양호로 점검 저장")
                .setMessage("오늘 11개 항목을 모두 양호로 기록합니다. 실제 차량 점검을 마치고 "
                        + "모든 항목이 양호한 경우에만 저장해 주세요.")
                .setNegativeButton("취소", (dialog, which) -> getIntent().removeExtra(EXTRA_QUICK_CHECK))
                .setPositiveButton("확인 후 저장", (dialog, which) -> {
                    getIntent().removeExtra(EXTRA_QUICK_CHECK);
                    if (webView != null) webView.evaluateJavascript(
                            "window.applyWidgetQuickCheck && window.applyWidgetQuickCheck()", null);
                })
                .show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_NOTIFICATIONS && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            InspectionReminders.reschedule(this);
        }
    }

    private void saveFile(Uri collection, String directory, String fileName, String mime, byte[] bytes,
                          String done, String failed) {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "파일 저장은 Android 10 이상에서 할 수 있어요.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName.replaceAll("[^\\p{L}\\p{N}._-]", "_"));
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, directory + "/" + FOLDER);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(collection, values);
            if (uri == null) throw new IllegalStateException("insert failed");
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("open failed");
                out.write(bytes);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            Toast.makeText(this, done, Toast.LENGTH_SHORT).show();
        } catch (Exception ex) {
            Toast.makeText(this, failed, Toast.LENGTH_LONG).show();
        }
    }

    private Uri downloads() {
        return Build.VERSION.SDK_INT >= 29 ? MediaStore.Downloads.EXTERNAL_CONTENT_URI : null;
    }

    /** Method names match the page's window.AndroidDownloads calls. */
    private final class Bridge {
        @JavascriptInterface public void configureReminder(boolean enabled, String time, int repeatMinutes,
                                                           boolean autoSave, String offDaysJson) {
            runOnUiThread(() -> InspectionReminders.configure(DailyInspectionActivity.this,
                    enabled, time, repeatMinutes, autoSave, offDaysJson));
        }

        @JavascriptInterface public String loadDatabase() {
            return getSharedPreferences(WEB_PREFS, MODE_PRIVATE).getString(WEB_DB_KEY, "");
        }

        @JavascriptInterface public void saveDatabase(String json) {
            getSharedPreferences(WEB_PREFS, MODE_PRIVATE).edit().putString(WEB_DB_KEY, json).apply();
        }

        @JavascriptInterface public void requestNotificationPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
                }
            });
        }

        @JavascriptInterface public void onDailyStatus(String date, boolean completed, String vehicle,
                                                       String result, String time) {
            runOnUiThread(() -> {
                SharedPreferences prefs = getSharedPreferences(InspectionReminders.PREFS, MODE_PRIVATE);
                SharedPreferences.Editor edit = prefs.edit()
                        .putString(InspectionReminders.KEY_VEHICLE, vehicle == null ? "" : vehicle);
                boolean today = LocalDate.now().toString().equals(date);
                if (today) {
                    edit.putString(InspectionReminders.KEY_DONE_DATE, completed ? date : "")
                            .putString(InspectionReminders.KEY_DONE_RESULT, completed ? result : "")
                            .putString(InspectionReminders.KEY_DONE_TIME, completed ? time : "");
                }
                edit.apply();
                if (today && completed) InspectionReminders.scheduleTomorrow(DailyInspectionActivity.this);
                InspectionWidget.updateAll(DailyInspectionActivity.this);
            });
        }

        @JavascriptInterface public void printPage() {
            runOnUiThread(() -> {
                PrintManager manager = (PrintManager) getSystemService(PRINT_SERVICE);
                if (manager != null && webView != null) {
                    manager.print("운수종사자_일상점검표", webView.createPrintDocumentAdapter("일상점검표"),
                            new PrintAttributes.Builder().build());
                }
            });
        }

        @JavascriptInterface public void saveCsv(String fileName, String base64) {
            runOnUiThread(() -> saveFile(downloads(), Environment.DIRECTORY_DOWNLOADS, fileName, "text/csv",
                    decode(base64), "다운로드 폴더에 CSV를 저장했어요.", "CSV 저장에 실패했어요."));
        }

        @JavascriptInterface public void saveBackup(String fileName, String base64) {
            runOnUiThread(() -> saveFile(downloads(), Environment.DIRECTORY_DOWNLOADS, fileName,
                    "application/json", decode(base64),
                    "다운로드 폴더에 백업 파일을 저장했어요.", "백업 파일 저장에 실패했어요."));
        }

        @JavascriptInterface public void saveImage(String fileName, String dataUrl) {
            runOnUiThread(() -> {
                int comma = dataUrl == null ? -1 : dataUrl.indexOf(',');
                byte[] bytes = comma < 0 ? null : decode(dataUrl.substring(comma + 1));
                if (bytes == null) {
                    Toast.makeText(DailyInspectionActivity.this, "이미지 저장에 실패했어요.", Toast.LENGTH_LONG).show();
                    return;
                }
                saveFile(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_PICTURES,
                        fileName, "image/png", bytes, "사진 앱에 이미지를 저장했어요.", "이미지 저장에 실패했어요.");
            });
        }

        private byte[] decode(String base64) {
            try {
                return Base64.getDecoder().decode(base64);
            } catch (IllegalArgumentException | NullPointerException ex) {
                return null;
            }
        }
    }
}
