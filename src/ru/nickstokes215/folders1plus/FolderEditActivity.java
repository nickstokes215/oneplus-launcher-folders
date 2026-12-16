package ru.nickstokes215.folders1plus;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Имя, иконка, сетка и состав. Внутри можно держать приложения и другие папки. */
public class FolderEditActivity extends Activity {

    private static final int COL_INHERIT = -1;
    private static final int REQ_ICON = 6;

    private ConfigStore cfg;
    private String folderId;
    private boolean isNew;
    private EditText nameField;
    private EditText searchField;
    private LinearLayout columnBox;
    private LinearLayout appBox;
    private TextView iconStatus;
    private int columns = COL_INHERIT;
    /** 0 как у иконок внутри папки, 1 ниже, 2 скрыть. */
    private int labelMode = 0;
    /** 0 заголовок карточки сверху, 1 снизу, 2 скрыт. */
    private int titlePos = 0;
    /** 0 нет размытия, 1..4 сильнее. */
    private int blur = 0;
    /** Анимация открытия. */
    private int anim = 0;
    /** 0 средняя, 1 быстрая, 2 плавная, 3 медленная, 4 без движения. */
    private int animSpeed = 0;
    private LinearLayout labelBox;
    private LinearLayout titleBox;
    private LinearLayout blurBox;
    private FrameLayout blurStage;
    private BlurWallpaper blurWallpaper;
    private LinearLayout animBox;
    private LinearLayout speedBox;
    private FrameLayout animStage;
    private LinearLayout animDemo;
    private TextView animHint;
    private ConfigStore.IconRef folderIcon;
    private String iconTargetKey;
    private final List<Row> rows = new ArrayList<Row>();
    private final List<String> order = new ArrayList<String>();

