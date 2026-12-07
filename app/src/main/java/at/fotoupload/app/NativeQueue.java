package at.fotoupload.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.provider.OpenableColumns;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class NativeQueue extends SQLiteOpenHelper {
    static final String WORK = "foto-upload-native-queue";
    private final Context context;

    static final class StagedFile {
        final File file;
        final String name;
        final String mime;
        StagedFile(File file, String name, String mime) {
            this.file = file; this.name = name; this.mime = mime;
        }
    }

    NativeQueue(Context context) {
        super(context, "native_uploads.db", null, 1);
        this.context = context.getApplicationContext();
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE uploads(id INTEGER PRIMARY KEY,server TEXT NOT NULL,album TEXT NOT NULL," +
            "secret TEXT NOT NULL,guest TEXT NOT NULL,path TEXT NOT NULL,name TEXT NOT NULL,mime TEXT NOT NULL," +
            "state TEXT NOT NULL DEFAULT 'queued',created INTEGER NOT NULL,error TEXT NOT NULL DEFAULT '')");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    List<StagedFile> stage(Uri[] uris) throws Exception {
        File directory = new File(context.getFilesDir(), "native-queue");
        if (!directory.exists() && !directory.mkdirs()) throw new java.io.IOException("queue directory");
        List<StagedFile> result = new ArrayList<>();
        ContentResolver resolver = context.getContentResolver();
        for (Uri uri : uris) {
            String name = "upload-" + result.size();
            try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String supplied = cursor.getString(0);
                    if (supplied != null && !supplied.isBlank()) name = supplied;
                }
            }
            name = name.replaceAll("[\\r\\n\\\\/]", "_");
            String mime = resolver.getType(uri);
            if (mime == null || !(mime.startsWith("image/") || mime.startsWith("video/"))) {
                mime = "application/octet-stream";
            }
            File target = new File(directory, UUID.randomUUID().toString());
            try (InputStream input = resolver.openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(target)) {
                if (input == null) throw new java.io.IOException("content unavailable");
                byte[] buffer = new byte[128 * 1024];
                int count;
                long total = 0;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > 2L * 1024 * 1024 * 1024) throw new java.io.IOException("file too large");
                    output.write(buffer, 0, count);
                }
            } catch (Exception error) {
                target.delete();
                throw error;
            }
            result.add(new StagedFile(target, name, mime));
        }
        return result;
    }

    void enqueue(String server, String album, String password, String guest, List<StagedFile> files)
            throws Exception {
        String secret = CredentialCipher.encrypt(password);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (StagedFile file : files) {
                ContentValues values = new ContentValues();
                values.put("server", server); values.put("album", album); values.put("secret", secret);
                values.put("guest", guest); values.put("path", file.file.getAbsolutePath());
                values.put("name", file.name); values.put("mime", file.mime);
                values.put("created", System.currentTimeMillis());
                db.insertOrThrow("uploads", null, values);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        schedule(context);
    }

    int count(String state) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT COUNT(*) FROM uploads WHERE state=?", new String[]{state})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    void retryFailed() {
        getWritableDatabase().execSQL("UPDATE uploads SET state='queued',error='' WHERE state='failed'");
        schedule(context);
    }

    void recoverInterrupted() {
        getWritableDatabase().execSQL("UPDATE uploads SET state='queued',error='' WHERE state='uploading'");
    }

    static void schedule(Context context) {
        Constraints constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(UploadWorker.class)
            .setConstraints(constraints).build();
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, work);
    }
}
