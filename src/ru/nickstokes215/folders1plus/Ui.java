package ru.nickstokes215.folders1plus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Тёмная тема экранов модуля. Без XML, чтобы собрать apk без лишних ресурсов. */
public final class Ui {

    /** Почти чёрный фон, как тёмная тема OxygenOS. */
    public static final int BG = 0xFF000000;
    public static final int CARD = 0xFF1C1C1E;
    public static final int TEXT = 0xFFF2F2F7;
    public static final int MUTED = 0xFF8E8E93;
    /** Красный акцент OnePlus. */
    public static final int ACCENT = 0xFFEB0028;
    public static final int ACCENT_SOFT = 0xFF3A1218;
    public static final int LINE = 0xFF3A3A3C;
    public static final int STROKE = 0xFF8A8A92;
    public static final int DANGER = 0xFFFF453A;

    private Ui() {
    }

    public static int dp(Context c, int v) {
        float d = c.getResources().getDisplayMetrics().density;
        return Math.round(v * d);
    }

    public static GradientDrawable round(int color, float radiusPx) {
        return plate(color, radiusPx, 0, 0);
    }

    public static GradientDrawable plate(int color, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    public static int strokePx(Context c) {
        return Math.max(2, dp(c, 2));
    }

    public static TextView text(Context c, String value, int sp, int color) {
        int use = sp;
        if (sp > 0 && sp <= 14) {
            use = sp + 3;
        } else if (sp < 22) {
            use = sp + 2;
        } else {
            use = sp + 1;
        }
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, use);
        t.setTextColor(color);
        return t;
    }

