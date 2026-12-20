package ru.nickstokes215.folders1plus;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Настройки папок. Состав папок задаётся здесь: перетаскивания в самом меню нет.
 */
public class SettingsActivity extends Activity {

    private ConfigStore cfg;
    private LinearLayout folderBox;
    private LinearLayout columnBox;
    private Switch lockSwitch;
    private Switch iconSwitch;
    private LinearLayout scrimBox;
    private boolean updating;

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

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);

        LinearLayout page = Ui.column(this);
        Ui.padPage(page, this);

        TextView title = Ui.text(this, "Папки в меню", 26, Ui.TEXT);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        page.addView(title);

        TextView sub = Ui.text(this,
                "Папка встаёт в меню по своему названию, среди обычных приложений, а не отдельной кучей сверху. Буква берётся из имени папки.",
                14, Ui.MUTED);
        sub.setPadding(0, Ui.dp(this, 6), 0, 0);
        page.addView(sub);

        page.addView(Ui.label(this, "ПОВЕДЕНИЕ"));
        page.addView(hideCard());

        page.addView(Ui.label(this, "СЕТКА ВНУТРИ ПАПКИ"));
        TextView gridHelp = Ui.text(this,
                "Общая сетка для всех папок, если у конкретной не задана своя. Авто считает колонки по числу значков: одно приложение — одна, до четырёх — две, до девяти — три, до шестнадцати — четыре, дальше пять. Цифры 2–5 фиксируют колонки сразу для всех папок.",
                13, Ui.MUTED);
        page.addView(gridHelp);
        columnBox = new LinearLayout(this);
        columnBox.setOrientation(LinearLayout.HORIZONTAL);
        columnBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(columnBox, Ui.matchWrap());
        rebuildColumns();

        page.addView(Ui.label(this, "ПАПКИ"));
        folderBox = Ui.column(this);
        page.addView(folderBox, Ui.matchWrap());

        Button add = Ui.button(this, "Новая папка", true);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                FolderEditActivity.open(SettingsActivity.this, null);
            }
        });
        page.addView(add, Ui.matchWrap(12, this));

        page.addView(Ui.label(this, "ИКОНКИ И ИМЕНА"));
        TextView iconHelp = Ui.text(this,
                "Своя картинка папки задаётся в её настройках. Здесь можно заменить иконку и подпись любого приложения: файл, весь иконпак или значок другого уже установленного приложения. Новое имя видит только лаунчер, и по нему идёт алфавит. В системе, в «Недавних» и вне лаунчера остаётся прежнее.",
                13, Ui.MUTED);
        page.addView(iconHelp);
        Button icons = Ui.button(this, "Иконки и имена", false);
        icons.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AppIconsActivity.open(SettingsActivity.this);
            }
        });
        page.addView(icons, Ui.matchWrap(8, this));

        page.addView(Ui.label(this, "РАБОЧИЙ СТОЛ И МЕНЮ"));
        page.addView(lockCard());

        page.addView(Ui.label(this, "ФОН ЗА ПАПКОЙ"));
        page.addView(Ui.text(this,
                "Цвет заливки вокруг открытой карточки. Сама карточка остаётся плотной. «Нет» ничего не затемняет. Серый ближе к прежнему виду, дальше фон темнее, чёрный закрывает всё вокруг почти полностью.",
                13, Ui.MUTED));
        scrimBox = new LinearLayout(this);
        scrimBox.setOrientation(LinearLayout.HORIZONTAL);
        scrimBox.setPadding(0, Ui.dp(this, 8), 0, 0);
        page.addView(scrimBox, Ui.matchWrap());
        rebuildScrim();

        page.addView(Ui.label(this, "ИКОНКА МОДУЛЯ"));
        page.addView(iconCard());

        page.addView(Ui.label(this, "КАК ВКЛЮЧИТЬ"));
        TextView help = Ui.text(this,
                "1. LSPosed → Модули → включи «Папки в меню».\n"
                        + "2. Область действия: только Системный лаунчер (com.android.launcher). Другие приложения модуль не трогает.\n"
                        + "3. Кнопка внизу перезапускает лаунчер от root. Можно и вручную: принудительная остановка com.android.launcher.\n\n"
                        + "Состав и вложенные папки задаются здесь. В само меню перетаскивать пока нельзя: чужой тип ячейки и чужой setTag роняли лаунчер.\n"
                        + "Подписи «ниже» и «скрыть» меняют только имена внутри открытой папки. Имя папки в меню остаётся на месте. Заголовок открытой карточки можно поставить снизу или скрыть — это отдельно, в настройках этой папки.\n"
                        + "Долгое нажатие на значок внутри открытой папки вызывает штатное меню правки OnePlus. Пока замок закрыт, вместо этого всплывает замок.\n"
                        + "Своя иконка и своё имя — кнопки в папке и в «Иконки и имена». Своё имя участвует в алфавитной сортировке меню. В «Недавних» и вне лаунчера остаётся системное: модуль не выходит за его процесс.\n"
                        + "Размытие фона и анимация — в настройках конкретной папки. Карточка снова плотная. Оттенок фона вокруг — кружки выше.\n"
                        + "Замок на экране сам не висит. Он появляется только если удержать значок, пока защита включена. Удержи замок — правки открыты до следующей блокировки экрана.\n"
                        + "Несколько доков не делаю: подмена сетки лаунчера его роняет, а слой сверху — не подмена.\n"
                        + "Если в лаунчере алфавит, своё имя из модуля встаёт на свою букву. По частоте и по дате установки порядок приложений не ломается, папки всё равно встают по имени.\n"
                        + "Приложения рабочего профиля в списке выбора не показываются: их пользователь в этом списке не виден.",
                13, Ui.MUTED);
        page.addView(help);

        Button restart = Ui.button(this, "Перезапустить лаунчер", false);
        restart.setTextColor(Ui.DANGER);
        restart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restartLauncher();
            }
        });
        page.addView(restart, Ui.matchWrap(18, this));
        addFooter(page);

        scroll.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(Ui.centered(this, scroll));
    }

    /** Один блок внизу: раздел, имя с номером, ссылка, автор. По центру. */
    private void addFooter(LinearLayout page) {
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1)));
        lineLp.topMargin = Ui.dp(this, 28);
        lineLp.bottomMargin = Ui.dp(this, 8);
        page.addView(line, lineLp);

        LinearLayout card = Ui.column(this);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 16);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 16), Ui.dp(this, 1), Ui.LINE));

        TextView section = Ui.text(this, "О приложении", 13, Ui.MUTED);
        section.setGravity(Gravity.CENTER);
        card.addView(section, Ui.matchWrap());

        String version = "1.00";
        try {
            String fromPkg = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (fromPkg != null && fromPkg.length() > 0) {
                version = fromPkg;
            }
        } catch (Throwable ignored) {
        }
        TextView name = Ui.text(this, "Папки в меню · " + version, 16, Ui.TEXT);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(name, Ui.matchWrap());

        LinearLayout linkRow = new LinearLayout(this);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        linkRow.setGravity(Gravity.CENTER);
        linkRow.setPadding(0, Ui.dp(this, 6), 0, 0);
        TextView linkLabel = Ui.text(this, "Ссылка: ", 14, Ui.MUTED);
        linkLabel.setGravity(Gravity.CENTER);
        linkRow.addView(linkLabel);
        TextView github = Ui.text(this, "GitHub", 14, Ui.ACCENT);
        github.setGravity(Gravity.CENTER);
        github.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent open = new Intent("android.intent.action.VIEW");
                    open.setData(Uri.parse(
                            "https://github.com/nickstokes215/oneplus-launcher-folders"));
                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(open);
                } catch (Throwable ignored) {
                }
            }
        });
        linkRow.addView(github);
        card.addView(linkRow, Ui.matchWrap());

        TextView author = Ui.text(this, "Автор: Константин Смирнов", 14, Ui.MUTED);
        author.setGravity(Gravity.CENTER);
        author.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(author, Ui.matchWrap());

        LinearLayout.LayoutParams cardLp = Ui.matchWrap(8, this);
        page.addView(card, cardLp);
    }

    @Override
    protected void onResume() {
        super.onResume();
        cfg = ConfigStore.load(this);
        rebuildColumns();
        syncLock();
        syncIcon();
        rebuildScrim();
        fillFolders();
    }

    private View hideCard() {
        LinearLayout card = Ui.column(this);
        int p = Ui.dp(this, 14);
        card.setPadding(p, p, p, p);
        card.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 16), Ui.dp(this, 1), Ui.LINE));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = Ui.column(this);
        texts.addView(Ui.text(this, "Прятать приложения из меню", 16, Ui.TEXT));
        TextView hint = Ui.text(this,
                "Приложения, которые уже лежат в папке, пропадают из общего списка, чтобы не висеть дважды. Внутри папки они остаются. Поиск и подсказки их тоже не дублируют.",
                12, Ui.MUTED);
        hint.setPadding(0, Ui.dp(this, 2), Ui.dp(this, 8), 0);
        texts.addView(hint);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(texts, tp);

        final Switch sw = new Switch(this);
        sw.setChecked(cfg.hideMembers);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                cfg.hideMembers = isChecked;
                persist();
            }
        });
        row.addView(sw);
        card.addView(row);
        return card;
    }

    private void rebuildColumns() {
        if (columnBox == null) {
            return;
        }
        columnBox.removeAllViews();
        columnBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout auto = new LinearLayout(this);
        auto.setOrientation(LinearLayout.HORIZONTAL);
        addColumnChip(auto, "Авто", 0, 0);
        columnBox.addView(auto, Ui.matchWrap());
        LinearLayout nums = new LinearLayout(this);
        nums.setOrientation(LinearLayout.HORIZONTAL);
        nums.setPadding(0, Ui.dp(this, 6), 0, 0);
        addColumnChip(nums, "2", 2, 2);
        addColumnChip(nums, "3", 3, 3);
        addColumnChip(nums, "4", 4, 4);
        addColumnChip(nums, "5", 5, 5);
        columnBox.addView(nums, Ui.matchWrap());
    }

    private void addColumnChip(LinearLayout row, String caption, int glyph, final int value) {
        final boolean on = cfg.columns == value;
        View b = Ui.chip(this, caption, glyph, on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.rightMargin = Ui.dp(this, 6);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.columns = value;
                persist();
                rebuildColumns();
            }
        });
        row.addView(b, lp);
    }

    private void fillFolders() {
        folderBox.removeAllViews();
        if (cfg.folders.isEmpty()) {
            TextView empty = Ui.text(this,
                    "Папок пока нет. Новая появится в меню на букву своего названия, среди приложений, а не отдельной кучей сверху.",
                    14, Ui.MUTED);
            empty.setPadding(0, 0, 0, Ui.dp(this, 8));
            folderBox.addView(empty);
            return;
        }
        for (int i = 0; i < cfg.folders.size(); i++) {
            final ConfigStore.Folder f = cfg.folders.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            int p = Ui.dp(this, 14);
            card.setPadding(p, p, p, p);
            card.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 16), Ui.dp(this, 1), Ui.LINE));

            card.addView(Ui.text(this, f.name, 18, Ui.TEXT));
            String grid;
            if (f.columns < 0) {
                grid = "сетка: как в общих";
            } else if (f.columns == 0) {
                grid = "сетка: авто";
            } else {
                grid = "сетка: " + f.columns;
            }
            String parent = cfg.parentName(f.id);
            String place = parent == null ? "в меню" : "внутри «" + parent + "»";
            int nested = 0;
            for (int n = 0; n < f.entries.size(); n++) {
                if (ConfigStore.isFolder(f.entries.get(n))) {
                    nested++;
                }
            }
            String extra = nested > 0 ? ", вложенных папок: " + nested : "";
            String labelNote = f.labelMode == 1 ? " · имена внутри ниже" : (f.labelMode == 2 ? " · имена внутри скрыты" : "");
            String titleNote = f.titlePos == 1 ? " · заголовок снизу" : (f.titlePos == 2 ? " · заголовок скрыт" : "");
            String blurNote = f.blur > 0 ? " · размытие " + f.blur : "";
            String animNote = f.anim == 0 ? "" : " · анимация " + (f.anim + 1);
            String speedNote = "";
            if (f.animSpeed == 1) {
                speedNote = " · быстро";
            } else if (f.animSpeed == 2) {
                speedNote = " · плавно";
            } else if (f.animSpeed == 3) {
                speedNote = " · медленно";
            } else if (f.animSpeed == 4) {
                speedNote = " · без движения";
            }
            TextView meta = Ui.text(this, countApps(f.apps.size()) + extra + " · " + grid + " · " + place
                    + labelNote + titleNote + blurNote + animNote + speedNote, 13, Ui.MUTED);
            meta.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
            card.addView(meta);

            LinearLayout buttons = new LinearLayout(this);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            Button edit = Ui.button(this, "Изменить", false);
            edit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FolderEditActivity.open(SettingsActivity.this, f.id);
                }
            });
            Button del = Ui.button(this, "Удалить", false);
            del.setTextColor(Ui.DANGER);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDelete(f);
                }
            });
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ep.rightMargin = Ui.dp(this, 8);
            buttons.addView(edit, ep);
            buttons.addView(del, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(buttons);

            LinearLayout.LayoutParams cp = Ui.matchWrap(8, this);
            folderBox.addView(card, cp);
        }
    }

    private void confirmDelete(final ConfigStore.Folder folder) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить «" + folder.name + "»?")
                .setMessage("Приложения останутся в меню, просто без этой папки.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        cfg.folders.remove(folder);
                        String token = "f:" + folder.id;
                        for (int i = 0; i < cfg.folders.size(); i++) {
                            ConfigStore.Folder other = cfg.folders.get(i);
                            if (!other.entries.contains(token)) {
                                continue;
                            }
                            List<String> next = new ArrayList<String>();
                            for (int j = 0; j < other.entries.size(); j++) {
                                if (!token.equals(other.entries.get(j))) {
                                    next.add(other.entries.get(j));
                                }
                            }
                            other.setEntries(next);
                        }
                        persist();
                        fillFolders();
                    }
                })
                .show();
    }

    private View lockCard() {
        LinearLayout card = Ui.column(this);
        int p = Ui.dp(this, 14);
        card.setPadding(p, p, p, p);
        card.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 16), Ui.dp(this, 1), Ui.LINE));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = Ui.column(this);
        texts.addView(Ui.text(this, "Заблокировать стол и меню", 16, Ui.TEXT));
        TextView hint = Ui.text(this,
                "Пока включено, долгое нажатие не двигает значки на столе и в меню. Постоянного замка на экране нет: он появляется только у того значка, который удержали. Удержи сам замок — правки открыты до следующей блокировки экрана.",
                12, Ui.MUTED);
        hint.setPadding(0, Ui.dp(this, 2), Ui.dp(this, 8), 0);
        texts.addView(hint);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        lockSwitch = new Switch(this);
        lockSwitch.setChecked(cfg.lockDesktop);
        lockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updating) {
                    return;
                }
                cfg.lockDesktop = isChecked;
                persist();
            }
        });
        row.addView(lockSwitch);
        card.addView(row);
        return card;
    }

    /** Значок «Папки в меню» в меню приложений. Сам экран из LSPosed остаётся. */
    private View iconCard() {
        LinearLayout card = Ui.column(this);
        int p = Ui.dp(this, 14);
        card.setPadding(p, p, p, p);
        card.setBackground(Ui.plate(Ui.CARD, Ui.dp(this, 16), Ui.dp(this, 1), Ui.LINE));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = Ui.column(this);
        texts.addView(Ui.text(this, "Отображать иконку", 16, Ui.TEXT));
        TextView hint = Ui.text(this,
                "Включено — значок есть в меню приложений. Выключено — значка нет, этот экран открывается из LSPosed. Лаунчер перезапустится сразу после переключения.",
                12, Ui.MUTED);
        hint.setPadding(0, Ui.dp(this, 2), Ui.dp(this, 8), 0);
        texts.addView(hint);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        iconSwitch = new Switch(this);
        iconSwitch.setChecked(iconShown());
        iconSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (updating) {
                    return;
                }
                applyIcon(isChecked);
            }
        });
        row.addView(iconSwitch);
        card.addView(row);
        return card;
    }

    private ComponentName iconAlias() {
        return new ComponentName(getPackageName(), getPackageName() + ".LauncherIcon");
    }

    /**
     * Состояние компонента. 0 — как в манифесте (алиас включён), 1 — включён, 2 — выключен.
     * Методы PackageManager зовутся отражением: в сборке нет полного каркаса Android.
     */
    private boolean iconShown() {
        try {
            Object pm = getPackageManager();
            Object state = pm.getClass()
                    .getMethod("getComponentEnabledSetting", ComponentName.class)
                    .invoke(pm, iconAlias());
            int n = ((Integer) state).intValue();
            return n == 0 || n == 1;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private void applyIcon(boolean show) {
        try {
            Object pm = getPackageManager();
            pm.getClass()
                    .getMethod("setComponentEnabledSetting", ComponentName.class, int.class, int.class)
                    .invoke(pm, iconAlias(), show ? 1 : 2, 1);
        } catch (Throwable t) {
            syncIcon();
            String why = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            new AlertDialog.Builder(this)
                    .setTitle("Не вышло")
                    .setMessage("Не удалось переключить значок. " + why)
                    .setPositiveButton("Понятно", null)
                    .show();
            return;
        }
        cfg.showIcon = show;
        persist();
        restartLauncher();
    }

    private void syncIcon() {
        if (iconSwitch == null) {
            return;
        }
        updating = true;
        boolean shown = iconShown();
        iconSwitch.setChecked(shown);
        updating = false;
        if (cfg != null && cfg.showIcon != shown) {
            cfg.showIcon = shown;
            persist();
        }
    }

    private void rebuildScrim() {
        if (scrimBox == null || cfg == null) {
            return;
        }
        scrimBox.removeAllViews();
        addScrim(0, Ui.CARD, "Нет");
        addScrim(1, 0xFFC5C8CE, "Светлый");
        addScrim(2, 0xFF6E6E6E, "Серый");
        addScrim(3, 0xFF2A2C33, "Тёмный");
        addScrim(4, 0xFF000000, "Чёрный");
    }

    private void addScrim(final int value, int fill, String caption) {
        boolean on = cfg.scrim == value;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout ring = new FrameLayout(this);
        ring.setBackground(Ui.round(on ? Ui.ACCENT : 0x00000000, Ui.dp(this, 20)));
        android.view.View dot = new android.view.View(this);
        dot.setBackground(Ui.round(fill, Ui.dp(this, 16)));
        int s = Ui.dp(this, 28);
        FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(s, s);
        dp.gravity = Gravity.CENTER;
        int pad = Ui.dp(this, 4);
        ring.setPadding(pad, pad, pad, pad);
        ring.addView(dot, dp);
        col.addView(ring, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView cap = Ui.text(this, caption, 10, on ? Ui.TEXT : Ui.MUTED);
        cap.setGravity(Gravity.CENTER_HORIZONTAL);
        cap.setPadding(0, Ui.dp(this, 4), 0, 0);
        col.addView(cap);
        col.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.scrim = value;
                persist();
                rebuildScrim();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(lp);
        scrimBox.addView(col);
    }

    private void syncLock() {
        if (lockSwitch == null) {
            return;
        }
        updating = true;
        lockSwitch.setChecked(cfg.lockDesktop);
        updating = false;
    }

    private void restartLauncher() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String fail;
                try {
                    Process process = Runtime.getRuntime().exec(new String[]{
                            "su", "-c",
                            "am force-stop com.android.launcher; am start -a android.intent.action.MAIN -c android.intent.category.HOME"
                    });
                    int code = process.waitFor();
                    fail = code == 0 ? null : "su завершился с кодом " + code;
                } catch (Throwable t) {
                    final String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showRestartFail(msg);
                        }
                    });
                    return;
                }
                if (fail != null) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showRestartFail(fail);
                        }
                    });
                }
            }
        }).start();
    }

    private void showRestartFail(String why) {
        new AlertDialog.Builder(this)
                .setTitle("Не вышло")
                .setMessage("Нет доступа к root или su недоступен. " + why
                        + "\n\nОстанови лаунчер вручную: Настройки → Приложения → Системный лаунчер → Остановить.")
                .setPositiveButton("Понятно", null)
                .show();
    }

    private void persist() {
        ConfigStore.save(this, cfg);
        getContentResolver().notifyChange(ConfigStore.URI, null);
    }

    static String countApps(int n) {
        int n10 = n % 10;
        int n100 = n % 100;
        String w;
        if (n10 == 1 && n100 != 11) {
            w = "приложение";
        } else if (n10 >= 2 && n10 <= 4 && (n100 < 12 || n100 > 14)) {
            w = "приложения";
        } else {
            w = "приложений";
        }
        return n + " " + w;
    }
}
