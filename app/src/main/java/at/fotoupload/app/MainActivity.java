package at.fotoupload.app;

import android.app.Activity;
import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceError;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.os.Build;
import android.content.pm.PackageManager;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.EditText;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Toast;
import android.util.Log;
import androidx.core.view.ViewCompat;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONTokener;

public class MainActivity extends Activity {
    private boolean uploadServiceActive = false;
    private static final int CHOOSE_FILE = 100;
    private static final int CAPTURE_PHOTO = 101;
    private static final int EDIT_SETTINGS = 102;
    static final String PREFERENCES = "foto_upload_settings";
    static final String SERVER_KEY = "server";
    private static final Uri CAMERA_URI = Uri.parse("content://at.fotoupload.app.camera/capture.jpg");
    private WebView browser;
    private LinearLayout offline;
    private ValueCallback<Uri[]> fileCallback;
    private Uri server;
    private Uri[] sharedFiles;
    private boolean sharedAlbumPicker;

    @SuppressLint("SetJavaScriptEnabled")
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.rgb(23, 60, 52));
        layout.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });
        getWindow().setStatusBarColor(Color.rgb(23, 60, 52));
        getWindow().setNavigationBarColor(Color.rgb(23, 60, 52));
        LinearLayout navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        Button home = navButton(R.string.nav_home, "");
        home.setOnClickListener(view -> { if (server != null) browser.loadUrl(server.toString()); });
        home.setOnLongClickListener(view -> { showServerPicker(); return true; });
        Button refresh = navButton(R.string.nav_refresh, "");
        refresh.setOnClickListener(view -> browser.reload());
        Button gallery = navButton(R.string.nav_gallery, "");
        gallery.setOnClickListener(view -> openNativeGallery());
        Button settings = navButton(R.string.nav_settings, "");
        settings.setOnClickListener(view -> editSettings());
        Button queue = navButton(R.string.nav_queue, "");
        queue.setOnClickListener(view -> showQueue());
        navigation.addView(home, new LinearLayout.LayoutParams(0, -1, 1));
        navigation.addView(refresh, new LinearLayout.LayoutParams(0, -1, 1));
        navigation.addView(gallery, new LinearLayout.LayoutParams(0, -1, 1));
        navigation.addView(queue, new LinearLayout.LayoutParams(0, -1, 1));
        navigation.addView(settings, new LinearLayout.LayoutParams(0, -1, 1));
        FrameLayout content = new FrameLayout(this);
        browser = new WebView(this);
        content.addView(browser, new FrameLayout.LayoutParams(-1, -1));
        offline = makeOfflineView();
        content.addView(offline, new FrameLayout.LayoutParams(-1, -1));
        layout.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        layout.addView(navigation, new LinearLayout.LayoutParams(-1, dp(56)));
        setContentView(layout);
        WebSettings web = browser.getSettings();
        web.setJavaScriptEnabled(true);
        web.setTextZoom(100);
        web.setUserAgentString(web.getUserAgentString() + " FotoUploadAndroid/1");
        web.setDomStorageEnabled(true);
        web.setSaveFormData(false);
        web.setAllowFileAccess(false);
        web.setAllowContentAccess(true);
        web.setAllowFileAccessFromFileURLs(false);
        web.setAllowUniversalAccessFromFileURLs(false);
        web.setGeolocationEnabled(false);
        web.setMediaPlaybackRequiresUserGesture(true);
        web.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false);
        browser.addJavascriptInterface(new UploadBridge(), "AndroidUpload");
        browser.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
        browser.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if (!sameServer(Uri.parse(url))) {
                    view.stopLoading();
                    view.removeJavascriptInterface("AndroidUpload");
                    Uri target = Uri.parse(url);
                    if ("https".equalsIgnoreCase(target.getScheme())) {
                        startActivity(new Intent(Intent.ACTION_VIEW, target));
                    }
                    return;
                }
                view.addJavascriptInterface(new UploadBridge(), "AndroidUpload");
                browser.setVisibility(View.VISIBLE);
                offline.setVisibility(View.GONE);
            }

            @Override public void onPageFinished(WebView view, String url) {
                if (sharedFiles != null && sharedAlbumPicker && sameServer(Uri.parse(url))) {
                    sharedAlbumPicker = false;
                    showSharedAlbumPicker();
                }
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) showOffline();
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri target = request.getUrl();
                if (sameServer(target)) return false;
                if ("https".equals(target.getScheme()) || "http".equals(target.getScheme())) {
                    startActivity(new Intent(Intent.ACTION_VIEW, target));
                }
                return true;
            }
        });
        browser.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                if (sharedFiles != null && sharedFiles.length > 0) {
                    Uri[] selected = sharedFiles;
                    sharedFiles = null;
                    callback.onReceiveValue(selected);
                    Toast.makeText(MainActivity.this, R.string.shared_uploading, Toast.LENGTH_SHORT).show();
                    return true;
                }
                fileCallback = callback;
                if (params.isCaptureEnabled()) {
                    Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                    camera.putExtra(MediaStore.EXTRA_OUTPUT, CAMERA_URI);
                    camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivityForResult(camera, CAPTURE_PHOTO);
                        return true;
                    } catch (android.content.ActivityNotFoundException error) {
                        // Fall through to the system photo picker.
                    }
                }
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try { startActivityForResult(intent, CHOOSE_FILE); }
                catch (Exception error) { fileCallback = null; callback.onReceiveValue(null); return false; }
                return true;
            }
        });
        browser.setDownloadListener((url, agent, disposition, mime, length) -> {
            Uri target = Uri.parse(url);
            if (!sameServer(target)) return;
            DownloadManager.Request request = new DownloadManager.Request(target);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) request.addRequestHeader("Cookie", cookie);
            request.addRequestHeader("User-Agent", agent);
            request.setMimeType(mime);
            request.setTitle(getString(R.string.app_name));
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS,
                android.webkit.URLUtil.guessFileName(url, disposition, mime));
            ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(request);
            Toast.makeText(this, R.string.download_started, Toast.LENGTH_SHORT).show();
        });
        migratePreferences();
        String saved = getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(SERVER_KEY, "");
        if (!saved.isEmpty()) server = Uri.parse(saved);
        receiveSharedFiles(getIntent());
        if (saved.isEmpty()) editSettings();
        else {
            if (state == null || browser.restoreState(state) == null) browser.loadUrl(saved);
        }
        if (BuildConfig.ALLOW_SIDELOAD_UPDATES) checkForUpdate();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 200);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Button navButton(int labelId, String icon) {
        Button button = new Button(this);
        String label = getString(labelId);
        button.setText(icon.isEmpty() ? label : getString(R.string.nav_format, icon, label));
        button.setContentDescription(label);
        button.setAllCaps(false);
        button.setTextSize(10);
        button.setMaxLines(2);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private void openNativeGallery() {
        if (server == null) return;
        String cookie = CookieManager.getInstance().getCookie(server.toString());
        Intent intent = new Intent(this, GalleryActivity.class)
            .putExtra("server", server.toString().replaceAll("/$", ""))
            .putExtra("cookie", cookie == null ? "" : cookie);
        startActivity(intent);
    }

    private void checkForUpdate() {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(
                    "https://api.github.com/repos/ThomS263/foto-upload-android/releases/latest"
                ).openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                String installed = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                connection.setRequestProperty("User-Agent", "FotoUploadAndroid/" + installed);
                if (connection.getResponseCode() != 200) return;
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null && body.length() < 65536) body.append(line);
                }
                String latest = new JSONObject(body.toString()).optString("tag_name", "").replaceFirst("^v", "");
                if (!newer(latest, installed)) return;
                runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle(R.string.update_title)
                    .setMessage(getString(R.string.update_message, latest))
                    .setPositiveButton(R.string.download_apk, (dialog, which) -> startActivity(new Intent(
                        Intent.ACTION_VIEW, Uri.parse("https://github.com/ThomS263/foto-upload-android/releases/latest"))))
                    .setNegativeButton(R.string.later, null).show());
            } catch (Exception ignored) {
                // Updates are optional; the app remains usable without GitHub.
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private boolean newer(String candidate, String installed) {
        try {
            String[] left = candidate.split("\\.");
            String[] right = installed.split("\\.");
            for (int index = 0; index < Math.max(left.length, right.length); index++) {
                int a = index < left.length ? Integer.parseInt(left[index]) : 0;
                int b = index < right.length ? Integer.parseInt(right[index]) : 0;
                if (a != b) return a > b;
            }
        } catch (NumberFormatException ignored) { }
        return false;
    }

    private class UploadBridge {
        @JavascriptInterface public void setActive(boolean active, int count) {
            Intent service = new Intent(MainActivity.this, UploadService.class)
                .putExtra("active", active).putExtra("count", count);
            if (active) {
                uploadServiceActive = true;
                startForegroundService(service);
            } else if (uploadServiceActive) {
                uploadServiceActive = false;
                startService(service);
            }
        }

        @JavascriptInterface public void setProgress(boolean active, int running, int done, int total) {
            Intent service = new Intent(MainActivity.this, UploadService.class)
                .putExtra("active", active).putExtra("count", running)
                .putExtra("done", done).putExtra("total", total);
            if (active) {
                uploadServiceActive = true;
                startForegroundService(service);
            } else if (uploadServiceActive) {
                uploadServiceActive = false;
                startService(service);
            }
        }
    }

    private void showServerPicker() {
        Set<String> known = new LinkedHashSet<>(getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getStringSet("servers", new LinkedHashSet<>()));
        if (server != null) known.add(server.toString());
        if (known.size() < 2) {
            Toast.makeText(this, R.string.more_servers, Toast.LENGTH_SHORT).show();
            editSettings();
            return;
        }
        ArrayList<String> urls = new ArrayList<>(known);
        String[] labels = new String[urls.size()];
        for (int index = 0; index < urls.size(); index++) {
            String name = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getString("profile:" + urls.get(index), "");
            labels[index] = name.isEmpty() ? urls.get(index) : name + "\n" + urls.get(index);
        }
        new AlertDialog.Builder(this).setTitle(R.string.switch_server).setItems(labels,
            (dialog, which) -> openServer(urls.get(which))).setNegativeButton(R.string.cancel, null).show();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        receiveSharedFiles(intent);
    }

    private void receiveSharedFiles(Intent intent) {
        if (intent == null || !(Intent.ACTION_SEND.equals(intent.getAction())
            || Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction()))) return;
        ArrayList<Uri> uris = new ArrayList<>();
        if (intent.getClipData() != null) {
            for (int index = 0; index < Math.min(intent.getClipData().getItemCount(), 500); index++) {
                Uri uri = intent.getClipData().getItemAt(index).getUri();
                if (uri != null && "content".equals(uri.getScheme())) uris.add(uri);
            }
        }
        if (uris.isEmpty()) {
            if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                ArrayList<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (many != null) for (Uri uri : many) {
                    if (uris.size() >= 500) break;
                    if (uri != null && "content".equals(uri.getScheme())) uris.add(uri);
                }
            } else {
                Uri one = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if (one != null && "content".equals(one.getScheme())) uris.add(one);
            }
        }
        if (!uris.isEmpty()) {
            Uri[] selected = uris.toArray(new Uri[0]);
            if (server != null) startNativeShare(selected);
            else {
                sharedFiles = selected;
                sharedAlbumPicker = true;
                editSettings();
            }
            if ((intent.getClipData() != null && intent.getClipData().getItemCount() > 500)) {
                Toast.makeText(this, R.string.too_many_files, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void startNativeShare(Uri[] selected) {
        Toast.makeText(this, getString(R.string.queue_preparing), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<NativeQueue.StagedFile> staged = null;
            HttpURLConnection connection = null;
            try {
                NativeQueue queue = new NativeQueue(this);
                staged = queue.stage(selected);
                connection = (HttpURLConnection) new URL(server.toString().replaceAll("/$", "") + "/api/albums").openConnection();
                connection.setConnectTimeout(10_000); connection.setReadTimeout(10_000);
                if (connection.getResponseCode() != 200) throw new java.io.IOException("album api");
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                    String line; while ((line = reader.readLine()) != null && body.length() < 256_000) body.append(line);
                }
                JSONArray albums = new JSONObject(body.toString()).getJSONArray("albums");
                if (albums.length() == 0) throw new IllegalStateException("no albums");
                List<NativeQueue.StagedFile> ready = staged;
                runOnUiThread(() -> chooseNativeAlbum(albums, ready));
            } catch (Exception error) {
                Log.w("FotoUploadQueue", "Native album selection failed", error);
                if (staged != null) for (NativeQueue.StagedFile file : staged) file.file.delete();
                runOnUiThread(() -> {
                    sharedFiles = selected;
                    sharedAlbumPicker = true;
                    browser.loadUrl(server.toString());
                    Toast.makeText(this, getString(R.string.queue_fallback_web), Toast.LENGTH_LONG).show();
                });
            } finally { if (connection != null) connection.disconnect(); }
        }).start();
    }

    private void chooseNativeAlbum(JSONArray albums, List<NativeQueue.StagedFile> staged) {
        String[] names = new String[albums.length()];
        boolean[] selected = new boolean[albums.length()];
        for (int index = 0; index < names.length; index++) {
            names[index] = albums.optJSONObject(index).optString("title", getString(R.string.album));
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.choose_albums)
            .setMultiChoiceItems(names, selected, (choice, which, checked) -> selected[which] = checked)
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, (choice, which) -> deleteStaged(staged))
            .setOnCancelListener(choice -> deleteStaged(staged)).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            ArrayList<String> slugs = new ArrayList<>();
            ArrayList<String> titles = new ArrayList<>();
            for (int index = 0; index < selected.length; index++) if (selected[index]) {
                slugs.add(albums.optJSONObject(index).optString("slug"));
                titles.add(names[index]);
            }
            if (slugs.isEmpty()) {
                Toast.makeText(this, R.string.select_album_required, Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.setOnCancelListener(null);
            dialog.dismiss();
            showNativeCredentials(slugs, titles, staged);
        }));
        dialog.show();
    }

    private void showNativeCredentials(List<String> albums, List<String> titles,
                                       List<NativeQueue.StagedFile> staged) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(8), dp(24), 0);
        EditText guest = new EditText(this);
        guest.setHint(R.string.optional_name);
        guest.setSingleLine(true);
        form.addView(guest);
        ArrayList<EditText> passwords = new ArrayList<>();
        for (String title : titles) {
            EditText password = new EditText(this);
            password.setHint(getString(R.string.album_password) + " · " + title);
            password.setSingleLine(true);
            password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            form.addView(password);
            passwords.add(password);
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.queue_confirm)
            .setView(form).setPositiveButton(R.string.queue_action, null)
            .setNegativeButton(R.string.cancel, (d, which) -> deleteStaged(staged))
            .setOnCancelListener(d -> deleteStaged(staged)).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            for (EditText password : passwords) if (password.getText().length() == 0) {
                password.setError(getString(R.string.password_required));
                password.requestFocus();
                return;
            }
            try {
                NativeQueue queue = new NativeQueue(this);
                for (int index = 0; index < albums.size(); index++) queue.enqueue(
                    server.toString().replaceAll("/$", ""), albums.get(index),
                    passwords.get(index).getText().toString(), guest.getText().toString().trim(), staged);
                Toast.makeText(this, getResources().getQuantityString(
                    R.plurals.queue_added, staged.size() * albums.size(), staged.size() * albums.size()),
                    Toast.LENGTH_LONG).show();
                dialog.dismiss();
            } catch (Exception error) {
                deleteStaged(staged);
                Toast.makeText(this, R.string.queue_save_failed, Toast.LENGTH_LONG).show();
            }
        }));
        dialog.show();
    }

    private void deleteStaged(List<NativeQueue.StagedFile> staged) {
        for (NativeQueue.StagedFile file : staged) file.file.delete();
    }

    private void showQueue() {
        NativeQueue queue = new NativeQueue(this);
        List<NativeQueue.QueueItem> items = queue.items();
        if (items.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.queue_title).setMessage(R.string.queue_empty)
                .setPositiveButton(R.string.close, null).show();
            return;
        }
        String[] labels = new String[items.size()];
        for (int index = 0; index < items.size(); index++) {
            NativeQueue.QueueItem item = items.get(index);
            labels[index] = getString(R.string.queue_item, item.name, item.album, item.state,
                item.error.isEmpty() ? "" : getString(R.string.queue_error, item.error));
        }
        new AlertDialog.Builder(this).setTitle(R.string.queue_title).setItems(labels, (dialog, which) -> {
            NativeQueue.QueueItem item = items.get(which);
            String[] actions = {getString("paused".equals(item.state) ? R.string.queue_resume : R.string.queue_pause),
                getString(R.string.queue_first), getString(R.string.queue_remove)};
            new AlertDialog.Builder(this).setTitle(item.name).setItems(actions, (actionDialog, action) -> {
                if (action == 0) queue.setPaused(item.id, !"paused".equals(item.state));
                else if (action == 1) queue.moveFirst(item.id);
                else queue.remove(item.id);
                showQueue();
            }).setNegativeButton(R.string.cancel, null).show();
        }).setPositiveButton(R.string.queue_retry, (dialog, which) -> queue.retryFailed())
            .setNegativeButton(R.string.close, null).show();
    }

    private void showSharedAlbumPicker() {
        browser.evaluateJavascript(
            "JSON.stringify(Array.from(document.querySelectorAll('.album-link')).map(a=>({t:a.querySelector('strong')?.textContent||a.textContent.trim(),u:a.getAttribute('href')})))",
            result -> {
                try {
                    Object decoded = new JSONTokener(result).nextValue();
                    JSONArray albums = new JSONArray(String.valueOf(decoded));
                    if (albums.length() == 0) {
                        Toast.makeText(this, R.string.no_album, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String[] names = new String[albums.length()];
                    for (int index = 0; index < albums.length(); index++) names[index] = albums.getJSONObject(index).getString("t");
                    new AlertDialog.Builder(this).setTitle(R.string.choose_album).setItems(names, (dialog, which) -> {
                        String path = albums.optJSONObject(which).optString("u", "/");
                        browser.loadUrl(server.buildUpon().path(path).build().toString());
                        Toast.makeText(this, R.string.web_upload_hint, Toast.LENGTH_LONG).show();
                    }).setNegativeButton(R.string.cancel, null).show();
                } catch (Exception error) {
                    Toast.makeText(this, R.string.album_picker_failed, Toast.LENGTH_LONG).show();
                }
            });
    }

    private LinearLayout makeOfflineView() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(48, 48, 48, 48);
        panel.setBackgroundColor(Color.rgb(248, 250, 249));
        panel.setVisibility(View.GONE);
        TextView title = new TextView(this);
        title.setText(R.string.offline_title);
        ViewCompat.setAccessibilityHeading(title, true);
        title.setTextSize(24);
        title.setTextColor(Color.rgb(23, 60, 52));
        title.setGravity(Gravity.CENTER);
        panel.addView(title);
        TextView message = new TextView(this);
        message.setText(R.string.offline_message);
        message.setTextSize(16);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, 20, 0, 24);
        panel.addView(message);
        Button retry = new Button(this);
        retry.setText(R.string.retry);
        retry.setAllCaps(false);
        retry.setOnClickListener(view -> browser.reload());
        panel.addView(retry);
        Button change = new Button(this);
        change.setText(R.string.change_server);
        change.setAllCaps(false);
        change.setOnClickListener(view -> editSettings());
        panel.addView(change);
        return panel;
    }

    private void showOffline() {
        browser.setVisibility(View.GONE);
        offline.setVisibility(View.VISIBLE);
    }

    private boolean sameServer(Uri target) {
        if (server == null || target.getHost() == null) return false;
        int leftPort = server.getPort() == -1 ? ("https".equals(server.getScheme()) ? 443 : 80) : server.getPort();
        int rightPort = target.getPort() == -1 ? ("https".equals(target.getScheme()) ? 443 : 80) : target.getPort();
        return server.getScheme().equalsIgnoreCase(target.getScheme())
            && server.getHost().equalsIgnoreCase(target.getHost()) && leftPort == rightPort;
    }

    private void openServer(String address) {
        Uri candidate = Uri.parse(address.trim());
        if (!("https".equalsIgnoreCase(candidate.getScheme()) || "http".equalsIgnoreCase(candidate.getScheme()))
            || candidate.getHost() == null || candidate.getUserInfo() != null
            || (candidate.getPath() != null && !candidate.getPath().isEmpty() && !candidate.getPath().equals("/"))
            || candidate.getQuery() != null || candidate.getFragment() != null) {
            Toast.makeText(this, R.string.invalid_server, Toast.LENGTH_LONG).show();
            editSettings();
            return;
        }
        if ("http".equalsIgnoreCase(candidate.getScheme()) && !HostPolicy.isPrivateHttpHost(candidate.getHost())) {
            Toast.makeText(this, R.string.http_local_only, Toast.LENGTH_LONG).show();
            editSettings();
            return;
        }
        server = candidate;
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(SERVER_KEY, candidate.toString()).apply();
        browser.loadUrl(candidate.toString());
    }

    private void migratePreferences() {
        String saved = getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(SERVER_KEY, "");
        if (!saved.isEmpty()) return;
        String old = getPreferences(MODE_PRIVATE).getString(SERVER_KEY, "");
        if (!old.isEmpty()) {
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putString(SERVER_KEY, old).apply();
        }
    }

    private void editSettings() {
        startActivityForResult(new Intent(this, SettingsActivity.class), EDIT_SETTINGS);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == CHOOSE_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        } else if (code == CAPTURE_PHOTO && fileCallback != null) {
            fileCallback.onReceiveValue(result == RESULT_OK ? new Uri[]{CAMERA_URI} : null);
            fileCallback = null;
        } else if (code == EDIT_SETTINGS) {
            String saved = getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(SERVER_KEY, "");
            if (!saved.isEmpty()) openServer(saved);
            else if (server == null) finish();
        }
    }

    @Override public void onBackPressed() {
        if (browser.canGoBack()) browser.goBack(); else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        browser.saveState(state);
        super.onSaveInstanceState(state);
    }
}
