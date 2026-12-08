package at.fotoupload.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.ScrollView;
import androidx.core.view.ViewCompat;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import org.json.JSONObject;

public class SettingsActivity extends Activity {
    private EditText address;
    private EditText profileName;
    private Spinner history;
    private EditText statusToken;
    private CheckBox wifiVideos;
    private CheckBox wifiUploads;
    private CheckBox chargingUploads;
    private final ArrayList<String> profileUrls = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(23, 60, 52));
        getWindow().setNavigationBarColor(Color.rgb(23, 60, 52));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(20), dp(24), dp(24));
        page.setBackgroundColor(Color.rgb(248, 250, 249));
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(24), dp(20) + insets.getSystemWindowInsetTop(), dp(24),
                dp(24) + insets.getSystemWindowInsetBottom());
            return insets;
        });

        TextView title = text(getString(R.string.settings_title), 26, Color.rgb(23, 60, 52));
        ViewCompat.setAccessibilityHeading(title, true);
        title.setPadding(0, 0, 0, dp(24));
        page.addView(title);

        TextView label = text(getString(R.string.server_address), 17, Color.rgb(30, 45, 41));
        page.addView(label);

        profileName = new EditText(this);
        profileName.setSingleLine(true);
        profileName.setHint(R.string.profile_hint);
        page.addView(profileName, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        address = new EditText(this);
        address.setSingleLine(true);
        address.setHint(R.string.address_hint);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
            .getString(MainActivity.SERVER_KEY, ""));
        address.setSelectAllOnFocus(false);
        page.addView(address, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView help = text(getString(R.string.settings_help),
            15, Color.rgb(80, 94, 90));
        help.setPadding(0, dp(12), 0, dp(24));
        page.addView(help);

        statusToken = new EditText(this);
        statusToken.setSingleLine(true);
        statusToken.setHint(R.string.status_token_hint);
        statusToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        try {
            String encrypted = getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getString("status_token", "");
            statusToken.setText(encrypted.isEmpty() ? "" : CredentialCipher.decrypt(encrypted));
        } catch (Exception ignored) {
            statusToken.setText("");
        }
        page.addView(statusToken);

        wifiVideos = option(R.string.wifi_videos, "videos_wifi_only");
        wifiUploads = option(R.string.wifi_uploads, "uploads_wifi_only");
        chargingUploads = option(R.string.charging_uploads, "uploads_charging_only");
        page.addView(wifiVideos); page.addView(wifiUploads); page.addView(chargingUploads);

        history = new Spinner(this);
        refreshHistory();
        history.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                if (position > 0 && position - 1 < profileUrls.size()) {
                    String selected = profileUrls.get(position - 1);
                    address.setText(selected);
                    profileName.setText(getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                        .getString("profile:" + selected, ""));
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        page.addView(history, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        Button scan = new Button(this);
        scan.setText(R.string.scan_qr);
        scan.setAllCaps(false);
        scan.setOnClickListener(view -> scanServer());
        page.addView(scan, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        Button save = new Button(this);
        save.setText(R.string.save_open);
        save.setAllCaps(false);
        save.setTextSize(17);
        save.setOnClickListener(view -> save());
        page.addView(save, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        Button test = new Button(this);
        test.setText(R.string.test_connection);
        test.setAllCaps(false);
        test.setOnClickListener(view -> testConnection(test));
        LinearLayout.LayoutParams testParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        testParams.topMargin = dp(10);
        page.addView(test, testParams);

        Button remove = new Button(this);
        remove.setText(R.string.remove_profile);
        remove.setAllCaps(false);
        remove.setOnClickListener(view -> removeProfile());
        page.addView(remove, testParams);

        Button cancel = new Button(this);
        cancel.setText(R.string.cancel);
        cancel.setAllCaps(false);
        cancel.setOnClickListener(view -> finish());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        cancelParams.topMargin = dp(10);
        page.addView(cancel, cancelParams);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private CheckBox option(int label, String key) {
        CheckBox value = new CheckBox(this);
        value.setText(label);
        value.setChecked(getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
            .getBoolean(key, false));
        value.setPadding(0, dp(4), 0, dp(4));
        return value;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void save() {
        String value = address.getText().toString().trim();
        Uri uri = validAddress(value);
        if (uri == null) return;
        if ("http".equalsIgnoreCase(uri.getScheme())) {
            if (!HostPolicy.isPrivateHttpHost(uri.getHost())) {
                new AlertDialog.Builder(this).setTitle(R.string.https_required)
                    .setMessage(R.string.https_required_message)
                    .setPositiveButton(R.string.understood, null).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle(R.string.insecure_connection)
                .setMessage(R.string.insecure_message)
                .setPositiveButton(R.string.lan_only, (dialog, which) -> saveUri(uri))
                .setNegativeButton(R.string.cancel, null).show();
            return;
        }
        saveUri(uri);
    }

    private void saveUri(Uri uri) {
        String encryptedToken;
        try {
            String token = statusToken.getText().toString().trim();
            encryptedToken = token.isEmpty() ? "" : CredentialCipher.encrypt(token);
        } catch (Exception error) {
            Toast.makeText(this, R.string.queue_save_failed, Toast.LENGTH_LONG).show();
            return;
        }
        getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE).edit()
            .putString(MainActivity.SERVER_KEY, uri.toString())
            .putString("profile:" + uri, profileName.getText().toString().trim())
            .putString("status_token", encryptedToken)
            .putBoolean("videos_wifi_only", wifiVideos.isChecked())
            .putBoolean("uploads_wifi_only", wifiUploads.isChecked())
            .putBoolean("uploads_charging_only", chargingUploads.isChecked()).apply();
        Set<String> servers = new LinkedHashSet<>(getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
            .getStringSet("servers", new LinkedHashSet<>()));
        servers.add(uri.toString());
        getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE).edit()
            .putStringSet("servers", servers).apply();
        Toast.makeText(this, R.string.server_saved, Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void refreshHistory() {
        ArrayList<String> servers = new ArrayList<>();
        servers.add(getString(R.string.choose_previous));
        String current = getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
            .getString(MainActivity.SERVER_KEY, "");
        Set<String> known = new LinkedHashSet<>(getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
            .getStringSet("servers", new LinkedHashSet<>()));
        if (!current.isEmpty()) known.add(current);
        profileUrls.clear();
        profileUrls.addAll(known);
        for (String url : profileUrls) {
            String name = getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getString("profile:" + url, "");
            servers.add(name.isEmpty() ? url : name + " · " + url);
        }
        history.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, servers));
    }

    private void scanServer() {
        GmsBarcodeScannerOptions options = new GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build();
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener(barcode -> {
                Uri scanned = Uri.parse(barcode.getRawValue() == null ? "" : barcode.getRawValue());
                if (!("https".equalsIgnoreCase(scanned.getScheme()) || "http".equalsIgnoreCase(scanned.getScheme()))
                    || scanned.getHost() == null || scanned.getUserInfo() != null) {
                    Toast.makeText(this, R.string.invalid_qr, Toast.LENGTH_LONG).show();
                    return;
                }
                Uri base = new Uri.Builder().scheme(scanned.getScheme()).encodedAuthority(scanned.getEncodedAuthority()).build();
                address.setText(base.toString());
                Toast.makeText(this, R.string.qr_applied, Toast.LENGTH_SHORT).show();
            })
            .addOnFailureListener(error -> Toast.makeText(this, R.string.qr_failed, Toast.LENGTH_LONG).show());
    }

    private void removeProfile() {
        String value = address.getText().toString().trim();
        Set<String> servers = new LinkedHashSet<>(getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
            .getStringSet("servers", new LinkedHashSet<>()));
        if (!servers.remove(value)) {
            Toast.makeText(this, R.string.profile_not_saved, Toast.LENGTH_SHORT).show();
            return;
        }
        getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE).edit()
            .putStringSet("servers", servers).remove("profile:" + value).apply();
        profileName.setText("");
        refreshHistory();
        Toast.makeText(this, R.string.profile_removed, Toast.LENGTH_SHORT).show();
    }

    private Uri validAddress(String value) {
        Uri uri = Uri.parse(value);
        boolean validScheme = "https".equalsIgnoreCase(uri.getScheme())
            || "http".equalsIgnoreCase(uri.getScheme());
        boolean rootOnly = uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath());
        if (!validScheme || uri.getHost() == null || uri.getUserInfo() != null || !rootOnly
            || uri.getQuery() != null || uri.getFragment() != null) {
            address.setError(getString(R.string.invalid_address_example));
            address.requestFocus();
            return null;
        }
        return uri;
    }

    private void testConnection(Button button) {
        Uri uri = validAddress(address.getText().toString().trim());
        if (uri == null) return;
        button.setEnabled(false);
        button.setText(R.string.checking);
        new Thread(() -> {
            boolean okay = false;
            String details = getString(R.string.server_unreachable);
            HttpURLConnection connection = null;
            try {
                URL health = new URL(uri.toString().replaceAll("/$", "") + "/health");
                connection = (HttpURLConnection) health.openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setInstanceFollowRedirects(false);
                String token = statusToken.getText().toString().trim();
                if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
                okay = connection.getResponseCode() == 200;
                if (okay) {
                    StringBuilder body = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                        String line;
                        while ((line = reader.readLine()) != null && body.length() < 32768) body.append(line);
                    }
                    JSONObject status = new JSONObject(body.toString());
                    String version = status.optString("version", getString(R.string.unknown));
                    details = getString(R.string.connection_details, version,
                        getString("https".equalsIgnoreCase(uri.getScheme()) ? R.string.https_protected : R.string.http_lan));
                    if (status.has("storage")) {
                        long free = status.getJSONObject("storage").optLong("free", 0);
                        JSONObject cloud = status.optJSONObject("cloud");
                        long backup = cloud == null ? 0 : cloud.optLong("success", 0);
                        details += "\n" + getString(R.string.server_status_details,
                            free / (1024d * 1024d * 1024d), backup > 0
                                ? java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(backup * 1000))
                                : getString(R.string.no_backup));
                    }
                }
            } catch (Exception error) {
                okay = false;
                details = getString(R.string.server_unreachable_detail);
            } finally {
                if (connection != null) connection.disconnect();
            }
            boolean result = okay;
            String resultDetails = details;
            runOnUiThread(() -> {
                button.setEnabled(true);
                button.setText(R.string.test_connection);
                new AlertDialog.Builder(this)
                    .setTitle(result ? R.string.connection_success : R.string.connection_failed)
                    .setMessage(resultDetails)
                    .setPositiveButton(R.string.ok, null).show();
            });
        }).start();
    }
}