    public static TextView label(Context c, String value) {
        TextView t = text(c, value, 12, MUTED);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(c, 14), 0, dp(c, 6));
        return t;
    }

    public static Button button(Context c, String caption, boolean filled) {
        Button b = new Button(c);
        b.setText(caption);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTextColor(filled ? 0xFFFFFFFF : TEXT);
        int stroke = strokePx(c);
        if (filled) {
            b.setBackground(plate(ACCENT, dp(c, 16), stroke, 0xFFFF6B6B));
        } else {
            b.setBackground(plate(CARD, dp(c, 16), stroke, STROKE));
        }
        b.setMinimumHeight(dp(c, 48));
        b.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        return b;
    }

    /**
     * Кнопка с понятным значком и подписью в одну строку.
     * glyph: -1 общая, 0 авто, 2..5 колонки, 20 заголовок сверху, 21 снизу,
     * 30 обычная подпись, 31 ниже, 32 скрыть.
     */
    public static LinearLayout chip(Context c, String caption, int glyph, boolean on) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        int stroke = strokePx(c);
        box.setBackground(plate(on ? ACCENT : CARD, dp(c, 14), stroke, on ? 0xFFFF8A80 : STROKE));
        box.setMinimumHeight(dp(c, 52));
        int pad = dp(c, 6);
        box.setPadding(pad, pad, pad, pad);
        Glyph g = new Glyph(c, glyph, on ? 0xFFFFFFFF : TEXT);
        int s = dp(c, 18);
        box.addView(g, new LinearLayout.LayoutParams(s, s));
        TextView t = text(c, caption, 14, on ? 0xFFFFFFFF : TEXT);
        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(c, 6), 0, 0, 0);
        box.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.setClickable(true);
        return box;
    }

    /** На широком внутреннем экране колонка не растягивается на всю ширину. */
    public static View centered(Context c, View content) {
        FrameLayout frame = new FrameLayout(c);
        frame.setBackgroundColor(BG);
        FrameLayout.LayoutParams lp;
        if (screenWidthDp(c) >= 520) {
            lp = new FrameLayout.LayoutParams(dp(c, 560), ViewGroup.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
        } else {
            lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        frame.addView(content, lp);
        return frame;
    }

    public static int screenWidthDp(Context c) {
        try {
            android.content.res.Configuration cfg = c.getResources().getConfiguration();
            if (cfg != null && cfg.screenWidthDp > 0) {
                return cfg.screenWidthDp;
            }
        } catch (Throwable ignored) {
        }
        float density = c.getResources().getDisplayMetrics().density;
        if (density <= 0f) {
            return 360;
        }
        return Math.round(c.getResources().getDisplayMetrics().widthPixels / density);
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams matchWrap(int topDp, Context c) {
        LinearLayout.LayoutParams lp = matchWrap();
        lp.topMargin = dp(c, topDp);
        return lp;
    }

    public static void padPage(View v, Context c) {
        int p = dp(c, 16);
        v.setPadding(p, p, p, dp(c, 28));
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.START);
        return l;
    }

    /** Своё имя приложения. Пустая строка стирает подмену и возвращает системное. */
    public static void askAppName(final Activity activity, final ConfigStore cfg, final String key,
                                   final String current, final Runnable after) {
        final EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setText(current == null ? "" : current);
        input.setHint("Пусто — системное имя");
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        int p = dp(activity, 12);
        input.setPadding(p, p, p, p);
        new AlertDialog.Builder(activity)
                .setTitle("Название")
                .setMessage("Подпись только лаунчера. Алфавит меню её учитывает. Системное имя, «Недавние» и остальные приложения не меняются. Пустое поле возвращает системное.")
                .setView(input)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String v = input.getText() == null ? "" : input.getText().toString().trim();
                        ConfigStore disk = ConfigStore.load(activity);
                        if (v.length() == 0) {
                            disk.appNames.remove(key);
                            cfg.appNames.remove(key);
                        } else {
                            disk.appNames.put(key, v);
                            cfg.appNames.put(key, v);
                        }
                        ConfigStore.save(activity, disk);
                        activity.getContentResolver().notifyChange(ConfigStore.URI, null);
                        if (after != null) {
                            after.run();
                        }
                    }
                })
                .show();
    }

    /** Маленькая схема: сетка, авто, положение заголовка, подпись. */
    public static final class Glyph extends View {
        private final int kind;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Glyph(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w < 4f || h < 4f) {
                return;
            }
            paint.setColor(color);
            if (kind == -1) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, w * 0.08f));
                canvas.drawRoundRect(w * 0.06f, h * 0.28f, w * 0.62f, h * 0.84f, w * 0.12f, h * 0.12f, paint);
                canvas.drawRoundRect(w * 0.34f, h * 0.08f, w * 0.92f, h * 0.64f, w * 0.12f, h * 0.12f, paint);
                return;
            }
            if (kind == 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, w * 0.08f));
                canvas.drawRoundRect(w * 0.16f, h * 0.16f, w * 0.84f, h * 0.84f, w * 0.18f, h * 0.18f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(w * 0.5f, h * 0.5f, w * 0.1f, paint);
                return;
            }
            if (kind >= 2 && kind <= 5) {
                paint.setStyle(Paint.Style.FILL);
                int cols = kind;
                float gap = w * 0.08f;
                float cell = (w - gap * (cols + 1)) / cols;
                if (cell < 1f) {
                    cell = 1f;
                }
                float y = (h - cell) / 2f;
                for (int i = 0; i < cols; i++) {
                    float x = gap + i * (cell + gap);
                    canvas.drawCircle(x + cell / 2f, y + cell / 2f, Math.max(1f, cell * 0.36f), paint);
                }
                return;
            }
            if (kind == 20 || kind == 21 || kind == 22) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, w * 0.08f));
                canvas.drawRoundRect(w * 0.12f, h * 0.1f, w * 0.88f, h * 0.9f, w * 0.12f, h * 0.12f, paint);
                if (kind == 22) {
                    return;
                }
                paint.setStyle(Paint.Style.FILL);
                float top = kind == 20 ? h * 0.22f : h * 0.62f;
                canvas.drawRoundRect(w * 0.28f, top, w * 0.72f, top + h * 0.16f, 2f, 2f, paint);
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, w * 0.08f));
            canvas.drawRoundRect(w * 0.22f, h * 0.12f, w * 0.78f, h * 0.62f, w * 0.1f, h * 0.1f, paint);
            if (kind == 32) {
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            float bar = kind == 31 ? h * 0.78f : h * 0.7f;
            canvas.drawRoundRect(w * 0.28f, bar, w * 0.72f, bar + h * 0.1f, 2f, 2f, paint);
        }
    }
}
