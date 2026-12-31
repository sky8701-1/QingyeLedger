package io.leaf.bills;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.File;
import java.io.IOException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Only the serial worker opens the database and uses the Android Keystore. */
final class SamplerStore {
    static final int LIMIT = 1000;
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final Handler UI = new Handler(Looper.getMainLooper());
    private static final String ALIAS = "leaf-samples-v1";
    private static SamplerStore instance;
    private final Context app;
    private final SharedPreferences prefs;
    private SQLiteDatabase db;
    private SecretKey key;
    private volatile int generation;
    private volatile boolean enabled;
    Runnable observer;

    static SamplerStore get(Context context) {
        if (instance == null) instance = new SamplerStore(context.getApplicationContext());
        return instance;
    }

    private SamplerStore(Context app) {
        this.app = app;
        prefs = app.getSharedPreferences("sampling", Context.MODE_PRIVATE);
        enabled = prefs.getBoolean("enabled", false);
        // Version 1.0 had no recovery boundary. Never import its notification history.
        if (enabled && !prefs.contains("since"))
            prefs.edit().putLong("since", System.currentTimeMillis()).apply();
    }

    boolean enabled() { return enabled; }
    long since() { return enabled ? prefs.getLong("since", 0) : 0; }
    boolean failed() { return prefs.getBoolean("failed", false); }
    boolean allowed() {
        return app.getSystemService(NotificationManager.class)
            .isNotificationListenerAccessGranted(new ComponentName(app, SamplerListener.class));
    }

    void checkPermission() {
        if (enabled && !allowed()) setEnabled(false);
    }

    void changed() { if (observer != null) observer.run(); }

    void setEnabled(boolean active) {
        if (active && !allowed()) return;
        generation++;
        enabled = active;
        SharedPreferences.Editor edit = prefs.edit().putBoolean("enabled", active).remove("failed");
        if (active) edit.putLong("since", System.currentTimeMillis());
        else edit.remove("since");
        edit.apply();
        if (active) SamplerHealth.check(app);
        else SamplerHealth.stopped(app);
        changed();
    }

    void failed(int token) {
        if (generation != token) return;
        generation++;
        enabled = false;
        prefs.edit().putBoolean("enabled", false).remove("since").putBoolean("failed", true).apply();
        SamplerHealth.stopped(app);
        changed();
    }

    interface ReadNotification { Sample read(); }
    void enqueue(String key, long posted, boolean manual, ReadNotification source) {
        if (!enabled) return;
        int token = generation;
        Recovery.LiveCount session = SamplerForeground.session();
        IO.execute(() -> {
            if (generation != token) return;
            try {
                String identity = manual ? null : Recovery.token(key, posted);
                if (identity != null && seen(identity)) return;
                Sample sample = source.read();
                if (generation != token) return;
                insert(sample, identity);
                long committed = System.currentTimeMillis();
                UI.post(() -> {
                    if (generation != token) return;
                    if (!manual) {
                        if (sample.posted > since() && sample.posted <= sample.received)
                            prefs.edit().putLong("since", sample.posted).apply();
                        SamplerHealth.record(app, sample.event, committed);
                        SamplerForeground.saved(session, sample.event, committed);
                    }
                    changed();
                });
            } catch (Exception e) {
                UI.post(() -> failed(token));
            }
        });
    }

    private SQLiteDatabase database() {
        if (db == null) {
            File file = new File(app.getNoBackupFilesDir(), "samples.db");
            SQLiteDatabase current = SQLiteDatabase.openOrCreateDatabase(file, null);
            try {
                current.execSQL("CREATE TABLE IF NOT EXISTS samples (" +
                    "seq INTEGER PRIMARY KEY AUTOINCREMENT, iv BLOB NOT NULL, payload BLOB NOT NULL)");
                current.execSQL("CREATE TABLE IF NOT EXISTS seen (token TEXT PRIMARY KEY NOT NULL)");
                db = current;
            } catch (RuntimeException ex) {
                current.close();
                throw ex;
            }
        }
        return db;
    }

    private KeyStore keystore() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        return keys;
    }

    private SecretKey key() throws Exception {
        if (key != null) return key;
        KeyStore keys = keystore();
        if (keys.containsAlias(ALIAS)) {
            key = (SecretKey) keys.getKey(ALIAS, null);
        } else {
            try (Cursor rows = database().rawQuery("SELECT 1 FROM samples LIMIT 1", null)) {
                if (rows.moveToFirst()) throw new IOException("缺少本机密钥");
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key = generator.generateKey();
        }
        return key;
    }

    private boolean seen(String token) {
        try (Cursor rows = database().rawQuery("SELECT 1 FROM seen WHERE token=?", new String[]{token})) {
            return rows.moveToFirst();
        }
    }

    private void insert(Sample sample, String identity) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        ContentValues values = new ContentValues();
        values.put("iv", cipher.getIV());
        values.put("payload", cipher.doFinal(sample.encode()));
        SQLiteDatabase writable = database();
        writable.beginTransaction();
        try {
            writable.insertOrThrow("samples", null, values);
            // Keep a bounded set of delivery identities across process death and single deletes.
            // Manual snapshots intentionally do not change automatic collection history.
            if (identity != null) {
                writable.execSQL("INSERT INTO seen(token) VALUES(?)", new Object[]{identity});
                writable.execSQL("DELETE FROM seen WHERE rowid <= (SELECT rowid FROM seen " +
                    "ORDER BY rowid DESC LIMIT 1 OFFSET " + LIMIT + ")");
            }
            writable.execSQL("DELETE FROM samples WHERE seq <= (SELECT seq FROM samples " +
                "ORDER BY seq DESC LIMIT 1 OFFSET " + LIMIT + ")");
            writable.setTransactionSuccessful();
        } finally {
            writable.endTransaction();
        }
    }

    // Reuse immutable rows already visible in this Activity. No plaintext cache in the service.
    List<Sample> load(List<Sample> visible) throws Exception {
        Map<Long, Sample> known = new HashMap<>();
        for (Sample sample : visible) known.put(sample.row, sample);
        List<Sample> result = new ArrayList<>();
        // AUTOINCREMENT keeps new ids above the last complete view, even after deletion.
        String last = Long.toString(visible.isEmpty() ? 0 : visible.get(0).row);
        String sql = "SELECT seq,CASE WHEN seq>? THEN iv END,CASE WHEN seq>? THEN payload END " +
            "FROM samples ORDER BY seq DESC";
        try (Cursor rows = database().rawQuery(sql, new String[]{last, last})) {
            while (rows.moveToNext()) {
                long row = rows.getLong(0);
                Sample item = known.get(row);
                if (item == null) {
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, rows.getBlob(1)));
                    item = Sample.decode(cipher.doFinal(rows.getBlob(2)));
                    item.row = row;
                }
                result.add(item);
            }
        }
        return result;
    }

    void erase(Sample one) {
        if (one == null) {
            setEnabled(false);
            SamplerHealth.record(app, "received", 0);
            SamplerHealth.record(app, "posted", 0);
            SamplerHealth.record(app, "recovered", 0);
        }
        int token = generation;
        IO.execute(() -> {
            try {
                if (one == null) {
                    database().delete("samples", null, null);
                    database().delete("seen", null, null);
                    key = null;
                    keystore().deleteEntry(ALIAS);
                } else {
                    database().delete("samples", "seq=?", new String[]{Long.toString(one.row)});
                }
                UI.post(this::changed);
            } catch (Exception e) {
                UI.post(() -> failed(token));
            }
        });
    }
}
