package at.fotoupload.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.BaseAdapter;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Lightweight native gallery for quick, smooth browsing without a WebView. */
public class GalleryActivity extends Activity {
    private String server;
    private String cookie;
    private final ArrayList<Photo> photos = new ArrayList<>();
    private GridView grid;
    private ProgressBar progress;
    private TextView message;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.native_gallery_title);
        getWindow().setStatusBarColor(Color.rgb(23, 60, 52));
        server = getIntent().getStringExtra("server");
        cookie = getIntent().getStringExtra("cookie");

        android.widget.FrameLayout page = new android.widget.FrameLayout(this);
        page.setBackgroundColor(Color.rgb(248, 250, 249));
        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(124));
        grid.setHorizontalSpacing(dp(4));
        grid.setVerticalSpacing(dp(4));
        grid.setPadding(dp(8), dp(8), dp(8), dp(8));
        grid.setClipToPadding(false);
        page.addView(grid, new android.widget.FrameLayout.LayoutParams(-1, -1));
        progress = new ProgressBar(this);
        android.widget.FrameLayout.LayoutParams spinner = new android.widget.FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER);
        page.addView(progress, spinner);
        message = new TextView(this);
        message.setText(R.string.native_gallery_loading);
        message.setTextSize(16);
        message.setGravity(Gravity.CENTER);
        android.widget.FrameLayout.LayoutParams messageParams = new android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        messageParams.setMargins(dp(24), dp(80), dp(24), 0);
        page.addView(message, messageParams);
        setContentView(page);
        loadList();
    }

    private void loadList() {
        new Thread(() -> {
            try {
                HttpURLConnection connection = open(server + "/gallery/list");
                if (connection.getResponseCode() != 200) throw new IllegalStateException("HTTP " + connection.getResponseCode());
                String body;
                try (InputStream input = connection.getInputStream()) {
                    java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[32 * 1024];
                    int count;
                    while ((count = input.read(buffer)) != -1 && output.size() + count <= 2 * 1024 * 1024) {
                        output.write(buffer, 0, count);
                    }
                    body = output.toString(java.nio.charset.StandardCharsets.UTF_8.name());
                }
                JSONArray items = new JSONObject(body).getJSONArray("items");
                for (int index = 0; index < items.length(); index++) {
                    JSONObject item = items.getJSONObject(index);
                    if (!"image".equals(item.optString("k"))) continue;
                    photos.add(new Photo(absolute(item.getString("thumb")), absolute(item.getString("url")),
                        item.optString("n", "")));
                }
                runOnUiThread(() -> {
                    progress.setVisibility(android.view.View.GONE);
                    message.setVisibility(photos.isEmpty() ? android.view.View.VISIBLE : android.view.View.GONE);
                    if (photos.isEmpty()) message.setText(R.string.native_gallery_empty);
                    grid.setAdapter(new PhotoAdapter());
                    grid.setOnItemClickListener((parent, view, position, id) -> showPhoto(photos.get(position)));
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    progress.setVisibility(android.view.View.GONE);
                    message.setText(cookie == null || cookie.isEmpty()
                        ? R.string.native_gallery_empty : R.string.native_gallery_error);
                });
            }
        }).start();
    }

    private void showPhoto(Photo photo) {
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setMinimumHeight(dp(280));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(photo.author.isEmpty() ? null : photo.author)
            .setView(image).setPositiveButton(R.string.close, null).create();
        dialog.show();
        loadBitmap(photo.original, bitmap -> image.setImageBitmap(bitmap));
    }

    private class PhotoAdapter extends BaseAdapter {
        @Override public int getCount() { return photos.size(); }
        @Override public Photo getItem(int position) { return photos.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public android.view.View getView(int position, android.view.View recycled, ViewGroup parent) {
            ImageView image = recycled instanceof ImageView ? (ImageView) recycled : new ImageView(GalleryActivity.this);
            image.setLayoutParams(new GridView.LayoutParams(-1, dp(124)));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundColor(Color.rgb(225, 232, 229));
            image.setImageDrawable(null);
            image.setTag(getItem(position).thumbnail);
            loadBitmap(getItem(position).thumbnail, bitmap -> {
                if (getItem(position).thumbnail.equals(image.getTag())) image.setImageBitmap(bitmap);
            });
            return image;
        }
    }

    private interface BitmapReceiver { void accept(Bitmap bitmap); }
    private void loadBitmap(String address, BitmapReceiver receiver) {
        new Thread(() -> {
            try {
                HttpURLConnection connection = open(address);
                if (connection.getResponseCode() != 200) return;
                Bitmap bitmap;
                try (InputStream input = connection.getInputStream()) { bitmap = BitmapFactory.decodeStream(input); }
                if (bitmap != null) runOnUiThread(() -> receiver.accept(bitmap));
            } catch (Exception ignored) { }
        }).start();
    }

    private HttpURLConnection open(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(30_000);
        if (cookie != null && !cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
        return connection;
    }

    private String absolute(String path) { return path.startsWith("http") ? path : server + path; }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private record Photo(String thumbnail, String original, String author) { }
}
