package at.fotoupload.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.pm.ServiceInfo;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import androidx.annotation.NonNull;
import androidx.work.ForegroundInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class UploadWorker extends Worker {
    private static final String CHANNEL = "native_upload_queue";
    private static final int NOTICE = 7410;

    public UploadWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull @Override public Result doWork() {
        createChannel();
        setForegroundAsync(foreground(getApplicationContext().getString(R.string.queue_upload_running)));
        NativeQueue queue = new NativeQueue(getApplicationContext());
        queue.recoverInterrupted();
        int completed = 0;
        while (!isStopped()) {
            Row row = next(queue);
            if (row == null) break;
            if (row.mime.startsWith("video/") && getApplicationContext()
                .getSharedPreferences(MainActivity.PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean("videos_wifi_only", false)
                && getApplicationContext().getSystemService(android.net.ConnectivityManager.class)
                    .isActiveNetworkMetered()) {
                setState(queue, row.id, "queued", getApplicationContext().getString(R.string.queue_waiting_wifi));
                return Result.retry();
            }
            setState(queue, row.id, "uploading", "");
            try {
                String cookie = authenticate(row);
                upload(row, cookie);
                queue.getWritableDatabase().delete("uploads", "id=?", new String[]{Long.toString(row.id)});
                if (queue.references(row.path) == 0) new File(row.path).delete();
                completed++;
                setForegroundAsync(foreground(getApplicationContext().getString(
                    R.string.queue_upload_progress, completed)));
            } catch (AuthenticationException error) {
                setState(queue, row.id, "failed", getApplicationContext().getString(R.string.queue_wrong_password));
            } catch (PermanentException error) {
                setState(queue, row.id, "failed", error.getMessage());
            } catch (Exception error) {
                setState(queue, row.id, "queued", getApplicationContext().getString(R.string.queue_waiting_network));
                return Result.retry();
            }
        }
        notifyFinished(completed, queue.count("failed"));
        return Result.success();
    }

    private Row next(NativeQueue queue) {
        try (Cursor cursor = queue.getReadableDatabase().rawQuery(
            "SELECT id,server,album,secret,guest,path,name,mime FROM uploads WHERE state='queued' " +
                "ORDER BY priority DESC,id LIMIT 1",
            null)) {
            if (!cursor.moveToFirst()) return null;
            return new Row(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3),
                cursor.getString(4), cursor.getString(5), cursor.getString(6), cursor.getString(7));
        }
    }

    private void setState(NativeQueue queue, long id, String state, String error) {
        ContentValues values = new ContentValues();
        values.put("state", state); values.put("error", error == null ? "" : error);
        queue.getWritableDatabase().update("uploads", values, "id=?", new String[]{Long.toString(id)});
    }

    private String authenticate(Row row) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(row.server + "/enter").openConnection();
        connection.setConnectTimeout(15_000); connection.setReadTimeout(20_000);
        connection.setRequestMethod("POST"); connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");
        String password = CredentialCipher.decrypt(row.secret);
        String body = "{\"event\":\"" + json(row.album) + "\",\"password\":\"" + json(password) + "\"}";
        try (OutputStream output = connection.getOutputStream()) {
            output.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int status = connection.getResponseCode();
        if (status == 401 || status == 403 || status == 429) throw new AuthenticationException();
        if (status < 200 || status >= 300) {
            if (status >= 500) throw new java.io.IOException("server");
            throw new PermanentException("HTTP " + status);
        }
        String cookie = connection.getHeaderField("Set-Cookie");
        connection.disconnect();
        if (cookie == null || cookie.isBlank()) throw new AuthenticationException();
        return cookie.split(";", 2)[0];
    }

    private void upload(Row row, String cookie) throws Exception {
        String boundary = "FotoUpload-" + Long.toHexString(System.nanoTime());
        String target = row.server + "/upload?event=" + URLEncoder.encode(row.album, "UTF-8");
        HttpURLConnection connection = (HttpURLConnection) new URL(target).openConnection();
        connection.setConnectTimeout(20_000); connection.setReadTimeout(120_000);
        connection.setRequestMethod("POST"); connection.setDoOutput(true);
        connection.setChunkedStreamingMode(128 * 1024);
        connection.setRequestProperty("Cookie", cookie);
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        File file = new File(row.path);
        if (!file.isFile()) throw new PermanentException(getApplicationContext().getString(R.string.queue_file_missing));
        try (OutputStream raw = new BufferedOutputStream(connection.getOutputStream())) {
            field(raw, boundary, "name", row.guest);
            write(raw, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" +
                row.name.replace("\"", "_") + "\"\r\nContent-Type: " + row.mime + "\r\n\r\n");
            try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
                byte[] buffer = new byte[128 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) raw.write(buffer, 0, count);
            }
            write(raw, "\r\n--" + boundary + "--\r\n");
        }
        int status = connection.getResponseCode();
        connection.disconnect();
        if (status == 401 || status == 403) throw new AuthenticationException();
        if (status >= 500 || status == 408) throw new java.io.IOException("server");
        if (status < 200 || status >= 300) throw new PermanentException("HTTP " + status);
    }

    private static void field(OutputStream output, String boundary, String name, String value) throws Exception {
        write(output, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n");
    }
    private static void write(OutputStream output, String value) throws Exception {
        output.write(value.getBytes(StandardCharsets.UTF_8));
    }
    private static String json(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
    }

    private void createChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL,
            getApplicationContext().getString(R.string.queue_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getApplicationContext().getString(R.string.queue_channel_description));
        getApplicationContext().getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private ForegroundInfo foreground(String text) {
        Intent open = new Intent(getApplicationContext(), MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(getApplicationContext(), 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(getApplicationContext(), CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle(
                getApplicationContext().getString(R.string.queue_notification_title))
            .setContentText(text).setContentIntent(pending).setOngoing(true).build();
        return new ForegroundInfo(NOTICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    private void notifyFinished(int completed, int failed) {
        String text = getApplicationContext().getResources().getQuantityString(
            R.plurals.queue_complete, completed, completed);
        if (failed > 0) text += " " + getApplicationContext().getResources().getQuantityString(
            R.plurals.queue_failed, failed, failed);
        Notification notification = new Notification.Builder(getApplicationContext(), CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(getApplicationContext().getString(R.string.queue_finished_title))
            .setContentText(text).setAutoCancel(true).build();
        getApplicationContext().getSystemService(NotificationManager.class).notify(NOTICE + 1, notification);
    }

    private record Row(long id, String server, String album, String secret, String guest,
                       String path, String name, String mime) { }
    private static class AuthenticationException extends Exception { }
    private static class PermanentException extends Exception {
        PermanentException(String message) { super(message); }
    }
}
