package ru.nickstokes215.folders1plus;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import java.io.InputStream;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodHook.MethodHookParam;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Папки в меню приложений OnePlus Launcher 15.8.24.
 * viewType 3: бит 3 & VIEW_TYPE_MASK_ICON даёт одну ячейку сетки,
 * но штатный onCreateViewHolder на этот тип кидает исключение — поэтому перехватываем его раньше.
 */
public final class DrawerHooks {

    static final int VIEW_FOLDER = 3;
    static final int MASK_ICON = 99586;
    static final int MASK_DIVIDER = 4112;

    private static ClassLoader cl;
    private static boolean viewsHooked;
    private static boolean versionChecked;
    private static boolean versionOk = true;
    private static boolean observerRegistered;

    private static final ThreadLocal<Boolean> SKIP_NOTIFY = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };
    private static final ThreadLocal<Boolean> SWALLOWED = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };
    private static final ThreadLocal<Object> CURRENT_LIST = new ThreadLocal<Object>();
    private static final ThreadLocal<Boolean> BUSY = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };

    private static WeakReference<Object> listRef = new WeakReference<Object>(null);
    private static volatile ConfigStore config = new ConfigStore();
    private static volatile String configJson = "";
    private static volatile boolean configDirty = true;
    private static volatile Map<String, Object> appMap = new HashMap<String, Object>();
    private static volatile Context activity;
    private static WeakReference<Dialog> openDialog = new WeakReference<Dialog>(null);
    private static final List<Dialog> openDialogs = new ArrayList<Dialog>();
    private static volatile long suppressRefreshUntil;
    private static final Map<String, Bitmap> fileBitmaps = new HashMap<String, Bitmap>();
    /** Не кладём это в View.setTag: лаунчер кастует тег к ItemInfo и падает при возврате в меню. */
    private static final Map<View, CellTag> cellTags = new WeakHashMap<View, CellTag>();
    /** Временное снятие замка до ACTION_SCREEN_OFF. */
    private static volatile boolean tempUnlocked;
    private static boolean screenRegistered;
    /** Замок только на время долгого нажатия, не висит на экране. */
    private static Dialog lockPopup;

    private static Object comparator;
    private static Class<?> orderIface;
    private static Object sortUtils;
    private static boolean sortReady;
    private static boolean sortTried;
    private static boolean exportDevice;
    private static int cachedCellHeight;

    private DrawerHooks() {
    }

    static void install(ClassLoader loader) {
        cl = loader;
        XposedHelpers.findAndHookMethod(
                "com.android.launcher3.allapps.AlphabeticalAppsList",
                loader,
                "updateAdapterItems",
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(BUSY.get())) {
                            return;
                        }
                        CURRENT_LIST.set(param.thisObject);
                        SKIP_NOTIFY.set(Boolean.TRUE);
                        SWALLOWED.set(Boolean.FALSE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(BUSY.get())) {
                            return;
                        }
                        BUSY.set(Boolean.TRUE);
                        SKIP_NOTIFY.set(Boolean.FALSE);
                        boolean swallowed = Boolean.TRUE.equals(SWALLOWED.get());
                        SWALLOWED.set(Boolean.FALSE);
                        boolean changed = false;
                        try {
                            if (param.getThrowable() == null && versionAllowed(param.thisObject)) {
                                changed = inject(param.thisObject);
                            }
                        } catch (Throwable t) {
                            log(t);
                        }
                        if (swallowed || changed) {
                            try {
                                Object adapter = XposedHelpers.getObjectField(param.thisObject, "mAdapter");
                                if (adapter != null) {
                                    XposedHelpers.callMethod(adapter, "notifyDataSetChanged");
                                }
                            } catch (Throwable t) {
                                log(t);
                            }
                        }
                        CURRENT_LIST.remove();
                        BUSY.set(Boolean.FALSE);
                    }
                });

        try {
            XposedHelpers.findAndHookMethod(
                    "androidx.recyclerview.widget.RecyclerView$Adapter",
                    loader,
                    "notifyDataSetChanged",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!Boolean.TRUE.equals(SKIP_NOTIFY.get())) {
                                return;
                            }
                            Object list = CURRENT_LIST.get();
                            if (list == null) {
                                return;
                            }
                            Object apps;
                            try {
                                apps = XposedHelpers.getObjectField(param.thisObject, "mApps");
                            } catch (Throwable ignored) {
                                return;
                            }
                            if (apps == list) {
                                SWALLOWED.set(Boolean.TRUE);
                                param.setResult(null);
                            }
                        }
                    });
        } catch (Throwable t) {
            log("notify hook failed, будет второй проход перерисовки");
            log(t);
        }

        // Пересборка меню только если конфиг реально изменился. Иначе возврат из приложения
        // по «Назад» ломает лаунчер посреди анимации.
        try {
            XposedHelpers.findAndHookMethod("android.app.Activity", loader, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof Activity)) {
                        return;
                    }
                    if (!"com.android.launcher.Launcher".equals(param.thisObject.getClass().getName())) {
                        return;
                    }
                    activity = (Context) param.thisObject;
                    ensureScreenReceiver(activity);
                    if (configDirty) {
                        requestRefresh();
                    }
                }
            });
        } catch (Throwable t) {
            log(t);
        }
        try {
            XposedHelpers.findAndHookMethod("android.app.Activity", loader, "onPause", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (activity != null && param.thisObject == activity) {
                        dismissDialogs();
                    }
                }
            });
        } catch (Throwable t) {
            log(t);
        }

        try {
            Class<?> vh = XposedHelpers.findClass(
                    "com.android.launcher3.allapps.BaseAllAppsAdapter$ViewHolder", loader);
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.allapps.OplusAllAppsGridAdapter",
                    loader,
                    "onCreateViewHolder",
                    ViewGroup.class,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            int type = (Integer) param.args[1];
                            if (type != VIEW_FOLDER) {
                                return;
                            }
                            try {
                                ViewGroup parent = (ViewGroup) param.args[0];
                                View cell = createCell(parent.getContext(), param.thisObject);
                                Object holder = XposedHelpers.newInstance(vh, cell);
                                try {
                                    XposedHelpers.callMethod(holder, "createAnimation");
                                } catch (Throwable ignored) {
                                }
                                param.setResult(holder);
                            } catch (Throwable t) {
                                log(t);
                                View fallback = new View(((ViewGroup) param.args[0]).getContext());
                                try {
                                    param.setResult(XposedHelpers.newInstance(vh, fallback));
                                } catch (Throwable t2) {
                                    log(t2);
                                }
                            }
                        }
                    });
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.allapps.OplusAllAppsGridAdapter",
                    loader,
                    "onBindViewHolder",
                    vh,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object holder = param.args[0];
                            int type;
                            try {
                                type = (Integer) XposedHelpers.callMethod(holder, "getItemViewType");
                            } catch (Throwable t) {
                                return;
                            }
                            if (type != VIEW_FOLDER) {
                                return;
                            }
                            param.setResult(null);
                            try {
                                int pos = (Integer) param.args[1];
                                bindCell(param.thisObject, holder, pos);
                            } catch (Throwable t) {
                                log(t);
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.getThrowable() != null) {
                                return;
                            }
                            try {
                                Object holder = param.args[0];
                                int type = (Integer) XposedHelpers.callMethod(holder, "getItemViewType");
                                View itemView = (View) XposedHelpers.getObjectField(holder, "itemView");
                                paintCustomIcon(itemView, type);
                                paintCustomName(itemView);
                            } catch (Throwable t) {
                                log(t);
                            }
                        }
                    });
            viewsHooked = true;
            log("view hooks ok");
        } catch (Throwable t) {
            viewsHooked = false;
            log("view hooks failed, папки не будут добавлены");
            log(t);
        }
        hookBubbleIcons();
        hookDesktopLock(loader);
    }

    /** Долгое нажатие на столе и в меню приложений. */
    private static void hookDesktopLock(ClassLoader loader) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.touch.ItemLongClickListener",
                    loader,
                    "onWorkspaceItemLongClick",
                    View.class,
                    eatLongClick());
        } catch (Throwable t) {
            log("хук долгого нажатия на столе не встал");
            log(t);
        }
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.touch.ItemLongClickListener",
                    loader,
                    "onAllAppsItemLongClick",
                    View.class,
                    eatLongClick());
        } catch (Throwable t) {
            log("хук долгого нажатия в меню не встал");
            log(t);
        }
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.touch.WorkspaceTouchListener",
                    loader,
                    "onLongPress",
                    android.view.MotionEvent.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!editsLocked(null)) {
                                return;
                            }
                            param.setResult(null);
                        }
                    });
        } catch (Throwable t) {
            log("хук пустого места на столе не встал");
            log(t);
        }
    }

    private static XC_MethodHook eatLongClick() {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!editsLocked(param.args[0])) {
                    return;
                }
                param.setResult(Boolean.TRUE);
                if (!(param.args[0] instanceof View)) {
                    return;
                }
                final View pressed = (View) param.args[0];
                pressed.post(new Runnable() {
                    @Override
                    public void run() {
                        showLockPopup(pressed);
                    }
                });
            }
        };
    }

    private static boolean editsLocked(Object view) {
        try {
            if (tempUnlocked) {
                return false;
            }
            if ((config == null || configDirty) && view instanceof View) {
                configFor(((View) view).getContext());
            }
            return config != null && config.lockDesktop;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void ensureScreenReceiver(Context ctx) {
        if (screenRegistered || ctx == null) {
            return;
        }
        screenRegistered = true;
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                tempUnlocked = false;
                dismissLockPopup();
            }
        };
        final IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        Context reg = ctx;
        try {
            Context app = ctx.getApplicationContext();
            if (app != null) {
                reg = app;
            }
        } catch (Throwable ignored) {
        }
        final Context target = reg;
        try {
            // RECEIVER_NOT_EXPORTED = 4, нужен на targetSdk 34. На старых прошивках метод без флага.
            java.lang.reflect.Method flagged = Context.class.getMethod(
                    "registerReceiver", BroadcastReceiver.class, IntentFilter.class, int.class);
            flagged.invoke(target, receiver, filter, Integer.valueOf(4));
        } catch (Throwable t) {
            try {
                target.registerReceiver(receiver, filter);
            } catch (Throwable t2) {
                screenRegistered = false;
                log(t2);
            }
        }
    }

    /** Замок всплывает у того значка, который удержали. Сам по себе на экране не висит. */
    private static void showLockPopup(final View anchor) {
        if (anchor == null) {
            return;
        }
        try {
            dismissLockPopup();
            Context ctx = activity instanceof Activity ? activity : anchor.getContext();
            int theme = 0;
            try {
                theme = ctx.getResources().getIdentifier("Theme.Translucent.NoTitleBar", "style", "android");
            } catch (Throwable ignored) {
            }
            final Dialog dialog = theme == 0 ? new Dialog(ctx) : new Dialog(ctx, theme);
            lockPopup = dialog;
            openDialogs.add(dialog);
            FrameLayout root = new FrameLayout(ctx);
            root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismissLockPopup();
                }
            });
            LockGlyph glyph = new LockGlyph(ctx);
            glyph.setOpen(false);
            int size = dp(ctx, 72);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
            lp.gravity = Gravity.TOP | Gravity.START;
            int[] loc = new int[2];
            try {
                anchor.getLocationOnScreen(loc);
            } catch (Throwable ignored) {
            }
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
            int left = loc[0] + Math.max(anchor.getWidth(), 0) / 2 - size / 2;
            int top = loc[1] - size - dp(ctx, 10);
            if (top < dp(ctx, 28)) {
                top = loc[1] + Math.max(anchor.getHeight(), 0) + dp(ctx, 8);
            }
            int margin = dp(ctx, 8);
            if (left < margin) {
                left = margin;
            }
            if (left > screenW - size - margin) {
                left = Math.max(margin, screenW - size - margin);
            }
            if (top > screenH - size - margin) {
                top = Math.max(margin, screenH - size - margin);
            }
            lp.leftMargin = left;
            lp.topMargin = top;
            glyph.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Toast.makeText(v.getContext(),
                            "Удержи замок, чтобы править до следующей блокировки экрана",
                            Toast.LENGTH_SHORT).show();
                }
            });
            glyph.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    tempUnlocked = true;
                    dismissLockPopup();
                    Toast.makeText(v.getContext(),
                            "Можно двигать и править до следующей блокировки экрана",
                            Toast.LENGTH_SHORT).show();
                    return true;
                }
            });
            root.addView(glyph, lp);
            dialog.setContentView(root);
            dialog.setCanceledOnTouchOutside(true);
            try {
                android.view.Window w = dialog.getWindow();
                if (w != null) {
                    w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                    w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
                    w.setDimAmount(0.12f);
                }
            } catch (Throwable ignored) {
            }
            dialog.show();
        } catch (Throwable t) {
            log(t);
        }
    }

    private static void dismissLockPopup() {
        Dialog dialog = lockPopup;
        lockPopup = null;
        if (dialog == null) {
            return;
        }
        openDialogs.remove(dialog);
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    /** Своя иконка и в меню, и на рабочем столе: BubbleTextView сам спрашивает drawable. */
    private static void hookBubbleIcons() {
        XC_MethodHook swap = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (!(param.thisObject instanceof View) || param.args == null || param.args.length == 0) {
                        return;
                    }
                    View view = (View) param.thisObject;
                    if (configDirty || config == null) {
                        loadConfig(view.getContext());
                    }
                    if (config == null || config.appIcons.isEmpty()) {
                        return;
                    }
                    String key = keyOfInfo(view.getContext(), view.getTag());
                    if (key == null) {
                        return;
                    }
                    Drawable custom = customDrawable(view.getContext(), config.appIcons.get(key));
                    if (custom != null) {
                        param.args[0] = custom;
                    }
                } catch (Throwable t) {
                    log(t);
                }
            }
        };
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.BubbleTextView", cl, "setIcon", Drawable.class, swap);
        } catch (Throwable t) {
            log("setIcon hook failed");
            log(t);
        }
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.BubbleTextView", cl, "applyCompoundDrawables", Drawable.class, swap);
        } catch (Throwable t) {
            log("applyCompoundDrawables hook failed");
            log(t);
        }
        hookCustomNames();
    }

    /** Своё имя из настроек модуля. Не системное переименование. */
    private static void hookCustomNames() {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.BubbleTextView", cl, "setText", CharSequence.class, nameHook());
        } catch (Throwable t) {
            log("setText hook failed");
            log(t);
        }
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.OplusBubbleTextView", cl, "setText", CharSequence.class, nameHook());
        } catch (Throwable t) {
            log("oplus setText hook failed");
            log(t);
        }
        try {
            Class<?> buffer = XposedHelpers.findClass("android.widget.TextView$BufferType", cl);
            XposedHelpers.findAndHookMethod(
                    "com.android.launcher3.BubbleTextView", cl, "setText", CharSequence.class, buffer, nameHook());
            try {
                XposedHelpers.findAndHookMethod(
                        "com.android.launcher3.OplusBubbleTextView", cl, "setText",
                        CharSequence.class, buffer, nameHook());
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            log("setText buffer hook failed");
            log(t);
        }
    }

    private static XC_MethodHook nameHook() {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (!(param.thisObject instanceof View) || param.args == null || param.args.length == 0) {
                        return;
                    }
                    if (!(param.args[0] instanceof CharSequence)) {
                        return;
                    }
                    View view = (View) param.thisObject;
                    if (configDirty || config == null) {
                        loadConfig(view.getContext());
                    }
                    if (config == null || config.appNames.isEmpty()) {
                        return;
                    }
                    String key = keyOfInfo(view.getContext(), view.getTag());
                    if (key == null) {
                        return;
                    }
                    String custom = config.appNames.get(key);
                    if (custom == null || custom.trim().length() == 0) {
                        return;
                    }
                    param.args[0] = custom;
                } catch (Throwable t) {
                    log(t);
                }
            }
        };
    }

    private static String keyOfInfo(Context ctx, Object info) {
        if (info == null) {
            return null;
        }
        String direct = keyOf(ctx, info);
        if (direct != null) {
            return direct;
        }
        try {
            ComponentName cn = (ComponentName) XposedHelpers.callMethod(info, "getTargetComponent");
            if (cn == null) {
                return null;
            }
            long serial = 0L;
            Object user = XposedHelpers.getObjectField(info, "user");
            if (user instanceof UserHandle) {
                UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
                if (um != null) {
                    serial = um.getSerialNumberForUser((UserHandle) user);
                }
            }
            return cn.flattenToString() + "#" + serial;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean versionAllowed(Object list) {
        if (versionChecked) {
            return versionOk;
        }
        versionChecked = true;
        try {
            Context ctx = (Context) XposedHelpers.getObjectField(list, "mActivityContext");
            String vn = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            versionOk = vn != null && vn.startsWith("15.8.24");
            log("launcher " + vn + " supported=" + versionOk);
        } catch (Throwable t) {
            versionOk = true;
            log(t);
        }
        return versionOk;
    }

    /** true, если список ячеек изменили и его надо перерисовать. */
    private static boolean inject(Object list) {
        if (!viewsHooked) {
            return false;
        }
        if (inSearch(list)) {
            return false;
        }
        Context ctx;
        try {
            ctx = (Context) XposedHelpers.getObjectField(list, "mActivityContext");
        } catch (Throwable t) {
            return false;
        }
        activity = ctx;
        listRef = new WeakReference<Object>(list);
        ensureObserver(ctx);

        List items;
        try {
            items = (List) XposedHelpers.getObjectField(list, "mAdapterItems");
        } catch (Throwable t) {
            return false;
        }
        if (items == null || items.isEmpty() || !whitelist(items)) {
            return false;
        }
        if (!hasType(items, 2)) {
            return false;
        }

        ConfigStore cfg = loadConfig(ctx);
        config = cfg;

        Map<String, Object> map = indexApps(ctx, list);
        appMap = map;
        Set<String> hidden = new HashSet<String>();
        if (cfg.hideMembers) {
            for (int i = 0; i < cfg.folders.size(); i++) {
                hidden.addAll(cfg.folders.get(i).apps);
            }
        }
        List<ConfigStore.Folder> folders = new ArrayList<ConfigStore.Folder>(cfg.roots());
        if (folders.isEmpty() && hidden.isEmpty()) {
            return false;
        }

        ensureSort();
        List<Node> seq = new ArrayList<Node>();
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            if (viewType(item) != 2) {
                continue;
            }
            Object info = XposedHelpers.getObjectField(item, "itemInfo");
            String key = info == null ? null : keyOf(ctx, info);
            if (key != null && hidden.contains(key)) {
                continue;
            }
            Node node = new Node();
            node.item = item;
            node.title = info == null ? "" : displayTitle(ctx, info);
            node.section = stringField(item, "sectionName");
            seq.add(node);
        }

        int sortRule = drawerSortRule(ctx);
        if (sortRule == 0) {
            sortAppsByTitle(seq);
        }
        final boolean alpha = sortRule == 0;

        sortFolders(folders);
        for (int f = 0; f < folders.size(); f++) {
            ConfigStore.Folder folder = folders.get(f);
            if (folder.name == null || folder.name.trim().length() == 0) {
                folder.name = "Папка";
            }
            int at = seq.size();
            for (int i = 0; i < seq.size(); i++) {
                Node n = seq.get(i);
                int cmp;
                if (n.folder != null) {
                    cmp = compareNames(folder.name, n.folder.name);
                } else if (alpha) {
                    cmp = compareNames(folder.name, n.title);
                } else {
                    cmp = compareToApp(folder.name, n);
                }
                if (cmp <= 0) {
                    at = i;
                    break;
                }
            }
            Node added = new Node();
            added.folder = folder;
            added.title = folder.name;
            added.section = sectionOf(folder.name);
            seq.add(at, added);
        }

        List rebuilt = new ArrayList();
        boolean placed = false;
        boolean keptPrediction = false;
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            int vt = viewType(item);
            if (vt == 2) {
                if (!placed) {
                    for (int n = 0; n < seq.size(); n++) {
                        Node node = seq.get(n);
                        if (node.folder != null) {
                            rebuilt.add(newFolderItem(node.folder));
                        } else {
                            rebuilt.add(node.item);
                        }
                    }
                    placed = true;
                }
                continue;
            }
            if (vt == 256 && cfg.hideMembers) {
                Object info = XposedHelpers.getObjectField(item, "itemInfo");
                String key = info == null ? null : keyOf(ctx, info);
                if (key != null && hidden.contains(key)) {
                    continue;
                }
            }
            if (vt == 256) {
                keptPrediction = true;
            }
            rebuilt.add(item);
        }
        if (!keptPrediction) {
            for (int i = rebuilt.size() - 1; i >= 0; i--) {
                if (viewType(rebuilt.get(i)) == Integer.MIN_VALUE) {
                    rebuilt.remove(i);
                }
            }
        }

        items.clear();
        items.addAll(rebuilt);
        for (int i = 0; i < items.size(); i++) {
            XposedHelpers.setIntField(items.get(i), "position", i);
        }
        recomputeRows(list, items);
        rebuildSections(list, items);
        invalidateSpans(list);
        return true;
    }

    private static boolean inSearch(Object list) {
        try {
            if ((Boolean) XposedHelpers.callMethod(list, "inSearch")) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if ((Boolean) XposedHelpers.callMethod(list, "hasFilter")) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            List search = (List) XposedHelpers.getObjectField(list, "mSearchResults");
            if (search != null && !search.isEmpty()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean whitelist(List items) {
        for (int i = 0; i < items.size(); i++) {
            int vt = viewType(items.get(i));
            if (vt == Integer.MIN_VALUE || vt == 2 || vt == 3 || vt == 4 || vt == 8 || vt == 16
                    || vt == 32 || vt == 128 || vt == 256 || vt == 512 || vt == 1024
                    || vt == 2048 || vt == 4096 || vt == 8192 || vt == 16384
                    || vt == 32768 || vt == 65536 || vt == 131072) {
                continue;
            }
            return false;
        }
        return true;
    }

    private static boolean hasType(List items, int type) {
        for (int i = 0; i < items.size(); i++) {
            if (viewType(items.get(i)) == type) {
                return true;
            }
        }
        return false;
    }

    private static Object newFolderItem(ConfigStore.Folder folder) {
        Class<?> itemCl = XposedHelpers.findClass(
                "com.android.launcher3.allapps.BaseAllAppsAdapter$AdapterItem", cl);
        Object item = XposedHelpers.newInstance(itemCl, Integer.valueOf(VIEW_FOLDER));
        XposedHelpers.setIntField(item, "viewType", VIEW_FOLDER);
        XposedHelpers.setObjectField(item, "sectionName", "\u0001" + folder.id);
        return item;
    }

    private static void recomputeRows(Object list, List items) {
        int per;
        try {
            per = XposedHelpers.getIntField(list, "mNumAppsPerRowAllApps");
        } catch (Throwable t) {
            return;
        }
        if (per <= 0) {
            return;
        }
        int row = -1;
        int inRow = 0;
        int rowApp = 0;
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            XposedHelpers.setIntField(item, "rowIndex", 0);
            XposedHelpers.setIntField(item, "rowAppIndex", 0);
            int vt = viewType(item);
            if ((vt & MASK_DIVIDER) != 0) {
                inRow = 0;
            } else if ((vt & MASK_ICON) != 0) {
                if (inRow % per == 0) {
                    row++;
                    rowApp = 0;
                }
                XposedHelpers.setIntField(item, "rowIndex", row);
                XposedHelpers.setIntField(item, "rowAppIndex", rowApp);
                inRow++;
                rowApp++;
            }
        }
        try {
            XposedHelpers.setIntField(list, "mNumAppRowsInAdapter", row + 1);
        } catch (Throwable ignored) {
        }
    }

    private static void rebuildSections(Object list, List items) {
        try {
            List sections = (List) XposedHelpers.getObjectField(list, "mFastScrollerSections");
            Class<?> infoCl = XposedHelpers.findClass(
                    "com.android.launcher3.allapps.AlphabeticalAppsList$FastScrollSectionInfo", cl);
            List fresh = new ArrayList();
            String prev = null;
            for (int i = 0; i < items.size(); i++) {
                Object item = items.get(i);
                int vt = viewType(item);
                String sec = null;
                if (vt == 2) {
                    sec = stringField(item, "sectionName");
                } else if (vt == VIEW_FOLDER) {
                    String raw = stringField(item, "sectionName");
                    String id = raw != null && raw.startsWith("\u0001") ? raw.substring(1) : raw;
                    ConfigStore.Folder folder = config.find(id);
                    sec = sectionOf(folder == null ? "" : folder.name);
                }
                if (sec == null || sec.equals(prev)) {
                    continue;
                }
                Object info = XposedHelpers.newInstance(infoCl, sec, Integer.valueOf(i));
                try {
                    XposedHelpers.setObjectField(info, "fastScrollToItem", item);
                } catch (Throwable ignored) {
                }
                fresh.add(info);
                prev = sec;
            }
            sections.clear();
            sections.addAll(fresh);
        } catch (Throwable t) {
            log(t);
        }
    }

    private static void invalidateSpans(Object list) {
        try {
            Object adapter = XposedHelpers.getObjectField(list, "mAdapter");
            if (adapter == null) {
                return;
            }
            Object glm = XposedHelpers.getObjectField(adapter, "mGridLayoutMgr");
            if (glm == null) {
                return;
            }
            Object lookup = XposedHelpers.callMethod(glm, "getSpanSizeLookup");
            if (lookup != null) {
                XposedHelpers.callMethod(lookup, "invalidateSpanIndexCache");
            }
        } catch (Throwable t) {
            log(t);
        }
    }

    private static Map<String, Object> indexApps(Context ctx, Object list) {
        Map<String, Object> map = new HashMap<String, Object>();
        try {
            List apps = (List) XposedHelpers.getObjectField(list, "mApps");
            if (apps == null) {
                return map;
            }
            for (int i = 0; i < apps.size(); i++) {
                Object app = apps.get(i);
                String key = keyOf(ctx, app);
                if (key != null) {
                    map.put(key, app);
                }
            }
        } catch (Throwable t) {
            log(t);
        }
        return map;
    }

    private static String keyOf(Context ctx, Object app) {
        try {
            ComponentName cn = (ComponentName) XposedHelpers.getObjectField(app, "componentName");
            if (cn == null) {
                return null;
            }
            long serial = 0;
            Object user = XposedHelpers.getObjectField(app, "user");
            if (user instanceof UserHandle) {
                UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
                if (um != null) {
                    serial = um.getSerialNumberForUser((UserHandle) user);
                }
            }
            return cn.flattenToString() + "#" + serial;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String titleOf(Object app) {
        try {
            Object title = XposedHelpers.getObjectField(app, "title");
            return title == null ? "" : title.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Имя для меню и сортировки: своё из модуля, иначе системное. */
    private static String displayTitle(Context ctx, Object app) {
        String custom = lookupName(ctx, app);
        if (custom != null) {
            return custom;
        }
        return titleOf(app);
    }

    private static String lookupName(Context ctx, Object app) {
        if (config == null || config.appNames.isEmpty() || ctx == null || app == null) {
            return null;
        }
        String key = keyOf(ctx, app);
        if (key == null) {
            return null;
        }
        String name = config.appNames.get(key);
        if (name == null) {
            return null;
        }
        name = name.trim();
        return name.length() == 0 ? null : name;
    }

    private static void ensureSort() {
        if (sortTried) {
            return;
        }
        sortTried = true;
        try {
            Class<?> cmpCl = XposedHelpers.findClass("com.oplus.basecommon.sort.AppNameComparator", cl);
            comparator = XposedHelpers.getStaticObjectField(cmpCl, "COMPLEX_COMPARATOR");
            orderIface = XposedHelpers.findClass("com.oplus.basecommon.sort.AppNameComparator$IAppOrderInfo", cl);
            Class<?> utils = XposedHelpers.findClass("com.oplus.basecommon.sort.ComplexSortUtils", cl);
            sortUtils = XposedHelpers.callStaticMethod(utils, "getInstance");
            try {
                Class<?> fo = XposedHelpers.findClass("com.android.common.config.FeatureOption", cl);
                exportDevice = XposedHelpers.getStaticBooleanField(fo, "isExp");
            } catch (Throwable ignored) {
                exportDevice = false;
            }
            int a = bucketOf("A");
            int ya = bucketOf("Я");
            sortReady = comparator != null && orderIface != null && a != ya;
            log("sort ready=" + sortReady + " exp=" + exportDevice + " bucketA=" + a + " bucketYa=" + ya);
        } catch (Throwable t) {
            sortReady = false;
            log(t);
        }
    }

    private static int bucketOf(String title) {
        if (sortUtils == null) {
            return 0;
        }
        Object v = XposedHelpers.callMethod(sortUtils, "getBucketIndex", title, Boolean.valueOf(exportDevice));
        return v instanceof Integer ? (Integer) v : 0;
    }

    private static int bucketFor(String title, String section, List<Node> seq) {
        if (sortUtils != null) {
            try {
                return bucketOf(title);
            } catch (Throwable ignored) {
            }
        }
        if (seq != null && section != null) {
            for (int i = 0; i < seq.size(); i++) {
                Node n = seq.get(i);
                if (n.folder == null && section.equals(n.section) && n.item != null) {
                    try {
                        Object info = XposedHelpers.getObjectField(n.item, "itemInfo");
                        Object v = XposedHelpers.callMethod(info, "getAlphabeticIndex");
                        if (v instanceof Integer) {
                            return (Integer) v;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return 0;
    }

    private static int compareNames(String a, String b) {
        if (!sortReady) {
            return localCompare(a, b);
        }
        try {
            Object pa = proxy(a, bucketOf(a));
            Object pb = proxy(b, bucketOf(b));
            Object v = XposedHelpers.callMethod(comparator, "compare", pa, pb);
            return v instanceof Integer ? (Integer) v : localCompare(a, b);
        } catch (Throwable t) {
            return localCompare(a, b);
        }
    }

    private static int compareToApp(String folderName, Node appNode) {
        if (!sortReady || appNode.item == null) {
            int sec = sectionRank(sectionOf(folderName)) - sectionRank(appNode.section);
            if (sec != 0) {
                return sec;
            }
            return localCompare(folderName, appNode.title);
        }
        try {
            Object info = XposedHelpers.getObjectField(appNode.item, "itemInfo");
            int bucket = bucketFor(folderName, sectionOf(folderName), null);
            Object proxy = proxy(folderName, bucket);
            Object v = XposedHelpers.callMethod(comparator, "compare", proxy, info);
            return v instanceof Integer ? (Integer) v : localCompare(folderName, appNode.title);
        } catch (Throwable t) {
            return localCompare(folderName, appNode.title);
        }
    }

    /** 0 алфавит, 1 частота, 2 дата установки. -1 если прочитать не вышло: порядок не трогаем. */
    private static int drawerSortRule(Context ctx) {
        try {
            Class<?> prefs = XposedHelpers.findClass("com.android.common.util.LauncherSharedPrefs", cl);
            Object sp = XposedHelpers.callStaticMethod(prefs, "getLauncherPrefs", ctx);
            Object v = XposedHelpers.callMethod(sp, "getInt", "draw_app_sort_rule_key", Integer.valueOf(0));
            if (v instanceof Integer) {
                return ((Integer) v).intValue();
            }
        } catch (Throwable t) {
            log("sort rule: " + t);
        }
        return -1;
    }

    /** Алфавит по имени, которое видит меню, а не по системному title. */
    private static void sortAppsByTitle(List<Node> seq) {
        for (int i = 1; i < seq.size(); i++) {
            Node key = seq.get(i);
            int j = i - 1;
            while (j >= 0 && compareNames(seq.get(j).title, key.title) > 0) {
                seq.set(j + 1, seq.get(j));
                j--;
            }
            seq.set(j + 1, key);
        }
        for (int i = 0; i < seq.size(); i++) {
            Node n = seq.get(i);
            if (n.item == null) {
                continue;
            }
            String sec = sectionOf(n.title);
            n.section = sec;
            try {
                XposedHelpers.setObjectField(n.item, "sectionName", sec);
            } catch (Throwable ignored) {
            }
        }
    }

    private static Object proxy(final String title, final int bucket) {
        return Proxy.newProxyInstance(cl, new Class[]{orderIface}, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method method, Object[] args) {
                String n = method.getName();
                if ("getOrderInfo".equals(n) || "getOrderInfo2".equals(n)) {
                    return title == null ? "" : title;
                }
                if ("getAlphabeticIndex".equals(n)) {
                    return Integer.valueOf(bucket);
                }
                if ("getInitialChar".equals(n)) {
                    return Character.valueOf('0');
                }
                if ("getUser".equals(n)) {
                    return null;
                }
                if ("hashCode".equals(n)) {
                    return Integer.valueOf(title == null ? 0 : title.hashCode());
                }
                if ("equals".equals(n)) {
                    return Boolean.FALSE;
                }
                if ("toString".equals(n)) {
                    return title;
                }
                return null;
            }
        });
    }

    private static void sortFolders(List<ConfigStore.Folder> folders) {
        for (int i = 1; i < folders.size(); i++) {
            ConfigStore.Folder key = folders.get(i);
            int j = i - 1;
            while (j >= 0 && compareNames(folders.get(j).name, key.name) > 0) {
                folders.set(j + 1, folders.get(j));
                j--;
            }
            folders.set(j + 1, key);
        }
    }

    /** Та же первая буква, что у лаунчера: латиница в верхний регистр, цифры в «#». */
    static String sectionOf(String name) {
        if (name == null) {
            return "#";
        }
        int i = 0;
        while (i < name.length()) {
            char c = name.charAt(i);
            if (c == 0x200e || c == 0x200f || c == 0x202a || c == 0x202b || c == 0x202c) {
                i++;
                continue;
            }
            break;
        }
        if (i >= name.length()) {
            return "#";
        }
        char c = name.charAt(i);
        if (c >= '0' && c <= '9') {
            return "#";
        }
        if (c >= 'a' && c <= 'z') {
            c = Character.toUpperCase(c);
        }
        return String.valueOf(c);
    }

    private static int sectionRank(String sec) {
        if (sec == null || sec.length() == 0 || "#".equals(sec)) {
            return 300000;
        }
        char c = sec.charAt(0);
        if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
            return 100000 + Character.toLowerCase(c);
        }
        if (c >= 0x4e00 && c <= 0x9fff) {
            return 200000 + c;
        }
        return 400000 + c;
    }

    private static int localCompare(String a, String b) {
        if (a == null) {
            a = "";
        }
        if (b == null) {
            b = "";
        }
        int n = Math.min(a.length(), b.length());
        for (int i = 0; i < n; i++) {
            char c1 = a.charAt(i);
            char c2 = b.charAt(i);
            int t1 = letterType(c1);
            int t2 = letterType(c2);
            if (t1 != t2) {
                return t1 - t2;
            }
            if (t1 == 1) {
                char l1 = Character.toLowerCase(c1);
                char l2 = Character.toLowerCase(c2);
                if (l1 != l2) {
                    return l1 - l2;
                }
            } else if (c1 != c2) {
                return c1 - c2;
            }
        }
        return a.length() - b.length();
    }

    private static int letterType(char c) {
        if (c >= 19968 && c <= 40869) {
            return 2;
        }
        if (c >= '0' && c <= '9') {
            return 3;
        }
        if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
            return 1;
        }
        return 4;
    }

    private static ConfigStore loadConfig(Context ctx) {
        if (!configDirty && config != null && configJson != null) {
            return config;
        }
        String json = null;
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(ConfigStore.URI, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                json = cursor.getString(0);
            }
        } catch (Throwable t) {
            log(t);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (json == null) {
            json = ConfigStore.DEFAULT_JSON;
        }
        if (!json.equals(configJson) || config == null) {
            config = ConfigStore.parse(json);
            configJson = json;
            fileBitmaps.clear();
        }
        configDirty = false;
        return config;
    }

    /** Конфиг для слоя дока. Не лезем в сетку лаунчера. */
    static ConfigStore configFor(Context ctx) {
        if (ctx == null) {
            return config;
        }
        try {
            ensureObserver(ctx);
            if (activity == null) {
                activity = ctx;
            }
            return loadConfig(ctx);
        } catch (Throwable t) {
            log(t);
            return config;
        }
    }

    private static void ensureObserver(final Context ctx) {
        if (observerRegistered) {
            return;
        }
        observerRegistered = true;
        try {
            ctx.getContentResolver().registerContentObserver(ConfigStore.URI, false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange) {
                            configDirty = true;
                            requestRefresh();
                        }

                        @Override
                        public void onChange(boolean selfChange, Uri uri) {
                            onChange(selfChange);
                        }
                    });
        } catch (Throwable t) {
            observerRegistered = false;
            log(t);
        }
    }

    private static int viewType(Object item) {
        return XposedHelpers.getIntField(item, "viewType");
    }

    private static String stringField(Object item, String name) {
        Object v = XposedHelpers.getObjectField(item, name);
        return v == null ? null : v.toString();
    }

    private static void log(Throwable t) {
        XposedBridge.log(t);
    }

    private static void log(String s) {
        XposedBridge.log("DrawerFolders: " + s);
    }

    private static final class Node {
        Object item;
        ConfigStore.Folder folder;
        String title;
        String section;
    }

    public static Context hostContext() {
        return activity;
    }

    public static ConfigStore currentConfig() {
        return config;
    }

    public static Drawable iconForKey(Context ctx, String key) {
        try {
            if (ctx == null || key == null) {
                return null;
            }
            if (config != null) {
                Drawable custom = customDrawable(ctx, config.appIcons.get(key));
                if (custom != null) {
                    return custom;
                }
            }
            Object app = appMap.get(key);
            if (app != null) {
                return iconOf(ctx, app);
            }
            int hash = key.lastIndexOf('#');
            String flat = hash > 0 ? key.substring(0, hash) : key;
            ComponentName cn = ComponentName.unflattenFromString(flat);
            if (cn != null) {
                return ctx.getPackageManager().getActivityIcon(cn);
            }
        } catch (Throwable t) {
            log(t);
        }
        return null;
    }

    public static void launchKey(View view, String key) {
        if (view == null || key == null) {
            return;
        }
        Object app = appMap.get(key);
        if (app != null) {
            launch(view, app);
            return;
        }
        try {
            int hash = key.lastIndexOf('#');
            String flat = hash > 0 ? key.substring(0, hash) : key;
            ComponentName cn = ComponentName.unflattenFromString(flat);
            if (cn == null) {
                return;
            }
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setComponent(cn);
            intent.addFlags(0x10000000);
            dismissDialogs();
            suppressRefreshUntil = System.currentTimeMillis() + 1500L;
            view.getContext().startActivity(intent);
        } catch (Throwable t) {
            log(t);
        }
    }

    private static void requestRefresh() {
        long wait = suppressRefreshUntil - System.currentTimeMillis();
        long delay = wait > 0 ? wait + 80L : 200L;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (System.currentTimeMillis() < suppressRefreshUntil) {
                    requestRefresh();
                    return;
                }
                if (Boolean.TRUE.equals(BUSY.get())) {
                    new Handler(Looper.getMainLooper()).postDelayed(this, 300L);
                    return;
                }
                Object again = listRef.get();
                if (again == null) {
                    return;
                }
                try {
                    XposedHelpers.callMethod(again, "updateAdapterItems");
                } catch (Throwable t) {
                    log(t);
                }
            }
        }, delay);
    }

    private static void dismissDialogs() {
        for (int i = openDialogs.size() - 1; i >= 0; i--) {
            Dialog dialog = openDialogs.get(i);
            try {
                if (dialog != null) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
        }
        openDialogs.clear();
        openDialog = new WeakReference<Dialog>(null);
        lockPopup = null;
    }

    private static Drawable customDrawable(Context ctx, ConfigStore.IconRef ref) {
        if (ctx == null || ref == null || ref.empty()) {
            return null;
        }
        try {
            if ("file".equals(ref.mode)) {
                Bitmap bmp = fileBitmaps.get(ref.ref);
                if (!fileBitmaps.containsKey(ref.ref)) {
                    bmp = loadFileBitmap(ctx, ref.ref);
                    fileBitmaps.put(ref.ref, bmp);
                }
                if (bmp == null) {
                    return null;
                }
                return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), bmp);
            }
            if ("pack".equals(ref.mode)) {
                return loadPack(ctx, ref.ref);
            }
            if ("app".equals(ref.mode)) {
                return loadAppIcon(ctx, ref.ref);
            }
        } catch (Throwable t) {
            log(t);
        }
        return null;
    }

    private static Bitmap loadFileBitmap(Context ctx, String name) {
        if (!IconFiles.safeName(name)) {
            return null;
        }
        InputStream in = null;
        try {
            Uri uri = Uri.parse("content://" + ConfigStore.AUTH + "/icon/" + name);
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            return IconFiles.decodeCapped(IconFiles.readAll(in), 192);
        } catch (Throwable t) {
            log(t);
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Drawable loadPack(Context ctx, String spec) {
        int bar = spec.indexOf('|');
        if (bar <= 0 || bar >= spec.length() - 1) {
            return null;
        }
        String pkg = spec.substring(0, bar);
        String name = spec.substring(bar + 1);
        try {
            android.content.res.Resources res = ctx.getPackageManager().getResourcesForApplication(pkg);
            int id = res.getIdentifier(name, "drawable", pkg);
            if (id == 0) {
                id = res.getIdentifier(name, "mipmap", pkg);
            }
            if (id == 0) {
                return null;
            }
            Drawable d = res.getDrawable(id, null);
            return d == null ? null : d.mutate();
        } catch (Throwable t) {
            log(t);
            return null;
        }
    }

    /** Иконка уже установленного приложения. Не системная замена, только рисунок в лаунчере. */
    private static Drawable loadAppIcon(Context ctx, String ref) {
        if (ctx == null || ref == null || ref.length() == 0) {
            return null;
        }
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            ComponentName cn = ComponentName.unflattenFromString(ref);
            Drawable d = null;
            if (cn != null) {
                try {
                    d = pm.getActivityIcon(cn);
                } catch (Throwable ignored) {
                    d = null;
                }
                if (d == null) {
                    d = pm.getApplicationIcon(cn.getPackageName());
                }
            }
            return d == null ? null : d.mutate();
        } catch (Throwable t) {
            log(t);
            return null;
        }
    }

    private static View createCell(Context ctx, Object adapter) {
        // Не раздуваем all_apps_icon: это OplusBubbleTextView, без штатной инициализации
        // он роняет меню при открытии. Обычная вьюха того же размера иконки.
        return createFallbackCell(ctx, adapter);
    }

    /**
     * Ячейка папки. Высота — как строка сетки (MATCH_PARENT), без отступа от «ячейки профиля»:
     * та больше реальной строки, и тогда клип прячет всю иконку.
     */
    private static View createFallbackCell(Context ctx, Object adapter) {
        int[] metric = iconMetrics(ctx);
        int icon = metric[0];
        int gap = metric[1];
        int textPx = metric[2];
        if (icon > dp(ctx, 96)) {
            icon = dp(ctx, 96);
        }

        FrameLayout root = new FrameLayout(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        FolderPreview preview = new FolderPreview(ctx);
        TextView label = new TextView(ctx);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setTextSize(0, textPx);
        label.setIncludeFontPadding(false);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(0xE8FFFFFF);
        label.setPadding(0, gap, 0, 0);
        col.addView(preview, new LinearLayout.LayoutParams(icon, icon));
        col.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        colLp.gravity = Gravity.CENTER;
        root.addView(col, colLp);

        // Высота как у штатной ячейки. Подпись папки всегда здесь, режим «ниже/скрыть» её не трогает.
        int cellH = cellHeight(ctx, adapter);
        if (cellH < dp(ctx, 48) || cellH > dp(ctx, 180)) {
            cellH = ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        try {
            Class<?> lpCl = XposedHelpers.findClass(
                    "androidx.recyclerview.widget.RecyclerView$LayoutParams", cl);
            Object lp = XposedHelpers.newInstance(lpCl,
                    Integer.valueOf(ViewGroup.LayoutParams.MATCH_PARENT),
                    Integer.valueOf(cellH));
            root.setLayoutParams((ViewGroup.LayoutParams) lp);
        } catch (Throwable t) {
            if (cellH > 0) {
                root.setMinimumHeight(cellH);
            }
        }

        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CellTag tag = cellTags.get(v);
                if (tag != null) {
                    openPopup(v, tag.folderId, true);
                }
            }
        });
        root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (editsLocked(v)) {
                    showLockPopup(v);
                }
                return true;
            }
        });
        CellTag tag = new CellTag();
        tag.preview = preview;
        tag.label = label;
        tag.gap = gap;
        cellTags.put(root, tag);
        return root;
    }

    /** Размер иконки, отступ до подписи и кегль — те же пиксели, что у меню приложений. */
    private static int[] iconMetrics(Context ctx) {
        int[] m = new int[]{dp(ctx, 60), dp(ctx, 4), dp(ctx, 12)};
        try {
            Object profile = null;
            try {
                profile = XposedHelpers.callMethod(ctx, "getDeviceProfile");
            } catch (Throwable ignored) {
            }
            if (profile == null && activity != null) {
                profile = XposedHelpers.callMethod(activity, "getDeviceProfile");
            }
            if (profile != null) {
                Object all = XposedHelpers.callMethod(profile, "allapps");
                m[0] = (Integer) XposedHelpers.callMethod(all, "getAllAppsIconSizePx");
                m[1] = (Integer) XposedHelpers.callMethod(all, "getAllAppsIconDrawablePaddingPx");
                Object ts = XposedHelpers.callMethod(all, "getAllAppsIconTextSizePx");
                if (ts instanceof Integer) {
                    m[2] = (Integer) ts;
                } else if (ts instanceof Float) {
                    m[2] = Math.round((Float) ts);
                }
            }
        } catch (Throwable t) {
            log(t);
        }
        if (m[0] < 8) {
            m[0] = dp(ctx, 60);
        }
        if (m[1] < 0) {
            m[1] = 0;
        }
        if (m[2] < 8) {
            m[2] = dp(ctx, 12);
        }
        return m;
    }

    private static void bindCell(Object adapter, Object holder, int pos) {
        View view = (View) XposedHelpers.getObjectField(holder, "itemView");
        CellTag cell = cellTags.get(view);
        if (cell == null) {
            return;
        }
        Object apps = XposedHelpers.getObjectField(adapter, "mApps");
        List items = (List) XposedHelpers.callMethod(apps, "getAdapterItems");
        if (pos < 0 || pos >= items.size()) {
            return;
        }
        String raw = stringField(items.get(pos), "sectionName");
        String id = raw != null && raw.startsWith("\u0001") ? raw.substring(1) : "";
        cell.folderId = id;
        ConfigStore cfg = config;
        ConfigStore.Folder folder = cfg == null ? null : cfg.find(id);
        String name = folder == null ? "Папка" : folder.name;
        cell.label.setVisibility(View.VISIBLE);
        cell.label.setText(name);
        cell.label.setPadding(0, cell.gap, 0, 0);
        int color = labelColor(textColor(view.getContext()));
        cell.label.setTextColor(color);
        view.setContentDescription(name + ", папка");
        Context ctx = activity != null ? activity : view.getContext();
        applyPreview(ctx, cell.preview, folder, color);
    }

    /** Подпись в тёмном меню. Тёмная тема лаунчера иногда отдаёт почти чёрный textColor. */
    private static int labelColor(int color) {
        int r = (color >> 16) & 0xff;
        int g = (color >> 8) & 0xff;
        int b = color & 0xff;
        int lum = (r * 3 + g * 6 + b) / 10;
        if (lum < 140) {
            return 0xE8FFFFFF;
        }
        return color;
    }

    private static void applyPreview(Context ctx, FolderPreview preview, ConfigStore.Folder folder, int color) {
        if (folder == null) {
            preview.setIcons(new ArrayList<Drawable>(), color);
            return;
        }
        Drawable single = customDrawable(ctx, folder.icon);
        if (single != null) {
            preview.setSingle(single);
            return;
        }
        List<Drawable> icons = new ArrayList<Drawable>();
        Map<String, Object> map = appMap;
        for (int i = 0; i < folder.entries.size() && icons.size() < 9; i++) {
            String token = folder.entries.get(i);
            if (ConfigStore.isApp(token)) {
                Object app = map.get(ConfigStore.payload(token));
                if (app == null) {
                    continue;
                }
                Drawable icon = iconOf(ctx, app);
                if (icon != null) {
                    icons.add(icon);
                }
            } else if (ConfigStore.isFolder(token) && config != null) {
                ConfigStore.Folder nested = config.find(ConfigStore.payload(token));
                Drawable nestedIcon = nested == null ? null : customDrawable(ctx, nested.icon);
                if (nestedIcon != null) {
                    icons.add(nestedIcon);
                }
            }
        }
        preview.setIcons(icons, color);
    }

    private static int cellHeight(Context ctx, Object adapter) {
        if (cachedCellHeight > 0) {
            return cachedCellHeight;
        }
        try {
            Object host = activity != null ? activity : ctx;
            Object dp = XposedHelpers.callMethod(host, "getDeviceProfile");
            int h = (Integer) XposedHelpers.callMethod(adapter, "getAllAppsCellHeight", dp);
            if (h > 0) {
                cachedCellHeight = h;
                return h;
            }
        } catch (Throwable ignored) {
        }
        return dp(ctx, 98);
    }

    private static int textColor(Context ctx) {
        try {
            TypedValue tv = new TypedValue();
            if (ctx.getTheme() != null && ctx.getTheme().resolveAttribute(16842806, tv, true) && tv.data != 0) {
                return tv.data;
            }
        } catch (Throwable ignored) {
        }
        return 0xE8FFFFFF;
    }

    private static Drawable iconOf(Context ctx, Object app) {
        try {
            String key = keyOf(ctx, app);
            if (key != null && config != null) {
                Drawable custom = customDrawable(ctx, config.appIcons.get(key));
                if (custom != null) {
                    return custom;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Object d = XposedHelpers.callMethod(app, "newIcon", ctx);
            if (d instanceof Drawable) {
                return (Drawable) d;
            }
        } catch (Throwable ignored) {
        }
        try {
            ComponentName cn = (ComponentName) XposedHelpers.getObjectField(app, "componentName");
            if (cn != null) {
                return ctx.getPackageManager().getActivityIcon(cn);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void paintCustomIcon(View itemView, int type) {
        if (type != 2 && type != 256) {
            return;
        }
        ConfigStore cfg = config;
        if (cfg == null || cfg.appIcons.isEmpty() || itemView == null) {
            return;
        }
        try {
            Object info = itemView.getTag();
            if (info == null) {
                return;
            }
            String key = keyOf(itemView.getContext(), info);
            if (key == null) {
                return;
            }
            Drawable d = customDrawable(itemView.getContext(), cfg.appIcons.get(key));
            if (d == null) {
                return;
            }
            try {
                XposedHelpers.callMethod(itemView, "setIcon", d);
            } catch (Throwable ignored) {
            }
            try {
                XposedHelpers.callMethod(itemView, "applyCompoundDrawables", d);
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            log(t);
        }
    }

    private static void paintCustomName(View itemView) {
        if (!(itemView instanceof TextView) || config == null || config.appNames.isEmpty()) {
            return;
        }
        try {
            String key = keyOfInfo(itemView.getContext(), itemView.getTag());
            if (key == null) {
                return;
            }
            String custom = config.appNames.get(key);
            if (custom == null || custom.trim().length() == 0) {
                return;
            }
            TextView tv = (TextView) itemView;
            CharSequence now = tv.getText();
            if (now == null || !custom.contentEquals(now)) {
                tv.setText(custom);
            }
        } catch (Throwable t) {
            log(t);
        }
    }

    private static void openPopup(View anchor, String folderId, boolean replace) {
        ConfigStore cfg = config;
        if (cfg == null || folderId == null) {
            return;
        }
        final ConfigStore.Folder folder = cfg.find(folderId);
        if (folder == null) {
            return;
        }
        if (replace) {
            dismissDialogs();
        }
        final Context ctx = activity != null ? activity : anchor.getContext();
        int theme = 0;
        try {
            theme = ctx.getResources().getIdentifier("Theme.Translucent.NoTitleBar", "style", "android");
        } catch (Throwable ignored) {
        }
        final Dialog dialog = theme == 0 ? new Dialog(ctx) : new Dialog(ctx, theme);
        openDialogs.add(dialog);
        openDialog = new WeakReference<Dialog>(dialog);

        final List<String> tokens = folder.entries;
        int cols = cfg.columnsFor(folder, Math.max(1, tokens.size()));
        int color = textColor(ctx);

        final int anim = ConfigStore.clampAnim(folder.anim);
        final int speed = ConfigStore.clampSpeed(folder.animSpeed);
        final int blur = ConfigStore.clampBlur(folder.blur);
        final int scrim = ConfigStore.clampScrim(cfg.scrim);
        final int labelMode = ConfigStore.clampLabel(folder.labelMode);

        FrameLayout root = new FrameLayout(ctx);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissPlain(dialog);
            }
        });

        final LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        int pad = dp(ctx, 16);
        card.setPadding(pad, dp(ctx, 14), pad, dp(ctx, 12));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xF21C1E24);
        bg.setCornerRadius(dp(ctx, 22));
        card.setBackground(bg);

        TextView title = null;
        final int titlePos = ConfigStore.clampTitle(folder.titlePos);
        if (titlePos != 2) {
            title = new TextView(ctx);
            title.setText(folder.name);
            title.setTextColor(color);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            title.setGravity(Gravity.CENTER_HORIZONTAL);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            if (titlePos == 1) {
                title.setPadding(0, dp(ctx, 10), 0, 0);
            } else {
                title.setPadding(0, 0, 0, dp(ctx, 10));
                card.addView(title);
            }
        }

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int byCols = dp(ctx, 16) * 2 + cols * dp(ctx, 84);
        int cardW = Math.min(screenW - dp(ctx, 48), Math.min(dp(ctx, 520), byCols));
        if (tokens.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("В папке пока пусто");
            empty.setTextColor(0xFF9AA0AA);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            card.addView(empty);
        } else {
            ScrollView scroll = new ScrollView(ctx);
            LinearLayout grid = new LinearLayout(ctx);
            grid.setOrientation(LinearLayout.VERTICAL);
            int rows = (tokens.size() + cols - 1) / cols;
            for (int r = 0; r < rows; r++) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    FrameLayout slot = new FrameLayout(ctx);
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (idx < tokens.size()) {
                        slot.addView(popupToken(ctx, dialog, tokens.get(idx), color, labelMode));
                    }
                    row.addView(slot, sp);
                }
                grid.addView(row);
            }
            scroll.addView(grid);
            int maxH = (int) (screenH * 0.62f);
            int guess = rows * dp(ctx, 96);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    guess > maxH ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT);
            card.addView(scroll, slp);
        }
        if (title != null && titlePos == 1) {
            card.addView(title);
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!replace) {
            lp.gravity = Gravity.CENTER;
        } else {
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            boolean below = loc[1] < screenH / 2;
            lp.gravity = Gravity.CENTER_HORIZONTAL | (below ? Gravity.TOP : Gravity.BOTTOM);
            if (below) {
                lp.topMargin = Math.min(loc[1] + anchor.getHeight() + dp(ctx, 6), screenH / 3);
            } else {
                lp.bottomMargin = Math.min(screenH - loc[1] + dp(ctx, 6), screenH / 3);
            }
        }
        root.addView(card, lp);

        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        try {
            android.view.Window w = dialog.getWindow();
            if (w != null) {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
                if (scrim > 0) {
                    root.setBackgroundColor(scrimColor(scrim));
                    w.setDimAmount(0f);
                } else {
                    root.setBackgroundColor(0x00000000);
                    w.setDimAmount(blur > 0 ? 0.2f : 0.55f);
                }
                applyBlur(w, blurRadius(blur));
            }
        } catch (Throwable ignored) {
        }
        prepareMotion(card, anim, false, speed);
        try {
            dialog.show();
        } catch (Throwable t) {
            log(t);
            return;
        }
        final View pivotAnchor = anchor;
        card.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!dialog.isShowing()) {
                        return;
                    }
                    if (anim == 10 || anim == 11 || anim == 13) {
                        card.setPivotX(card.getWidth() / 2f);
                        card.setPivotY(card.getHeight() / 2f);
                    } else if (anim == 0 || anim == 1 || anim == 8 || anim == 9) {
                        placePivot(card, pivotAnchor);
                    }
                    playOpen(card, anim, speed);
                } catch (Throwable t) {
                    log(t);
                    try {
                        card.setAlpha(1f);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    /** Закрыть папку сразу. Анимация закрытия раньше глотала «Назад» и роняла лаунчер. */
    private static void dismissPlain(Dialog dialog) {
        if (dialog == null) {
            return;
        }
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    private static int scrimColor(int scrim) {
        if (scrim == 1) {
            return 0x66949AA3;
        }
        if (scrim == 2) {
            return 0xB36E6E6E;
        }
        if (scrim == 3) {
            return 0xD41A1C22;
        }
        if (scrim == 4) {
            return 0xF0000000;
        }
        return 0;
    }

    private static int blurRadius(int level) {
        if (level <= 0) {
            return 0;
        }
        if (level == 1) {
            return 20;
        }
        if (level == 2) {
            return 45;
        }
        if (level == 3) {
            return 80;
        }
        return 120;
    }

    /** Размытие того, что позади окна. Карточка непрозрачная и остаётся резкой. */
    private static void applyBlur(android.view.Window w, int radiusPx) {
        if (w == null || radiusPx <= 0) {
            return;
        }
        try {
            java.lang.reflect.Method get = w.getClass().getMethod("getAttributes");
            Object attrs = get.invoke(w);
            if (attrs == null) {
                return;
            }
            try {
                java.lang.reflect.Method setBlur = attrs.getClass().getMethod("setBlurBehindRadius", int.class);
                setBlur.invoke(attrs, Integer.valueOf(radiusPx));
            } catch (Throwable ignored) {
            }
            try {
                java.lang.reflect.Field flagsF = attrs.getClass().getField("flags");
                int flags = flagsF.getInt(attrs);
                flagsF.setInt(attrs, flags | 4);
            } catch (Throwable ignored) {
            }
            java.lang.reflect.Method set = w.getClass().getMethod("setAttributes", attrs.getClass());
            set.invoke(w, attrs);
            try {
                java.lang.reflect.Method bg = w.getClass().getMethod("setBackgroundBlurRadius", int.class);
                bg.invoke(w, Integer.valueOf(radiusPx));
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            log("blur: " + t);
        }
    }

    private static View popupToken(Context ctx, Dialog dialog, String token, int color, int labelMode) {
        if (ConfigStore.isFolder(token) && config != null) {
            ConfigStore.Folder child = config.find(ConfigStore.payload(token));
            if (child != null) {
                return popupFolder(ctx, dialog, child, color, labelMode);
            }
        }
        Object app = appMap.get(ConfigStore.payload(token));
        if (app == null) {
            return new View(ctx);
        }
        return popupIcon(ctx, dialog, app, color, labelMode);
    }

    private static View popupFolder(final Context ctx, final Dialog dialog, final ConfigStore.Folder child,
                                    int color, int labelMode) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = dp(ctx, 6);
        cell.setPadding(p, p, p, p);
        FolderPreview preview = new FolderPreview(ctx);
        applyPreview(ctx, preview, child, color);
        int size = dp(ctx, 52);
        cell.addView(preview, new LinearLayout.LayoutParams(size, size));
        addInsideLabel(cell, ctx, child.name, color, labelMode);
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPopup(v, child.id, false);
            }
        });
        return cell;
    }

    private static View popupIcon(final Context ctx, final Dialog dialog, final Object app, int color, int labelMode) {
        LinearLayout cell = new LinearLayout(ctx);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = dp(ctx, 6);
        cell.setPadding(p, p, p, p);

        ImageView icon = new ImageView(ctx);
        Drawable d = iconOf(ctx, app);
        if (d != null) {
            icon.setImageDrawable(d);
        }
        int size = dp(ctx, 52);
        cell.addView(icon, new LinearLayout.LayoutParams(size, size));
        addInsideLabel(cell, ctx, displayTitle(ctx, app), color, labelMode);

        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launch(v, app);
            }
        });
        cell.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (editsLocked(v)) {
                    showLockPopup(v);
                    return true;
                }
                openSystemEdit(v.getContext(), app);
                return true;
            }
        });
        return cell;
    }

    /** Подписи только внутри открытой папки. Сетку меню это не двигает. */
    private static void addInsideLabel(LinearLayout cell, Context ctx, String name, int color, int mode) {
        if (mode == 2) {
            return;
        }
        if (mode == 1) {
            View gap = new View(ctx);
            cell.addView(gap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 16)));
        }
        TextView label = new TextView(ctx);
        label.setText(name == null ? "" : name);
        label.setTextColor(color);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setPadding(0, dp(ctx, 4), 0, 0);
        cell.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void launch(View source, Object app) {
        dismissDialogs();
        suppressRefreshUntil = System.currentTimeMillis() + 1500L;
        Context ctx = source.getContext();
        try {
            Intent src = null;
            try {
                src = (Intent) XposedHelpers.callMethod(app, "getIntent");
            } catch (Throwable ignored) {
            }
            Intent launch;
            if (src != null) {
                launch = new Intent(src);
            } else {
                launch = new Intent(Intent.ACTION_MAIN);
                launch.addCategory(Intent.CATEGORY_LAUNCHER);
                ComponentName cn = (ComponentName) XposedHelpers.getObjectField(app, "componentName");
                if (cn != null) {
                    launch.setComponent(cn);
                }
                launch.addFlags(0x10000000);
            }
            Object host = activity != null ? activity : ctx;
            boolean started = false;
            try {
                Object result = XposedHelpers.callMethod(host, "startActivitySafely", source, launch, app);
                if (result instanceof Boolean) {
                    started = ((Boolean) result).booleanValue();
                } else {
                    started = true;
                }
            } catch (Throwable t) {
                log("startActivitySafely: " + t);
            }
            if (!started) {
                launch.addFlags(0x10000000);
                ctx.startActivity(launch);
            }
        } catch (Throwable t) {
            log(t);
        }
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Штатное меню правки OnePlus. Не пикер модуля. */
    private static void openSystemEdit(Context ctx, Object app) {
        dismissDialogs();
        Activity host = null;
        if (activity instanceof Activity) {
            host = (Activity) activity;
        } else if (ctx instanceof Activity) {
            host = (Activity) ctx;
        }
        if (host == null || app == null) {
            if (ctx != null) {
                Toast.makeText(ctx, "Штатное меню правки не открылось", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        try {
            ComponentName cn = (ComponentName) XposedHelpers.getObjectField(app, "componentName");
            if (cn == null) {
                throw new IllegalStateException("нет компонента");
            }
            int userId = 0;
            Object user = XposedHelpers.getObjectField(app, "user");
            if (user != null) {
                Object id = XposedHelpers.callMethod(user, "getIdentifier");
                if (id instanceof Integer) {
                    userId = ((Integer) id).intValue();
                }
            }
            try {
                Class<?> mgrCl = XposedHelpers.findClass(
                        "com.android.launcher3.appedit.AppCustomizerManager", cl);
                Object mgr = XposedHelpers.callStaticMethod(mgrCl, "getInstance");
                XposedHelpers.callMethod(mgr, "pendingReqArgs", app);
            } catch (Throwable t) {
                log("pendingReqArgs: " + t);
            }
            Class<?> edit = XposedHelpers.findClass("com.android.launcher3.appedit.AppEditActivity", cl);
            XposedHelpers.callStaticMethod(
                    edit,
                    "startAct",
                    host,
                    cn.getPackageName(),
                    cn.getClassName(),
                    titleOf(app),
                    Integer.valueOf(userId));
        } catch (Throwable t) {
            log(t);
            Toast.makeText(host, "Штатное меню правки не открылось", Toast.LENGTH_SHORT).show();
        }
    }

    private static void prepareMotion(View card, int anim) {
        prepareMotion(card, anim, false, 0);
    }

    /** Проигрыш в настройках папки: тот же жест, но короче, чтобы влез в карточку. */
    static void previewMotion(final View card, final int anim, final int speed) {
        if (card == null) {
            return;
        }
        prepareMotion(card, anim, true, speed);
        card.post(new Runnable() {
            @Override
            public void run() {
                try {
                    card.setPivotX(card.getWidth() / 2f);
                    card.setPivotY(card.getHeight() / 2f);
                    playOpen(card, anim, speed);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static boolean still(int anim, int speed) {
        return anim == 4 || ConfigStore.clampSpeed(speed) == 4;
    }

    private static void prepareMotion(View card, int anim, boolean preview, int speed) {
        try {
            card.animate().cancel();
        } catch (Throwable ignored) {
        }
        card.setRotation(0f);
        card.setTranslationX(0f);
        card.setTranslationY(0f);
        card.setScaleX(1f);
        card.setScaleY(1f);
        if (still(anim, speed)) {
            card.setAlpha(1f);
            return;
        }
        card.setAlpha(0f);
        int shiftY = dp(card.getContext(), preview ? 28 : 56);
        int shiftX = dp(card.getContext(), preview ? 36 : 72);
        if (anim == 0) {
            card.setScaleX(0.72f);
            card.setScaleY(0.72f);
        } else if (anim == 1) {
            card.setScaleX(0.92f);
            card.setScaleY(0.92f);
        } else if (anim == 3) {
            card.setTranslationY(shiftY);
        } else if (anim == 5) {
            card.setTranslationY(-shiftY);
        } else if (anim == 6) {
            card.setTranslationX(-shiftX);
        } else if (anim == 7) {
            card.setTranslationX(shiftX);
        } else if (anim == 8) {
            card.setScaleX(0.35f);
            card.setScaleY(0.35f);
        } else if (anim == 9) {
            card.setScaleX(0.5f);
            card.setScaleY(0.5f);
        } else if (anim == 10) {
            card.setRotation(preview ? -14f : -18f);
            card.setScaleX(0.92f);
            card.setScaleY(0.92f);
        } else if (anim == 11) {
            card.setScaleX(0.06f);
        } else if (anim == 12) {
            card.setTranslationX(shiftX * 0.7f);
            card.setTranslationY(shiftY);
        } else if (anim == 13) {
            card.setScaleX(1.22f);
            card.setScaleY(1.22f);
        } else if (anim == 14) {
            card.setTranslationY(-shiftY * 1.35f);
        }
    }

    private static void placePivot(View card, View anchor) {
        if (card == null || anchor == null) {
            return;
        }
        int[] from = new int[2];
        int[] at = new int[2];
        anchor.getLocationOnScreen(from);
        card.getLocationOnScreen(at);
        card.setPivotX(from[0] + anchor.getWidth() / 2f - at[0]);
        card.setPivotY(from[1] + anchor.getHeight() / 2f - at[1]);
    }

    private static void playOpen(View card, int anim, int speed) {
        if (card == null) {
            return;
        }
        int pace = ConfigStore.clampSpeed(speed);
        if (still(anim, pace)) {
            card.setAlpha(1f);
            card.setScaleX(1f);
            card.setScaleY(1f);
            card.setTranslationX(0f);
            card.setTranslationY(0f);
            card.setRotation(0f);
            return;
        }
        long dur = anim == 2 ? 140L : (anim == 1 ? 200L : (anim == 8 || anim == 9 || anim == 14 ? 360L : 300L));
        float factor = 1f;
        if (pace == 1) {
            factor = 0.45f;
        } else if (pace == 2) {
            factor = 1.3f;
        } else if (pace == 3) {
            factor = 2f;
        }
        dur = Math.max(60L, (long) (dur * factor));
        android.view.animation.Interpolator interp;
        if (anim == 9 || anim == 14) {
            interp = new android.view.animation.OvershootInterpolator();
        } else if (pace == 2) {
            interp = new android.view.animation.AccelerateDecelerateInterpolator();
        } else {
            interp = new android.view.animation.DecelerateInterpolator();
        }
        card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationX(0f)
                .translationY(0f)
                .rotation(0f)
                .setDuration(dur)
                .setInterpolator(interp)
                .start();
    }

    private static final class CellTag {
        FolderPreview preview;
        TextView label;
        String folderId;
        int gap;
    }

    /** Превью папки: 1 иконка, 2×2 до четырёх, 3×3 для остальных. Пластина равна размеру иконки. */
    public static final class FolderPreview extends View {
        private List<Drawable> icons = new ArrayList<Drawable>();
        private Drawable single;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int plate;

        public FolderPreview(Context context) {
            super(context);
            setWillNotDraw(false);
            paint.setStyle(android.graphics.Paint.Style.FILL);
        }

        void setSingle(Drawable d) {
            single = d;
            icons = new ArrayList<Drawable>();
            invalidate();
        }

        void setIcons(List<Drawable> next, int textColor) {
            single = null;
            icons = next == null ? new ArrayList<Drawable>() : next;
            // Пластина всегда светлая: меню тёмное, чёрная пластина выглядит дыркой.
            plate = 0x3DFFFFFF;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 1 || h <= 1) {
                return;
            }
            int side = Math.min(w, h);
            if (side < 8) {
                return;
            }
            float left = (w - side) / 2f;
            float top = Math.max(0, (h - side) / 2f);
            float right = left + side;
            float bottom = top + side;
            if (single != null) {
                single.setBounds(Math.round(left), Math.round(top), Math.round(right), Math.round(bottom));
                single.draw(canvas);
                return;
            }
            float radius = side * 0.22f;
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(plate);
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);

            int n = icons.size();
            int grid = n <= 1 ? 1 : (n <= 4 ? 2 : 3);
            int show = Math.min(n, grid * grid);
            if (show == 0) {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, side * 0.035f));
                paint.setColor(0x88FFFFFF);
                float inset = side * 0.28f;
                canvas.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset,
                        radius * 0.5f, radius * 0.5f, paint);
                return;
            }
            float inner = side * (grid == 1 ? 0.16f : 0.12f);
            float gap = side * 0.055f;
            float box = side - inner * 2;
            float cell = (box - gap * (grid - 1)) / grid;
            for (int i = 0; i < show; i++) {
                Drawable d = icons.get(i);
                if (d == null) {
                    continue;
                }
                int col = i % grid;
                int row = i / grid;
                float l = left + inner + col * (cell + gap);
                float t = top + inner + row * (cell + gap);
                d.setBounds(Math.round(l), Math.round(t), Math.round(l + cell), Math.round(t + cell));
                d.draw(canvas);
            }
        }
    }

    /** Замок, который показывается только пока удерживают значок. */
    static final class LockGlyph extends View {
        private boolean open;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LockGlyph(Context context) {
            super(context);
            setClickable(true);
            setContentDescription("Замок правок");
        }

        void setOpen(boolean value) {
            if (open == value) {
                return;
            }
            open = value;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w < 4f || h < 4f) {
                return;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(open ? 0xE83DDC97 : 0xE81C1E24);
            canvas.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(2f, w * 0.07f));
            paint.setColor(0xFFFFFFFF);
            float bodyLeft = w * 0.30f;
            float bodyTop = h * 0.46f;
            float bodyRight = w * 0.70f;
            float bodyBottom = h * 0.78f;
            canvas.drawRoundRect(bodyLeft, bodyTop, bodyRight, bodyBottom, w * 0.08f, w * 0.08f, paint);
            if (open) {
                canvas.drawArc(w * 0.40f, h * 0.14f, w * 0.82f, h * 0.52f, 200f, 150f, false, paint);
            } else {
                canvas.drawArc(w * 0.32f, h * 0.18f, w * 0.68f, h * 0.52f, 180f, 180f, false, paint);
            }
        }
    }
}
