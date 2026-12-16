package ru.nickstokes215.folders1plus;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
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
import java.util.List;
import java.util.Locale;

/**
 * Свои иконки приложений. Список полный, в том числе тех, что уже лежат в папке.
 */
public class AppIconsActivity extends Activity {

    private static final int REQ_ICON = 5;

    private ConfigStore cfg;
    private LinearLayout box;
    private EditText search;
    private String pendingKey;
    private final List<Row> rows = new ArrayList<Row>();

    static void open(Activity from) {
        from.startActivity(new Intent(from, AppIconsActivity.class));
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

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = Ui.column(this);
        Ui.padPage(page, this);

        TextView title = Ui.text(this, "Иконки и имена", 24, Ui.TEXT);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        page.addView(title);
        page.addView(Ui.text(this,
                "Замена рисуется в меню, на столе и внутри папки. Можно взять файл, иконпак или иконку другого приложения. Своё имя участвует в алфавитной сортировке меню. В «Недавних» и вне лаунчера остаётся системное имя. Пустое имя возвращает системное. Приложение можно менять, даже если оно уже спрятано в папку.",
                13, Ui.MUTED));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Поиск");
        search.setHintTextColor(Ui.MUTED);
        search.setTextColor(Ui.TEXT);
        int hp = Ui.dp(this, 12);
        search.setPadding(hp, hp, hp, hp);
        search.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 12), Math.max(1, Ui.dp(this, 1)), Ui.STROKE));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                render();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        page.addView(search, Ui.matchWrap(10, this));
        box = Ui.column(this);
        page.addView(box);
        scroll.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll);
        setContentView(Ui.centered(this, root));
        load();
        render();
    }

    private void load() {
        PackageManager pm = getPackageManager();
        Intent probe = new Intent(Intent.ACTION_MAIN);
        probe.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(probe, 0);
        if (infos == null) {
            return;
        }
        final Collator collator = Collator.getInstance(new Locale("ru", "RU"));
        for (int i = 0; i < infos.size(); i++) {
            ActivityInfo ai = infos.get(i).activityInfo;
            if (ai == null) {
                continue;
            }
            Row row = new Row();
            row.key = new ComponentName(ai.packageName, ai.name).flattenToString() + "#0";
            CharSequence label = infos.get(i).loadLabel(pm);
            row.label = label == null ? ai.packageName : label.toString();
            try {
                row.icon = infos.get(i).loadIcon(pm);
            } catch (Throwable ignored) {
            }
            boolean known = false;
            for (int j = 0; j < rows.size(); j++) {
                if (row.key.equals(rows.get(j).key)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                rows.add(row);
            }
        }
        Collections.sort(rows, new Comparator<Row>() {
            @Override
            public int compare(Row a, Row b) {
                return collator.compare(a.label, b.label);
            }
        });
    }

    private void render() {
        box.removeAllViews();
        String q = search.getText() == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        int n = 0;
        for (int i = 0; i < rows.size(); i++) {
            final Row row = rows.get(i);
            String custom = cfg.appNames.get(row.key);
            String blob = row.label;
            if (custom != null) {
                blob = blob + " " + custom;
            }
            if (q.length() > 0 && blob.toLowerCase(Locale.ROOT).indexOf(q) < 0) {
                continue;
            }
            box.addView(line(row));
            n++;
            if (n >= 80 && q.length() == 0) {
                box.addView(Ui.text(this, "Дальше — через поиск. Всего " + rows.size() + ".", 13, Ui.MUTED));
                break;
            }
        }
    }

    private View line(final Row row) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 8);
        line.setPadding(p, p, p, p);
        boolean customIcon = cfg.appIcons.get(row.key) != null;
        String customName = cfg.appNames.get(row.key);
        boolean named = customName != null && customName.trim().length() > 0;
        line.setBackground(Ui.plate(customIcon || named ? Ui.ACCENT_SOFT : Ui.CARD, Ui.dp(this, 12),
                Math.max(1, Ui.dp(this, 1)), customIcon || named ? Ui.ACCENT : Ui.STROKE));
        ImageView icon = new ImageView(this);
        int is = Ui.dp(this, 36);
        if (row.icon != null) {
            icon.setImageDrawable(row.icon);
        }
        line.addView(icon, new LinearLayout.LayoutParams(is, is));
        LinearLayout texts = Ui.column(this);
        texts.addView(Ui.text(this, named ? customName : row.label, 15, Ui.TEXT));
        String where = cfg.folderNameOfApp(row.key);
        String hint = customIcon ? "Своя иконка" : "Иконка приложения";
        if (named) {
            hint = hint + " · своё имя";
        }
        if (where != null) {
            hint = hint + " · в папке «" + where + "»";
        }
        texts.addView(Ui.text(this, hint, 12, Ui.MUTED));
        line.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button name = Ui.button(this, "Имя", false);
        name.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String now = cfg.appNames.get(row.key);
                Ui.askAppName(AppIconsActivity.this, cfg, row.key, now == null ? "" : now, new Runnable() {
                    @Override
                    public void run() {
                        render();
                    }
                });
            }
        });
        line.addView(name);
        Button edit = Ui.button(this, "Иконка", false);
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pendingKey = row.key;
                IconPickerActivity.open(AppIconsActivity.this, REQ_ICON, false);
            }
        });
        line.addView(edit);
        line.setLayoutParams(Ui.matchWrap(6, this));
        return line;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_ICON || result != RESULT_OK || data == null || pendingKey == null) {
            return;
        }
        String mode = data.getStringExtra(IconPickerActivity.EXTRA_MODE);
        String ref = data.getStringExtra(IconPickerActivity.EXTRA_REF);
        if ("clear".equals(mode) || "preview".equals(mode)) {
            cfg.appIcons.remove(pendingKey);
        } else if (ref != null && ref.length() > 0) {
            ConfigStore.IconRef icon = new ConfigStore.IconRef();
            icon.mode = mode;
            icon.ref = ref;
            cfg.appIcons.put(pendingKey, icon);
        }
        ConfigStore.save(this, cfg);
        getContentResolver().notifyChange(ConfigStore.URI, null);
        render();
    }

    static final class Row {
        String key;
        String label;
        Drawable icon;
    }
}
