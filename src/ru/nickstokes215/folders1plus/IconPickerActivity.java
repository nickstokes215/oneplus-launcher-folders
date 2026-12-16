package ru.nickstokes215.folders1plus;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.net.Uri;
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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.text.Collator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Выбор иконки: превью папки, файл PNG или любой drawable из иконпака целиком.
 */
public class IconPickerActivity extends Activity {

    public static final String EXTRA_ALLOW_PREVIEW = "allowPreview";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_REF = "ref";

    private static final int REQ_FILE = 7;
    /** Служебные действия иконпаков. В тексте для пользователя эти имена не показывать. */
    private static final String[] THEME_ACTIONS = new String[]{
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.gau.go.launcherex.theme",
            "com.teslacoilsw.launcher.THEME"
    };

    private boolean allowPreview;
    private LinearLayout body;
    private TextView status;
    private LinearLayout sourceBox;
    private int sourceMode;
    private String packPkg;
    private String targetKey;
    private final List<String> drawables = new ArrayList<String>();
    private final List<AppPick> appPicks = new ArrayList<AppPick>();
    private int shown;

    static void open(Activity from, int request, boolean allowPreview) {
        Intent i = new Intent(from, IconPickerActivity.class);
        i.putExtra(EXTRA_ALLOW_PREVIEW, allowPreview ? "1" : "0");
        from.startActivityForResult(i, request);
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
        allowPreview = "1".equals(getIntent().getStringExtra(EXTRA_ALLOW_PREVIEW));
        targetKey = getIntent().getStringExtra("targetKey");

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = Ui.column(this);
        Ui.padPage(page, this);

        TextView title = Ui.text(this, "Иконка", 24, Ui.TEXT);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        page.addView(title);
        page.addView(Ui.text(this,
                "Файл, любая картинка из иконпака или иконка уже установленного приложения. Пак открывается целиком, не только сопоставления appfilter. Чужая иконка рисуется в лаунчере и не подменяет её в системе.",
                13, Ui.MUTED));

        if (allowPreview) {
            page.addView(choice("Превью из иконок внутри", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finishWith("preview", "");
                }
            }), Ui.matchWrap(10, this));
        }
        page.addView(choice("Сбросить свою иконку", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishWith("clear", "");
            }
        }), Ui.matchWrap(8, this));
        page.addView(choice("Файл PNG или WebP", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivityForResult(pick, REQ_FILE);
                } catch (Throwable t) {
                    status.setText("Нечем открыть файл.");
                }
            }
        }), Ui.matchWrap(8, this));

        sourceBox = new LinearLayout(this);
        sourceBox.setOrientation(LinearLayout.HORIZONTAL);
        sourceBox.setPadding(0, Ui.dp(this, 12), 0, 0);
        page.addView(sourceBox, Ui.matchWrap());
        rebuildSource();

        status = Ui.text(this, "Ищу установленные иконпаки…", 13, Ui.MUTED);
        status.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        page.addView(status);

        body = Ui.column(this);
        page.addView(body);
        scroll.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll);
        setContentView(Ui.centered(this, root));
        loadPacksAsync();
    }

    private Button choice(String caption, View.OnClickListener click) {
        Button b = Ui.button(this, caption, false);
        b.setOnClickListener(click);
        return b;
    }

    private void rebuildSource() {
        sourceBox.removeAllViews();
        sourceBox.addView(sourceChip("Иконпаки", 0));
        sourceBox.addView(sourceChip("Приложения", 1));
    }

    private View sourceChip(String caption, final int mode) {
        boolean on = sourceMode == mode;
        TextView b = Ui.text(this, caption, 15, on ? 0xFFFFFFFF : Ui.TEXT);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.plate(on ? Ui.ACCENT : Ui.CARD, Ui.dp(this, 14),
                Ui.strokePx(this), on ? 0xFFFF8A80 : Ui.STROKE));
        b.setPadding(Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sourceMode == mode) {
                    return;
                }
                sourceMode = mode;
                rebuildSource();
                if (mode == 1) {
                    loadAppsAsync();
                } else {
                    loadPacksAsync();
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 52), 1f);
        lp.rightMargin = Ui.dp(this, 8);
        b.setLayoutParams(lp);
        return b;
    }

    private void loadAppsAsync() {
        status.setText("Собираю установленные приложения…");
        body.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppPick> found = new ArrayList<AppPick>();
                try {
                    PackageManager pm = getPackageManager();
                    Intent probe = new Intent(Intent.ACTION_MAIN);
                    probe.addCategory(Intent.CATEGORY_LAUNCHER);
                    List<ResolveInfo> infos = pm.queryIntentActivities(probe, 0);
                    Set<String> seen = new HashSet<String>();
                    if (infos != null) {
                        for (int i = 0; i < infos.size(); i++) {
                            ActivityInfo ai = infos.get(i).activityInfo;
                            if (ai == null) {
                                continue;
                            }
                            ComponentName cn = new ComponentName(ai.packageName, ai.name);
                            String ref = cn.flattenToString();
                            if (ref == null || !seen.add(ref)) {
                                continue;
                            }
                            AppPick pick = new AppPick();
                            pick.ref = ref;
                            CharSequence label = infos.get(i).loadLabel(pm);
                            pick.label = label == null ? ai.packageName : label.toString();
                            try {
                                pick.icon = infos.get(i).loadIcon(pm);
                            } catch (Throwable ignored) {
                                pick.icon = null;
                            }
                            found.add(pick);
                        }
                    }
                    final Collator collator = Collator.getInstance(new Locale("ru", "RU"));
                    Collections.sort(found, new Comparator<AppPick>() {
                        @Override
                        public int compare(AppPick a, AppPick b) {
                            return collator.compare(a.label, b.label);
                        }
                    });
                } catch (Throwable ignored) {
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (sourceMode != 1) {
                            return;
                        }
                        appPicks.clear();
                        appPicks.addAll(found);
                        showApps("");
                    }
                });
            }
        }).start();
    }

    private void showApps(String query) {
        body.removeAllViews();
        status.setText("Иконка приложения. В лаунчере будет этот рисунок, система его не переписывает.");
        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Поиск приложения");
        search.setHintTextColor(Ui.MUTED);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17);
        if (query != null && query.length() > 0) {
            search.setText(query);
        }
        int hp = Ui.dp(this, 12);
        search.setPadding(hp, hp, hp, hp);
        search.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 12), Math.max(1, Ui.dp(this, 1)), Ui.STROKE));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderAppRows(s == null ? "" : s.toString());
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        body.addView(search, Ui.matchWrap(4, this));
        renderAppRows(query == null ? "" : query);
    }

    private void renderAppRows(String query) {
        if (body.getChildCount() > 1) {
            while (body.getChildCount() > 1) {
                body.removeViewAt(body.getChildCount() - 1);
            }
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        int shownApps = 0;
        for (int i = 0; i < appPicks.size(); i++) {
            final AppPick pick = appPicks.get(i);
            if (q.length() > 0 && pick.label.toLowerCase(Locale.ROOT).indexOf(q) < 0
                    && pick.ref.toLowerCase(Locale.ROOT).indexOf(q) < 0) {
                continue;
            }
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            int p = Ui.dp(this, 10);
            line.setPadding(p, p, p, p);
            line.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 14), Ui.strokePx(this), Ui.STROKE));
            ImageView icon = new ImageView(this);
            if (pick.icon != null) {
                icon.setImageDrawable(pick.icon);
            }
            int s = Ui.dp(this, 40);
            line.addView(icon, new LinearLayout.LayoutParams(s, s));
            TextView label = Ui.text(this, pick.label, 16, Ui.TEXT);
            label.setPadding(Ui.dp(this, 12), 0, 0, 0);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            line.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finishWith("app", pick.ref);
                }
            });
            body.addView(line, Ui.matchWrap(8, this));
            shownApps++;
        }
        if (shownApps == 0) {
            body.addView(Ui.text(this, "Ничего не нашлось.", 14, Ui.MUTED), Ui.matchWrap(8, this));
        }
    }

    private void finishWith(String mode, String ref) {
        if (targetKey != null && targetKey.length() > 0) {
            ConfigStore cfg = ConfigStore.load(this);
            if ("clear".equals(mode) || "preview".equals(mode) || ref == null || ref.length() == 0) {
                cfg.appIcons.remove(targetKey);
            } else {
                ConfigStore.IconRef icon = new ConfigStore.IconRef();
                icon.mode = mode;
                icon.ref = ref;
                cfg.appIcons.put(targetKey, icon);
            }
            ConfigStore.save(this, cfg);
            getContentResolver().notifyChange(ConfigStore.URI, null);
        }
        Intent data = new Intent();
        data.putExtra(EXTRA_MODE, mode);
        data.putExtra(EXTRA_REF, ref);
        setResult(RESULT_OK, data);
        finish();
    }

    private void loadPacksAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String[]> packs = findPacks();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showPacks(packs);
                    }
                });
            }
        }).start();
    }

    private List<String[]> findPacks() {
        PackageManager pm = getPackageManager();
        Set<String> pkgs = new HashSet<String>();
        for (int i = 0; i < THEME_ACTIONS.length; i++) {
            Intent probe = new Intent(THEME_ACTIONS[i]);
            List<ResolveInfo> infos = pm.queryIntentActivities(probe, 0);
            if (infos == null) {
                continue;
            }
            for (int j = 0; j < infos.size(); j++) {
                if (infos.get(j).activityInfo != null) {
                    pkgs.add(infos.get(j).activityInfo.packageName);
                }
            }
        }
        Intent cat = new Intent(Intent.ACTION_MAIN);
        cat.addCategory("com.anddoes.launcher.THEME");
        List<ResolveInfo> more = pm.queryIntentActivities(cat, 0);
        if (more != null) {
            for (int j = 0; j < more.size(); j++) {
                if (more.get(j).activityInfo != null) {
                    pkgs.add(more.get(j).activityInfo.packageName);
                }
            }
        }
        List<ApplicationInfo> all = pm.getInstalledApplications(0);
        if (all != null) {
            for (int i = 0; i < all.size(); i++) {
                ApplicationInfo ai = all.get(i);
                if (ai == null || ai.packageName == null || pkgs.contains(ai.packageName)) {
                    continue;
                }
                if (hasAppfilter(ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir)) {
                    pkgs.add(ai.packageName);
                }
            }
        }
        final List<String[]> out = new ArrayList<String[]>();
        for (String pkg : pkgs) {
            String label = pkg;
            try {
                ApplicationInfo ai = pm.getPackageInfo(pkg, 0).applicationInfo;
                CharSequence cs = pm.getApplicationLabel(ai);
                if (cs != null && cs.length() > 0) {
                    label = cs.toString();
                }
            } catch (Throwable ignored) {
            }
            out.add(new String[]{pkg, label});
        }
        Collections.sort(out, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return a[1].compareToIgnoreCase(b[1]);
            }
        });
        return out;
    }

    private static boolean hasAppfilter(String path) {
        if (path == null) {
            return false;
        }
        ZipFile zip = null;
        try {
            zip = new ZipFile(path);
            return zip.getEntry("res/xml/appfilter.xml") != null
                    || zip.getEntry("assets/appfilter.xml") != null;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (zip != null) {
                try {
                    zip.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void showPacks(List<String[]> packs) {
        body.removeAllViews();
        packPkg = null;
        if (packs.isEmpty()) {
            status.setText("Иконпаки не найдены. Можно выбрать файл.");
            return;
        }
        status.setText("Иконпаки. Нажми, чтобы открыть все картинки пака.");
        for (int i = 0; i < packs.size(); i++) {
            final String pkg = packs.get(i)[0];
            final String label = packs.get(i)[1];
            Button b = Ui.button(this, label, false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPack(pkg, label);
                }
            });
            body.addView(b, Ui.matchWrap(6, this));
        }
    }

    private void openPack(final String pkg, final String label) {
        status.setText("Читаю «" + label + "»…");
        body.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String> names = listDrawables(pkg);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        drawables.clear();
                        drawables.addAll(names);
                        shown = 0;
                        packPkg = pkg;
                        status.setText(label + " — " + names.size() + " картинок");
                        renderFilter("");
                    }
                });
            }
        }).start();
    }

    private List<String> listDrawables(String pkg) {
        Set<String> names = new HashSet<String>();
        try {
            ApplicationInfo ai = getPackageManager().getPackageInfo(pkg, 0).applicationInfo;
            String path = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
            ZipFile zip = new ZipFile(path);
            try {
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    String n = en.nextElement().getName();
                    if (n == null || !n.startsWith("res/drawable")) {
                        continue;
                    }
                    int slash = n.lastIndexOf('/');
                    String file = slash >= 0 ? n.substring(slash + 1) : n;
                    String base = stripExt(file);
                    if (base.length() == 0 || base.indexOf('.') >= 0) {
                        continue;
                    }
                    names.add(base);
                }
            } finally {
                zip.close();
            }
        } catch (Throwable ignored) {
        }
        List<String> list = new ArrayList<String>(names);
        Collections.sort(list);
        return list;
    }

    private static String stripExt(String file) {
        if (file.endsWith(".9.png")) {
            return file.substring(0, file.length() - 6);
        }
        String[] ext = new String[]{".png", ".webp", ".jpg", ".jpeg", ".xml"};
        for (int i = 0; i < ext.length; i++) {
            if (file.endsWith(ext[i])) {
                return file.substring(0, file.length() - ext[i].length());
            }
        }
        return "";
    }

    private void renderFilter(String query) {
        body.removeAllViews();
        final String q = query == null ? "" : query.trim().toLowerCase();
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Поиск по имени картинки");
        search.setHintTextColor(Ui.MUTED);
        search.setTextColor(Ui.TEXT);
        search.setText(query);
        int hp = Ui.dp(this, 12);
        search.setPadding(hp, hp, hp, hp);
        search.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 12), Math.max(1, Ui.dp(this, 1)), Ui.STROKE));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                shown = 0;
                renderGrid(s == null ? "" : s.toString().trim().toLowerCase());
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        body.addView(search, Ui.matchWrap(4, this));
        Button back = Ui.button(this, "К списку паков", false);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadPacksAsync();
            }
        });
        body.addView(back, Ui.matchWrap(8, this));
        renderGrid(q);
    }

    private LinearLayout grid;

    private void renderGrid(String q) {
        if (grid != null) {
            body.removeView(grid);
        }
        grid = Ui.column(this);
        body.addView(grid);
        final List<String> match = new ArrayList<String>();
        for (int i = 0; i < drawables.size(); i++) {
            String n = drawables.get(i);
            if (q.length() > 0 && n.toLowerCase().indexOf(q) < 0) {
                continue;
            }
            if (q.length() == 0 && isHelper(n)) {
                continue;
            }
            match.add(n);
        }
        int limit = Math.min(match.size(), Math.max(shown, 80));
        shown = limit;
        Resources res = null;
        try {
            res = getPackageManager().getResourcesForApplication(packPkg);
        } catch (Throwable ignored) {
        }
        LinearLayout row = null;
        for (int i = 0; i < limit; i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, Ui.matchWrap(6, this));
            }
            row.addView(iconCell(res, match.get(i)));
        }
        if (limit < match.size()) {
            final int next = limit;
            Button more = Ui.button(this, "Ещё (" + (match.size() - limit) + ")", true);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    shown = next + 80;
                    renderFilter(q);
                }
            });
            grid.addView(more, Ui.matchWrap(8, this));
        }
        if (match.isEmpty()) {
            grid.addView(Ui.text(this, "Ничего не нашлось.", 14, Ui.MUTED));
        }
    }

    private static boolean isHelper(String name) {
        return name.startsWith("iconback") || name.startsWith("iconmask")
                || name.startsWith("iconupon") || name.startsWith("shader");
    }

    private View iconCell(Resources res, final String name) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        int size = Ui.dp(this, 56);
        Drawable d = null;
        if (res != null && packPkg != null) {
            int id = res.getIdentifier(name, "drawable", packPkg);
            if (id != 0) {
                try {
                    d = res.getDrawable(id, getTheme());
                } catch (Throwable ignored) {
                }
            }
        }
        if (d != null) {
            iv.setImageDrawable(d);
        }
        cell.addView(iv, new LinearLayout.LayoutParams(size, size));
        TextView lab = Ui.text(this, name, 9, Ui.MUTED);
        lab.setMaxLines(1);
        lab.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lab.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.addView(lab);
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishWith("pack", packPkg + "|" + name);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cell.setLayoutParams(lp);
        return cell;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_FILE || result != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        try {
            String name = "u" + Integer.toHexString(uri.toString().hashCode()) + ".png";
            IconFiles.saveUri(this, name, uri);
            finishWith("file", name);
        } catch (Throwable t) {
            status.setText("Не удалось прочитать файл.");
        }
    }

    static final class AppPick {
        String ref;
        String label;
        Drawable icon;
    }
}
