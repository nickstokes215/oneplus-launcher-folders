package ru.nickstokes215.folders1plus;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** PNG/WebP лежат в files/icons и отдаются лаунчеру через ContentProvider. */
public final class IconFiles {

    private IconFiles() {
    }

    public static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "icons");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    public static boolean safeName(String name) {
        if (name == null || name.length() == 0 || name.length() > 80) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return name.indexOf("..") < 0;
    }

    public static File file(Context ctx, String name) {
        if (!safeName(name)) {
            return null;
        }
        return new File(dir(ctx), name);
    }

    /** Копирует картинку и ужимает длинную сторону до 256 px. Большой файл сначала режется шагом 2^n. */
    public static String saveStream(Context ctx, String name, InputStream in) throws Exception {
        if (!safeName(name)) {
            throw new IllegalArgumentException(name);
        }
        Bitmap raw = decodeCapped(readAll(in), 256);
        if (raw == null) {
            throw new IllegalArgumentException("decode");
        }
        Bitmap scaled = raw;
        int max = Math.max(raw.getWidth(), raw.getHeight());
        if (max > 256) {
            float k = 256f / max;
            scaled = Bitmap.createScaledBitmap(raw,
                    Math.max(1, Math.round(raw.getWidth() * k)),
                    Math.max(1, Math.round(raw.getHeight() * k)),
                    true);
        }
        File out = new File(dir(ctx), name);
        FileOutputStream fos = new FileOutputStream(out);
        try {
            scaled.compress(Bitmap.CompressFormat.PNG, 100, fos);
        } finally {
            fos.close();
        }
        return name;
    }

    public static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (n == 0) {
                continue;
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /**
     * Сначала читает только размер, потом декодирует с inSampleSize.
     * Так картинка на тысячи пикселей не занимает лишнюю память.
     */
    public static Bitmap decodeCapped(byte[] data, int cap) {
        if (data == null || data.length == 0) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        int max = Math.max(bounds.outWidth, bounds.outHeight);
        if (max <= 0) {
            return BitmapFactory.decodeByteArray(data, 0, data.length);
        }
        int limit = cap < 32 ? 32 : cap;
        int sample = 1;
        while (sample < 32 && max / (sample * 2) >= limit) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
    }

    public static String saveUri(Context ctx, String name, Uri uri) throws Exception {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new IllegalArgumentException("empty");
        }
        try {
            return saveStream(ctx, name, in);
        } finally {
            in.close();
        }
    }
}
