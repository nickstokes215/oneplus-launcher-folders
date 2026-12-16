package ru.nickstokes215.folders1plus;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Отдаёт JSON конфига и файлы иконок лаунчеру.
 * Лаунчер и модуль — разные пользователи системы.
 */
public class ConfigProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String json = ConfigStore.DEFAULT_JSON;
        if (getContext() != null) {
            json = getContext().getSharedPreferences(ConfigStore.PREFS, 0)
                    .getString(ConfigStore.KEY, ConfigStore.DEFAULT_JSON);
        }
        MatrixCursor cursor = new MatrixCursor(new String[]{"json"});
        cursor.addRow(new Object[]{json});
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (getContext() == null || uri == null) {
            throw new FileNotFoundException("no context");
        }
        String name = uri.getLastPathSegment();
        File file = IconFiles.file(getContext(), name);
        if (file == null || !file.isFile()) {
            throw new FileNotFoundException(name == null ? "" : name);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        if (uri != null && uri.getPath() != null && uri.getPath().indexOf("/icon/") >= 0) {
            return "image/png";
        }
        return "vnd.android.cursor.item/vnd.kostya.drawerfolders";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