    static void open(Context ctx, String id) {
        Intent i = new Intent(ctx, FolderEditActivity.class);
        if (id != null) {
            i.putExtra("id", id);
        }
        ctx.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        int theme = getResources().getIdentifier("Theme.DeviceDefault.NoActionBar", "style", "android");
        if (theme != 0) {
            setTheme(theme);
        }
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        cfg = ConfigStore.load(this);
        folderId = getIntent().getStringExtra("id");
        ConfigStore.Folder existing = cfg.find(folderId);
        isNew = existing == null;
        if (isNew) {
            folderId = "f" + System.currentTimeMillis();
        } else {
            columns = existing.columns;
            labelMode = existing.labelMode;
            titlePos = existing.titlePos;
            blur = existing.blur;
            anim = existing.anim;
            animSpeed = existing.animSpeed;
            order.addAll(existing.entries);
            folderIcon = existing.icon;
        }

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = Ui.column(this);
        Ui.padPage(page, this);

        TextView title = Ui.text(this, isNew ? "Новая папка" : "Папка", 24, Ui.TEXT);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        page.addView(title);

        page.addView(Ui.label(this, "НАЗВАНИЕ"));
        nameField = new EditText(this);
        nameField.setSingleLine(true);
        nameField.setText(existing == null ? "" : existing.name);
        nameField.setHint("Например, Игры");
        nameField.setHintTextColor(Ui.MUTED);
        nameField.setTextColor(Ui.TEXT);
        nameField.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
        int hp = Ui.dp(this, 12);
        nameField.setPadding(hp, hp, hp, hp);
        nameField.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 12), Math.max(1, Ui.dp(this, 1)), Ui.STROKE));
        page.addView(nameField, Ui.matchWrap());
        TextView nameHelp = Ui.text(this,
                "В меню папка встанет на эту букву. «Игры» будут среди приложений на И, а не в начале списка.",
                12, Ui.MUTED);
        nameHelp.setPadding(0, Ui.dp(this, 6), 0, 0);
        page.addView(nameHelp);

        page.addView(Ui.label(this, "ЗАГОЛОВОК ОТКРЫТОЙ ПАПКИ"));
        page.addView(Ui.text(this,
                "Это имя внутри открытой карточки. Сверху, снизу или скрыть совсем. Имя папки в меню не двигается.",
                12, Ui.MUTED));
        titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.HORIZONTAL);
        titleBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(titleBox, Ui.matchWrap());
        rebuildTitle();

        page.addView(Ui.label(this, "ПОДПИСИ ВНУТРИ ПАПКИ"));
        page.addView(Ui.text(this,
                "Только имена внутри открытой папки. В списке меню имя папки всегда на месте, как у приложений, и эта настройка его не двигает. Обычная — под значком. Ниже — с отступом. Скрыть — без имени.",
                12, Ui.MUTED));
        labelBox = new LinearLayout(this);
        labelBox.setOrientation(LinearLayout.HORIZONTAL);
        labelBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(labelBox, Ui.matchWrap());
        rebuildLabels();

        page.addView(Ui.label(this, "РАЗМЫТИЕ ФОНА"));
        page.addView(Ui.text(this,
                "Размывает то, что позади папки, и оставляет карточку резкой. В окошке ниже — тот же принцип. Если система запретила размытие окон, в лаунчере останется только лёгкое затемнение.",
                12, Ui.MUTED));
        blurStage = new FrameLayout(this);
        blurStage.setClipChildren(true);
        blurStage.setBackground(Ui.round(0xFF12141A, Ui.dp(this, 16)));
        blurWallpaper = new BlurWallpaper(this);
        blurStage.addView(blurWallpaper, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout blurCard = new LinearLayout(this);
        blurCard.setOrientation(LinearLayout.VERTICAL);
        blurCard.setGravity(Gravity.CENTER_HORIZONTAL);
        int blurPad = Ui.dp(this, 10);
        blurCard.setPadding(blurPad, blurPad, blurPad, blurPad);
        blurCard.setBackground(Ui.plate(0xF21C1E24, Ui.dp(this, 14), Ui.dp(this, 1), Ui.LINE));
        TextView blurTitle = Ui.text(this, "Папка", 14, Ui.TEXT);
        blurTitle.setGravity(Gravity.CENTER_HORIZONTAL);
        blurCard.addView(blurTitle);
        LinearLayout blurDots = new LinearLayout(this);
        blurDots.setOrientation(LinearLayout.HORIZONTAL);
        blurDots.setGravity(Gravity.CENTER);
        blurDots.addView(demoDot(0xFF3D8BFF));
        blurDots.addView(demoDot(0xFFEB0028));
        blurCard.addView(blurDots);
        FrameLayout.LayoutParams bcl = new FrameLayout.LayoutParams(Ui.dp(this, 132), ViewGroup.LayoutParams.WRAP_CONTENT);
        bcl.gravity = Gravity.CENTER;
        blurStage.addView(blurCard, bcl);
        LinearLayout.LayoutParams blurLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 148));
        blurLp.topMargin = Ui.dp(this, 8);
        page.addView(blurStage, blurLp);
        blurBox = new LinearLayout(this);
        blurBox.setOrientation(LinearLayout.HORIZONTAL);
        blurBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(blurBox, Ui.matchWrap());
        rebuildBlur();

        page.addView(Ui.label(this, "АНИМАЦИЯ"));
        page.addView(Ui.text(this,
                "Сверху проигрывается выбранное движение и выбранная скорость. Это не штатный FolderAnimationManager: ему нужна живая папка лаунчера.",
                12, Ui.MUTED));
        animStage = new FrameLayout(this);
        animStage.setClipChildren(false);
        animStage.setBackground(Ui.round(0xFF141416, Ui.dp(this, 16)));
        animDemo = buildDemo();
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(Ui.dp(this, 156), ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.CENTER;
        animStage.addView(animDemo, dlp);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 156));
        stageLp.topMargin = Ui.dp(this, 8);
        page.addView(animStage, stageLp);
        animBox = new LinearLayout(this);
        animBox.setOrientation(LinearLayout.VERTICAL);
        animBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(animBox, Ui.matchWrap());
        speedBox = new LinearLayout(this);
        speedBox.setOrientation(LinearLayout.VERTICAL);
        speedBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(speedBox, Ui.matchWrap());
        animHint = Ui.text(this, "", 13, Ui.MUTED);
        animHint.setPadding(0, Ui.dp(this, 4), 0, 0);
        page.addView(animHint);
        rebuildAnim();

        page.addView(Ui.label(this, "ИКОНКА"));
        iconStatus = Ui.text(this, "", 13, Ui.MUTED);
        page.addView(iconStatus);
        Button pickIcon = Ui.button(this, "Выбрать иконку", false);
        pickIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                iconTargetKey = null;
                IconPickerActivity.open(FolderEditActivity.this, REQ_ICON, true);
            }
        });
        page.addView(pickIcon, Ui.matchWrap(8, this));
        refreshIconStatus();

        page.addView(Ui.label(this, "СЕТКА ЭТОЙ ПАПКИ"));
        columnBox = new LinearLayout(this);
        columnBox.setOrientation(LinearLayout.HORIZONTAL);
        page.addView(columnBox, Ui.matchWrap());
        rebuildColumns();

        page.addView(Ui.label(this, "СОСТАВ"));
        TextView mix = Ui.text(this,
                "Сюда же можно положить другую папку. Она пропадёт из общего меню и откроется отсюда. Кольцо из папок собрать нельзя.",
                12, Ui.MUTED);
        page.addView(mix);
        searchField = new EditText(this);
        searchField.setSingleLine(true);
        searchField.setHint("Поиск приложений");
        searchField.setHintTextColor(Ui.MUTED);
        searchField.setTextColor(Ui.TEXT);
        searchField.setPadding(hp, hp, hp, hp);
        searchField.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 12), Math.max(1, Ui.dp(this, 1)), Ui.STROKE));
        searchField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                renderApps();
            }
        });
        page.addView(searchField, Ui.matchWrap(8, this));

        appBox = Ui.column(this);
        page.addView(appBox, Ui.matchWrap(8, this));

        scroll.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 16));
        bar.setBackgroundColor(Ui.BG);
        Button cancel = Ui.button(this, "Отмена", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        Button save = Ui.button(this, "Сохранить", true);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAndClose();
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bp.rightMargin = Ui.dp(this, 8);
        bar.addView(cancel, bp);
        bar.addView(save, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);
        setContentView(Ui.centered(this, root));

        loadApps();
        renderApps();
    }

    private void refreshIconStatus() {
        if (folderIcon == null || folderIcon.empty()) {
            iconStatus.setText("Сейчас: превью из иконок внутри.");
        } else if ("file".equals(folderIcon.mode)) {
            iconStatus.setText("Сейчас: свой файл. Сохранится вместе с папкой.");
        } else if ("app".equals(folderIcon.mode)) {
            iconStatus.setText("Сейчас: иконка установленного приложения. Рисуется в лаунчере, систему не меняет.");
        } else {
            iconStatus.setText("Сейчас: картинка из иконпака. Сохранится вместе с папкой.");
        }
    }

    private void rebuildColumns() {
        columnBox.removeAllViews();
        columnBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        addChip(modes, "Общая", -1, COL_INHERIT);
        addChip(modes, "Авто", 0, 0);
        columnBox.addView(modes, Ui.matchWrap());
        LinearLayout nums = new LinearLayout(this);
        nums.setOrientation(LinearLayout.HORIZONTAL);
        nums.setPadding(0, Ui.dp(this, 6), 0, 0);
        addChip(nums, "2", 2, 2);
        addChip(nums, "3", 3, 3);
        addChip(nums, "4", 4, 4);
        addChip(nums, "5", 5, 5);
        columnBox.addView(nums, Ui.matchWrap());
    }

    private void addChip(LinearLayout row, String caption, int glyph, final int value) {
        final boolean on = columns == value;
        View b = Ui.chip(this, caption, glyph, on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.rightMargin = Ui.dp(this, 6);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                columns = value;
                rebuildColumns();
            }
        });
        row.addView(b, lp);
    }

    private void rebuildTitle() {
        titleBox.removeAllViews();
        addTitleChip("Сверху", 20, 0);
        addTitleChip("Снизу", 21, 1);
        addTitleChip("Скрыть", 22, 2);
    }

    private void addTitleChip(String caption, int glyph, final int value) {
        final boolean on = titlePos == value;
        View b = Ui.chip(this, caption, glyph, on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.rightMargin = Ui.dp(this, 6);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                titlePos = value;
                rebuildTitle();
            }
        });
        titleBox.addView(b, lp);
    }

    private void rebuildLabels() {
        labelBox.removeAllViews();
        addLabelChip("Обычная", 30, 0);
        addLabelChip("Ниже", 31, 1);
        addLabelChip("Скрыть", 32, 2);
    }

    private void addLabelChip(String caption, int glyph, final int value) {
        final boolean on = labelMode == value;
        View b = Ui.chip(this, caption, glyph, on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.rightMargin = Ui.dp(this, 6);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                labelMode = value;
                rebuildLabels();
            }
        });
        labelBox.addView(b, lp);
    }

    private void rebuildBlur() {
        blurBox.removeAllViews();
        for (int i = 0; i < 5; i++) {
            blurBox.addView(blurButton(i));
        }
        applyBlurPreview();
    }

    private View blurButton(final int value) {
        boolean on = blur == value;
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.plate(on ? Ui.ACCENT : Ui.CARD, Ui.dp(this, 14), Ui.strokePx(this), on ? 0xFFFF8A80 : Ui.STROKE));
        BlurMark mark = new BlurMark(this, value, on ? 0xFFFFFFFF : Ui.TEXT);
        int s = Ui.dp(this, 32);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(s, s);
        mp.gravity = Gravity.CENTER;
        int pad = Ui.dp(this, 8);
        box.setPadding(pad, pad, pad, pad);
        box.addView(mark, mp);
        box.setContentDescription(blurName(value));
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                blur = value;
                rebuildBlur();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 52), 1f);
        lp.rightMargin = Ui.dp(this, 4);
        box.setLayoutParams(lp);
        return box;
    }

    private void applyBlurPreview() {
        if (blurWallpaper == null) {
            return;
        }
        float radius = 0f;
        if (blur == 1) {
            radius = 8f;
        } else if (blur == 2) {
            radius = 16f;
        } else if (blur == 3) {
            radius = 28f;
        } else if (blur == 4) {
            radius = 44f;
        }
        boolean applied = false;
        try {
            Class<?> tileClass = Class.forName("android.graphics.Shader$TileMode");
            Object clamp = null;
            Object[] constants = tileClass.getEnumConstants();
            if (constants != null) {
                for (int i = 0; i < constants.length; i++) {
                    if ("CLAMP".equals(String.valueOf(constants[i]))) {
                        clamp = constants[i];
                    }
                }
            }
            Class<?> effectClass = Class.forName("android.graphics.RenderEffect");
            Object effect = null;
            if (radius > 0f && clamp != null) {
                java.lang.reflect.Method create = effectClass.getMethod(
                        "createBlurEffect", float.class, float.class, tileClass);
                effect = create.invoke(null, Float.valueOf(radius), Float.valueOf(radius), clamp);
            }
            java.lang.reflect.Method set = android.view.View.class.getMethod("setRenderEffect", effectClass);
            set.invoke(blurWallpaper, effect);
            try {
                java.lang.reflect.Method layer = android.view.View.class.getMethod(
                        "setLayerType", int.class, android.graphics.Paint.class);
                layer.invoke(blurWallpaper, Integer.valueOf(2), null);
            } catch (Throwable ignored) {
            }
            blurWallpaper.setSoft(0);
            applied = true;
        } catch (Throwable ignored) {
            applied = false;
        }
        if (!applied) {
            blurWallpaper.setSoft(blur);
        }
        blurWallpaper.invalidate();
    }

    private static String blurName(int value) {
        if (value == 1) {
            return "Слабое размытие";
        }
        if (value == 2) {
            return "Среднее размытие";
        }
        if (value == 3) {
            return "Сильное размытие";
        }
        if (value == 4) {
            return "Максимальное размытие";
        }
        return "Без размытия";
    }

    private void rebuildAnim() {
        animBox.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < 15; i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                animBox.addView(row, Ui.matchWrap(i == 0 ? 0 : 4, this));
            }
            row.addView(animButton(i));
        }
        rebuildSpeed();
        if (animHint != null) {
            animHint.setText(animName(anim) + " · " + speedName(animSpeed));
        }
        if (animDemo != null) {
            DrawerHooks.previewMotion(animDemo, anim, animSpeed);
        }
    }

    private void rebuildSpeed() {
        if (speedBox == null) {
            return;
        }
        speedBox.removeAllViews();
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        addSpeedChip(top, "Быстрая", 1);
        addSpeedChip(top, "Плавная", 2);
        addSpeedChip(top, "Средняя", 0);
        speedBox.addView(top, Ui.matchWrap());
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(0, Ui.dp(this, 6), 0, 0);
        addSpeedChip(bottom, "Медленная", 3);
        addSpeedChip(bottom, "Без", 4);
        speedBox.addView(bottom, Ui.matchWrap());
    }

    private void addSpeedChip(LinearLayout row, String caption, final int value) {
        final boolean on = animSpeed == value;
        TextView b = Ui.text(this, caption, 14, on ? 0xFFFFFFFF : Ui.TEXT);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setBackground(Ui.plate(on ? Ui.ACCENT : Ui.CARD, Ui.dp(this, 14),
                Ui.strokePx(this), on ? 0xFFFF8A80 : Ui.STROKE));
        b.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animSpeed = value;
                rebuildAnim();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 52), 1f);
        lp.rightMargin = Ui.dp(this, 6);
        row.addView(b, lp);
    }

    private static String speedName(int value) {
        if (value == 1) {
            return "быстрая";
        }
        if (value == 2) {
            return "плавная";
        }
        if (value == 3) {
            return "медленная";
        }
        if (value == 4) {
            return "без движения";
        }
        return "средняя";
    }

    private View animButton(final int value) {
        boolean on = anim == value;
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.plate(on ? Ui.ACCENT : Ui.CARD, Ui.dp(this, 14), Ui.strokePx(this), on ? 0xFFFF8A80 : Ui.STROKE));
        MotionMark mark = new MotionMark(this, value, on ? 0xFFFFFFFF : Ui.TEXT);
        int s = Ui.dp(this, 28);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(s, s);
        mp.gravity = Gravity.CENTER;
        int pad = Ui.dp(this, 8);
        box.setPadding(pad, pad, pad, pad);
        box.addView(mark, mp);
        box.setContentDescription(animName(value));
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                anim = value;
                rebuildAnim();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.rightMargin = Ui.dp(this, 4);
        box.setLayoutParams(lp);
        return box;
    }

    private static String animName(int value) {
        if (value == 1) {
            return "Лёгкое появление";
        }
        if (value == 2) {
            return "Только затухание";
        }
        if (value == 3) {
            return "Снизу";
        }
        if (value == 4) {
            return "Без анимации";
        }
        if (value == 5) {
            return "Сверху";
        }
        if (value == 6) {
            return "Слева";
        }
        if (value == 7) {
            return "Справа";
        }
        if (value == 8) {
            return "Масштаб из точки";
        }
        if (value == 9) {
            return "Пружина";
        }
        if (value == 10) {
            return "Поворот";
        }
        if (value == 11) {
            return "Откидная";
        }
        if (value == 12) {
            return "По диагонали";
        }
        if (value == 13) {
            return "Усадка";
        }
        if (value == 14) {
            return "Падение";
        }
        return "Из значка";
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Intent probe = new Intent(Intent.ACTION_MAIN);
        probe.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(probe, 0);
        Set<String> seen = new HashSet<String>();
        final Collator collator = Collator.getInstance(new Locale("ru", "RU"));
        List<Row> found = new ArrayList<Row>();
        if (infos != null) {
            for (int i = 0; i < infos.size(); i++) {
                ResolveInfo ri = infos.get(i);
                ActivityInfo ai = ri.activityInfo;
                if (ai == null) {
                    continue;
                }
                ComponentName cn = new ComponentName(ai.packageName, ai.name);
                String key = cn.flattenToString() + "#0";
                if (!seen.add(key)) {
                    continue;
                }
                Row row = new Row();
                row.key = key;
                CharSequence label = ri.loadLabel(pm);
                row.label = label == null ? ai.packageName : label.toString();
                try {
                    row.icon = ri.loadIcon(pm);
                } catch (Throwable ignored) {
                    row.icon = null;
                }
                found.add(row);
            }
        }
        Collections.sort(found, new Comparator<Row>() {
            @Override
            public int compare(Row a, Row b) {
                return collator.compare(a.label, b.label);
            }
        });

        Set<String> known = new HashSet<String>();
        for (int i = 0; i < found.size(); i++) {
            known.add(found.get(i).key);
        }
        for (int i = 0; i < order.size(); i++) {
            String token = order.get(i);
            if (!ConfigStore.isApp(token)) {
                continue;
            }
            String key = ConfigStore.payload(token);
            if (!known.contains(key)) {
                Row missing = new Row();
                missing.key = key;
                missing.label = "Не найдено";
                missing.missing = true;
                found.add(missing);
            }
        }
        rows.addAll(found);
    }

    private void renderApps() {
        appBox.removeAllViews();
        String q = searchField.getText() == null ? "" : searchField.getText().toString().trim().toLowerCase(Locale.ROOT);

        TextView picked = Ui.text(this, "В папке — " + order.size()
                + ". Стрелки меняют порядок. Имя и иконку можно сменить, даже если приложение уже внутри. Долгое нажатие в открытой папке — это уже штатное меню OnePlus.",
                12, Ui.MUTED);
        picked.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 6));
        appBox.addView(picked);

        for (int i = 0; i < order.size(); i++) {
            String token = order.get(i);
            if (ConfigStore.isFolder(token)) {
                appBox.addView(folderTokenRow(token, i));
            } else if (ConfigStore.isApp(token)) {
                Row row = findRow(ConfigStore.payload(token));
                if (row != null) {
                    appBox.addView(appRow(row, true, i));
                }
            }
        }

        TextView foldersLabel = Ui.text(this, "Добавить папку внутрь", 14, 0xFF9EC4FF);
        foldersLabel.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 8));
        appBox.addView(foldersLabel);
        List<ConfigStore.Folder> nests = new ArrayList<ConfigStore.Folder>();
        for (int i = 0; i < cfg.folders.size(); i++) {
            ConfigStore.Folder candidate = cfg.folders.get(i);
            if (candidate.id.equals(folderId)) {
                continue;
            }
            String token = "f:" + candidate.id;
            if (order.contains(token)) {
                continue;
            }
            if (cfg.wouldCycle(folderId, candidate.id)) {
                continue;
            }
            nests.add(candidate);
        }
        if (nests.isEmpty()) {
            appBox.addView(Ui.text(this, "Других папок, которые можно вложить, нет.", 13, Ui.MUTED));
        } else {
            LinearLayout row = null;
            for (int i = 0; i < nests.size(); i++) {
                if (i % 2 == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    appBox.addView(row, Ui.matchWrap(i == 0 ? 0 : 8, this));
                }
                ConfigStore.Folder candidate = nests.get(i);
                View choice = nestChoice("f:" + candidate.id, candidate.name);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 88), 1f);
                lp.rightMargin = Ui.dp(this, 8);
                row.addView(choice, lp);
            }
            if (nests.size() % 2 == 1 && row != null) {
                View pad = new View(this);
                row.addView(pad, new LinearLayout.LayoutParams(0, Ui.dp(this, 88), 1f));
            }
        }

        TextView rest = Ui.text(this, "Остальные приложения", 12, Ui.MUTED);
        rest.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        appBox.addView(rest);
        int shown = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (order.contains("a:" + row.key)) {
                continue;
            }
            if (q.length() > 0 && row.label.toLowerCase(Locale.ROOT).indexOf(q) < 0
                    && row.key.toLowerCase(Locale.ROOT).indexOf(q) < 0) {
                continue;
            }
            appBox.addView(appRow(row, false, -1));
            shown++;
        }
        if (shown == 0) {
            appBox.addView(Ui.text(this, "Ничего не нашлось.", 14, Ui.MUTED));
        }
    }

    private View nestChoice(final String token, String name) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 12);
        box.setPadding(p, Ui.dp(this, 14), p, Ui.dp(this, 14));
        box.setBackground(Ui.plate(0xFF1A2C44, Ui.dp(this, 16), Ui.strokePx(this), 0xFF7EB6FF));
        TextView label = Ui.text(this, name, 16, 0xFFF4F8FF);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView sub = Ui.text(this, "вложить внутрь", 12, 0xFF9EC4FF);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        sub.setPadding(0, Ui.dp(this, 4), 0, 0);
        box.addView(sub);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!order.contains(token)) {
                    order.add(token);
                }
                renderApps();
            }
        });
        return box;
    }

    private Row findRow(String key) {
        for (int i = 0; i < rows.size(); i++) {
            if (key.equals(rows.get(i).key)) {
                return rows.get(i);
            }
        }
        return null;
    }

    private LinearLayout rowShell(boolean checked) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 8);
        line.setPadding(p, p, p, p);
        line.setBackground(Ui.plate(checked ? Ui.ACCENT_SOFT : Ui.CARD, Ui.dp(this, 12),
                Math.max(1, Ui.dp(this, 1)), checked ? Ui.ACCENT : Ui.STROKE));
        line.setLayoutParams(Ui.matchWrap(6, this));
        return line;
    }

    private View folderTokenRow(final String token, final int index) {
        ConfigStore.Folder child = cfg.find(ConfigStore.payload(token));
        String name = child == null ? "Папка" : child.name;
        LinearLayout line = rowShell(true);
        TextView label = Ui.text(this, name + "  ·  папка", 15, Ui.TEXT);
        label.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 8), 0);
        line.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(tiny("↑", index == 0, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                move(index, -1);
            }
        }));
        line.addView(tiny("↓", index == order.size() - 1, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                move(index, 1);
            }
        }));
        line.addView(tiny("✕", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                order.remove(token);
                renderApps();
            }
        }));
        return line;
    }

    private View appRow(final Row row, final boolean checked, final int index) {
        LinearLayout line = rowShell(checked);
        ImageView icon = new ImageView(this);
        int is = Ui.dp(this, 36);
        if (row.icon != null) {
            icon.setImageDrawable(row.icon);
        }
        line.addView(icon, new LinearLayout.LayoutParams(is, is));

        TextView label = Ui.text(this, shownName(row), 15, row.missing ? Ui.MUTED : Ui.TEXT);
        label.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 8), 0);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (checked) {
            line.addView(tiny("↑", index == 0, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    move(index, -1);
                }
            }));
            line.addView(tiny("↓", index == order.size() - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    move(index, 1);
                }
            }));
            line.addView(tiny("✕", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    order.remove("a:" + row.key);
                    renderApps();
                }
            }));
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setLayoutParams(Ui.matchWrap(6, this));
            line.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.addView(line);
            Button name = Ui.button(this, "Сменить имя", false);
            name.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askName(row);
                }
            });
            wrap.addView(name, Ui.matchWrap(4, this));
            Button edit = Ui.button(this, "Сменить иконку", false);
            edit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    iconTargetKey = row.key;
                    IconPickerActivity.open(FolderEditActivity.this, REQ_ICON, false);
                }
            });
            LinearLayout.LayoutParams ep = Ui.matchWrap(4, this);
            wrap.addView(edit, ep);
            return wrap;
        }

        Button nameBtn = Ui.button(this, "Имя", false);
        nameBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askName(row);
            }
        });
        line.addView(nameBtn);
        Button iconBtn = Ui.button(this, "Иконка", false);
        iconBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                iconTargetKey = row.key;
                IconPickerActivity.open(FolderEditActivity.this, REQ_ICON, false);
            }
        });
        line.addView(iconBtn);
        line.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String token = "a:" + row.key;
                if (!order.contains(token)) {
                    order.add(token);
                }
                renderApps();
            }
        });
        return line;
    }

    private Button tiny(String caption, boolean disabled, View.OnClickListener click) {
        Button b = Ui.button(this, caption, false);
        b.setEnabled(!disabled);
        b.setAlpha(disabled ? 0.35f : 1f);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, 42), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 4);
        b.setLayoutParams(lp);
        return b;
    }

    private String shownName(Row row) {
        String custom = cfg.appNames.get(row.key);
        if (custom != null && custom.trim().length() > 0) {
            return custom;
        }
        return row.label;
    }

    private void askName(final Row row) {
        String custom = cfg.appNames.get(row.key);
        Ui.askAppName(this, cfg, row.key, custom == null ? "" : custom, new Runnable() {
            @Override
            public void run() {
                renderApps();
            }
        });
    }

    private void move(int index, int delta) {
        int to = index + delta;
        if (to < 0 || to >= order.size()) {
            return;
        }
        String token = order.remove(index);
        order.add(to, token);
        renderApps();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_ICON || result != RESULT_OK || data == null) {
            return;
        }
        String mode = data.getStringExtra(IconPickerActivity.EXTRA_MODE);
        String ref = data.getStringExtra(IconPickerActivity.EXTRA_REF);
        if (iconTargetKey == null) {
            if ("clear".equals(mode) || "preview".equals(mode) || ref == null || ref.length() == 0) {
                folderIcon = null;
            } else {
                ConfigStore.IconRef icon = new ConfigStore.IconRef();
                icon.mode = mode;
                icon.ref = ref;
                folderIcon = icon;
            }
            refreshIconStatus();
            return;
        }
        ConfigStore disk = ConfigStore.load(this);
        if ("clear".equals(mode) || "preview".equals(mode) || ref == null || ref.length() == 0) {
            disk.appIcons.remove(iconTargetKey);
            cfg.appIcons.remove(iconTargetKey);
        } else {
            ConfigStore.IconRef icon = new ConfigStore.IconRef();
            icon.mode = mode;
            icon.ref = ref;
            disk.appIcons.put(iconTargetKey, icon);
            cfg.appIcons.put(iconTargetKey, icon);
        }
        ConfigStore.save(this, disk);
        getContentResolver().notifyChange(ConfigStore.URI, null);
    }

    private void saveAndClose() {
        String name = nameField.getText() == null ? "" : nameField.getText().toString().trim();
        if (name.length() == 0) {
            name = "Папка";
        }
        ConfigStore.Folder folder = cfg.find(folderId);
        if (folder == null) {
            folder = new ConfigStore.Folder();
            folder.id = folderId;
            cfg.folders.add(folder);
        }
        folder.name = name;
        folder.columns = columns;
        folder.labelMode = labelMode;
        folder.titlePos = titlePos;
        folder.blur = blur;
        folder.anim = anim;
        folder.animSpeed = animSpeed;
        folder.icon = folderIcon == null || folderIcon.empty() ? null : folderIcon;
        folder.setEntries(new ArrayList<String>(order));
        steal(folder);
        ConfigStore.save(this, cfg);
        getContentResolver().notifyChange(ConfigStore.URI, null);
        finish();
    }

    /** Одно приложение и одна вложенная папка живут только в одном месте. */
    private void steal(ConfigStore.Folder self) {
        for (int i = 0; i < cfg.folders.size(); i++) {
            ConfigStore.Folder other = cfg.folders.get(i);
            if (other == self) {
                continue;
            }
            boolean hit = false;
            List<String> next = new ArrayList<String>();
            for (int j = 0; j < other.entries.size(); j++) {
                String token = other.entries.get(j);
                if (self.entries.contains(token)) {
                    hit = true;
                } else {
                    next.add(token);
                }
            }
            if (hit) {
                other.setEntries(next);
            }
        }
    }

    static final class Row {
        String key;
        String label;
        Drawable icon;
        boolean missing;
    }

    private LinearLayout buildDemo() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = Ui.dp(this, 12);
        card.setPadding(p, p, p, p);
        card.setBackground(Ui.plate(0xF21C1E24, Ui.dp(this, 16), Ui.dp(this, 1), Ui.LINE));
        TextView title = Ui.text(this, "Игры", 14, Ui.TEXT);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.addView(demoDot(0xFF3D8BFF));
        row.addView(demoDot(0xFFEB0028));
        card.addView(row);
        return card;
    }

    private View demoDot(int color) {
        View v = new View(this);
        v.setBackground(Ui.round(color, Ui.dp(this, 10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22));
        lp.leftMargin = Ui.dp(this, 6);
        lp.rightMargin = Ui.dp(this, 6);
        lp.topMargin = Ui.dp(this, 8);
        v.setLayoutParams(lp);
        return v;
    }

    /** Схема анимации: прямоугольник — карточка, точка — откуда она едет. */
    static final class MotionMark extends android.view.View {
        private final int kind;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        MotionMark(android.content.Context context, int kind, int color) {
            super(context);
            this.kind = kind;
            this.color = color;
            paint.setColor(color);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w < 4f || h < 4f) {
                return;
            }
            float cx = w / 2f;
            float cy = h / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, w * 0.08f));
            if (kind == 4) {
                canvas.drawRoundRect(w * 0.22f, h * 0.28f, w * 0.78f, h * 0.72f, 4f, 4f, paint);
                return;
            }
            if (kind >= 10) {
                drawExtra(canvas, w, h, cx);
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            float ox = cx;
            float oy = cy;
            if (kind == 3) {
                oy = h * 0.72f;
            } else if (kind == 5) {
                oy = h * 0.28f;
            } else if (kind == 6) {
                ox = w * 0.28f;
            } else if (kind == 7) {
                ox = w * 0.72f;
            }
            float rw = kind == 8 ? w * 0.16f : w * 0.34f;
            float rh = kind == 8 ? h * 0.16f : h * 0.28f;
            if (kind == 2) {
                paint.setColor((color & 0x00FFFFFF) | 0x55000000);
            }
            canvas.drawRoundRect(ox - rw, oy - rh, ox + rw, oy + rh, 4f, 4f, paint);
            paint.setColor(color);
            if (kind == 0 || kind == 1 || kind == 8 || kind == 9) {
                float r = kind == 1 ? w * 0.08f : w * 0.07f;
                canvas.drawCircle(cx, cy, r, paint);
            }
        }

        private void drawExtra(Canvas canvas, float w, float h, float cx) {
            if (kind == 10) {
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawArc(w * 0.16f, h * 0.16f, w * 0.84f, h * 0.84f, 210f, 120f, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(w * 0.32f, h * 0.36f, w * 0.68f, h * 0.64f, 3f, 3f, paint);
                return;
            }
            if (kind == 11) {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(cx - w * 0.08f, h * 0.26f, cx + w * 0.08f, h * 0.74f, 3f, 3f, paint);
                return;
            }
            if (kind == 12) {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(w * 0.46f, h * 0.5f, w * 0.88f, h * 0.84f, 3f, 3f, paint);
                return;
            }
            if (kind == 13) {
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawRoundRect(w * 0.1f, h * 0.16f, w * 0.9f, h * 0.84f, 4f, 4f, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(w * 0.34f, h * 0.38f, w * 0.66f, h * 0.62f, 3f, 3f, paint);
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(w * 0.3f, h * 0.08f, w * 0.7f, h * 0.4f, 3f, 3f, paint);
            canvas.drawCircle(cx, h * 0.74f, w * 0.06f, paint);
        }
    }

    /** Чем больше колец, тем сильнее размытие. */
    static final class BlurMark extends android.view.View {
        private final int level;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BlurMark(android.content.Context context, int level, int color) {
            super(context);
            this.level = level;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, Math.min(w, h) * 0.12f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, w * 0.06f));
            int rings = level;
            for (int i = 1; i <= rings; i++) {
                canvas.drawCircle(cx, cy, Math.min(w, h) * (0.12f + i * 0.1f), paint);
            }
        }
    }

    /** Фон превью: цветные пятна, которые размываются. Карточка лежит поверх и остаётся резкой. */
    static final class BlurWallpaper extends android.view.View {
        private int soft;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BlurWallpaper(android.content.Context context) {
            super(context);
            setWillNotDraw(false);
            setBackgroundColor(0xFF1A2030);
        }

        void setSoft(int level) {
            soft = level < 0 ? 0 : level;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w < 4f || h < 4f) {
                return;
            }
            blob(canvas, 0xFF3D8BFF, w * 0.18f, h * 0.35f, Math.min(w, h) * 0.16f);
            blob(canvas, 0xFFEB0028, w * 0.72f, h * 0.28f, Math.min(w, h) * 0.14f);
            blob(canvas, 0xFFFFB020, w * 0.3f, h * 0.75f, Math.min(w, h) * 0.12f);
            blob(canvas, 0xFF5E5CD6, w * 0.78f, h * 0.72f, Math.min(w, h) * 0.15f);
            paint.setColor(0xFFE8E8EE);
            canvas.drawRoundRect(w * 0.08f, h * 0.12f, w * 0.28f, h * 0.42f, 12f, 12f, paint);
            canvas.drawRoundRect(w * 0.55f, h * 0.48f, w * 0.92f, h * 0.88f, 16f, 16f, paint);
            if (soft > 0) {
                paint.setColor(0x66FFFFFF);
                float grow = soft * Math.min(w, h) * 0.03f;
                canvas.drawCircle(w * 0.18f, h * 0.35f, Math.min(w, h) * 0.16f + grow, paint);
                canvas.drawCircle(w * 0.72f, h * 0.28f, Math.min(w, h) * 0.14f + grow, paint);
                canvas.drawCircle(w * 0.5f, h * 0.55f, Math.min(w, h) * 0.2f + grow, paint);
            }
        }

        private void blob(Canvas canvas, int color, float x, float y, float r) {
            paint.setColor(color);
            canvas.drawCircle(x, y, r, paint);
        }
    }
}
