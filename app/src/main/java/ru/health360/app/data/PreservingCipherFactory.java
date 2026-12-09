package ru.health360.app.data;

import androidx.annotation.NonNull;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import net.zetetic.database.sqlcipher.SQLiteOpenHelper;

/** Room adapter with explicit non-destructive corruption policy. */
public final class PreservingCipherFactory implements SupportSQLiteOpenHelper.Factory {
    private final byte[] password;

    public PreservingCipherFactory(byte[] password) {
        this.password = password.clone();
    }

    @NonNull
    @Override public SupportSQLiteOpenHelper create(@NonNull SupportSQLiteOpenHelper.Configuration config) {
        final SupportSQLiteOpenHelper.Callback callback = config.callback;
        final SQLiteOpenHelper engine = new SQLiteOpenHelper(
            config.context, config.name, password.clone(), null, callback.version, 0,
            (db, failure) -> { throw new IllegalStateException("Encrypted diary damaged; preserving file", failure); },
            null, false) {
            @Override public void onConfigure(SQLiteDatabase db) { callback.onConfigure(db); }
            @Override public void onCreate(SQLiteDatabase db) { callback.onCreate(db); }
            @Override public void onUpgrade(SQLiteDatabase db, int from, int to) { callback.onUpgrade(db, from, to); }
            @Override public void onDowngrade(SQLiteDatabase db, int from, int to) { callback.onDowngrade(db, from, to); }
            @Override public void onOpen(SQLiteDatabase db) { callback.onOpen(db); }
        };
        return new SupportSQLiteOpenHelper() {
            @Override public String getDatabaseName() { return engine.getDatabaseName(); }
            @Override public void setWriteAheadLoggingEnabled(boolean enabled) { engine.setWriteAheadLoggingEnabled(enabled); }
            @Override public SupportSQLiteDatabase getWritableDatabase() { return engine.getWritableDatabase(); }
            @Override public SupportSQLiteDatabase getReadableDatabase() { return engine.getReadableDatabase(); }
            @Override public void close() { engine.close(); }
        };
    }
}
