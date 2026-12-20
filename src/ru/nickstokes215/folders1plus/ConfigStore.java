package ru.nickstokes215.folders1plus;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Конфиг папок, своих иконок и доков.
 * В процессе модуля читается из SharedPreferences,
 * в процессе лаунчера — через ContentProvider (разные UID).
 */
public final class ConfigStore {

    public static final String PREFS = "folders";
    public static final String KEY = "json";
    public static final String AUTH = "ru.nickstokes215.folders1plus.config";
    public static final Uri URI = Uri.parse("content://" + AUTH + "/config");
    public static final String DEFAULT_JSON = "{\"hideMembers\":true,\"columns\":0,\"folders\":[],\"docks\":[[],[],[]]}";

    public boolean hideMembers = true;
    /** 0 = авто по числу значков, 2..5 = фикс. */
    public int columns = 0;
    /** Долгое нажатие на рабочем столе и в меню не двигает значки. */
    public boolean lockDesktop = false;
    /**
     * Заливка вокруг открытой папки.
     * 0 нет, 1 светлый, 2 серый, 3 тёмный, 4 почти чёрный.
     */
    public int scrim = 0;
    /** Значок модуля в меню приложений. Выключено — алиас без категории лаунчера. */
    public boolean showIcon = true;
    public final List<Folder> folders = new ArrayList<Folder>();
    /** Ключ приложения (flatten#serial) → своя иконка. */
    public final Map<String, IconRef> appIcons = new LinkedHashMap<String, IconRef>();
    /** Ключ приложения → своё имя. Пустое значение не хранится: это возврат к системному. */
    public final Map<String, String> appNames = new LinkedHashMap<String, String>();
    public boolean docksEnabled = false;
    /** Сколько слотов в одном доке, 4..7. */
    public int dockSlots = 5;
    public final List<List<String>> docks = new ArrayList<List<String>>();

    public ConfigStore() {
        for (int i = 0; i < 3; i++) {
            docks.add(new ArrayList<String>());
        }
    }

    public static final class IconRef {
        /** file или pack. Пусто — нет замены. */
        public String mode = "";
        /** Имя файла в icons/ либо «пакет|имя_drawable». */
        public String ref = "";

        public boolean empty() {
            return mode == null || mode.length() == 0 || ref == null || ref.length() == 0;
        }
    }

    public static final class Folder {
        public String id;
        public String name;
        /** -1 = брать общие настройки, 0 = авто, 2..5 = фикс. */
        public int columns = -1;
        /** 0 как у иконок внутри папки, 1 подпись ниже, 2 подпись скрыта. На ячейку в меню не влияет. */
        public int labelMode = 0;
        /** 0 заголовок открытой карточки сверху, 1 снизу, 2 скрыт. Имя папки в сетке меню не двигает. */
        public int titlePos = 0;
        /** 0 нет размытия фона, 1..4 всё сильнее. Карточка остаётся резкой. */
        public int blur = 0;
        /** 0 из значка … 14 падение. */
        public int anim = 0;
        /** 0 средняя, 1 быстрая, 2 плавная, 3 медленная, 4 без движения. */
        public int animSpeed = 0;
        public IconRef icon;
        /**
         * Порядок содержимого. «a:» + ключ приложения или «f:» + id вложенной папки.
         */
        public final List<String> entries = new ArrayList<String>();
        /** Только приложения, для скрытия из меню. Синхронизируется с entries. */
        public final List<String> apps = new ArrayList<String>();

        public void setEntries(List<String> tokens) {
            entries.clear();
            apps.clear();
            if (tokens == null) {
                return;
            }
            for (int i = 0; i < tokens.size(); i++) {
                String t = tokens.get(i);
                if (t == null || t.length() < 3) {
                    continue;
                }
                if (entries.contains(t)) {
                    continue;
                }
                entries.add(t);
                if (t.startsWith("a:")) {
                    apps.add(t.substring(2));
                }
            }
        }
    }

    public static boolean isApp(String token) {
        return token != null && token.startsWith("a:") && token.length() > 2;
    }

    public static boolean isFolder(String token) {
        return token != null && token.startsWith("f:") && token.length() > 2;
    }

    public static String payload(String token) {
        return token == null || token.length() < 2 ? "" : token.substring(2);
    }

    public static ConfigStore load(Context ctx) {
        String json = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, DEFAULT_JSON);
        return parse(json);
    }

    public static void save(Context ctx, ConfigStore cfg) {
        SharedPreferences.Editor ed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        ed.putString(KEY, cfg.toJson());
        ed.commit();
    }

    public static ConfigStore parse(String json) {
        ConfigStore cfg = new ConfigStore();
        if (json == null || json.length() == 0) {
            return cfg;
        }
        try {
            JSONObject o = new JSONObject(json);
            cfg.hideMembers = o.optBoolean("hideMembers", true);
            cfg.columns = clampGlobal(o.optInt("columns", 0));
            cfg.lockDesktop = o.optBoolean("lockDesktop", false);
            cfg.showIcon = o.optBoolean("showIcon", true);
            if (o.has("scrim")) {
                cfg.scrim = clampScrim(o.optInt("scrim", 0));
            } else if (o.optBoolean("grayScrim", false)) {
                cfg.scrim = 2;
            }
            cfg.docksEnabled = o.optBoolean("docksEnabled", false);
            cfg.dockSlots = clampSlots(o.optInt("dockSlots", 5));
            JSONArray dockArr = o.optJSONArray("docks");
            if (dockArr != null) {
                for (int i = 0; i < 3 && i < dockArr.length(); i++) {
                    JSONArray page = dockArr.optJSONArray(i);
                    List<String> dst = cfg.docks.get(i);
                    if (page == null) {
                        continue;
                    }
                    for (int j = 0; j < page.length() && dst.size() < 7; j++) {
                        String key = page.optString(j, "");
                        if (key.length() > 0 && !dst.contains(key)) {
                            dst.add(key);
                        }
                    }
                }
            }
            JSONObject icons = o.optJSONObject("appIcons");
            if (icons != null) {
                JSONArray names = icons.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String k = names.optString(i, "");
                        IconRef ref = readIcon(icons.optJSONObject(k));
                        if (k.length() > 0 && ref != null) {
                            cfg.appIcons.put(k, ref);
                        }
                    }
                }
            }
            JSONObject names = o.optJSONObject("appNames");
            if (names != null) {
                JSONArray keys = names.names();
                if (keys != null) {
                    for (int i = 0; i < keys.length(); i++) {
                        String k = keys.optString(i, "");
                        String v = names.optString(k, "").trim();
                        if (k.length() > 0 && v.length() > 0) {
                            cfg.appNames.put(k, v);
                        }
                    }
                }
            }
            JSONArray arr = o.optJSONArray("folders");
            if (arr == null) {
                return cfg;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject f = arr.optJSONObject(i);
                if (f == null) {
                    continue;
                }
                Folder folder = new Folder();
                folder.id = f.optString("id", "");
                folder.name = f.optString("name", "");
                if (folder.id.length() == 0) {
                    continue;
                }
                if (folder.name.trim().length() == 0) {
                    folder.name = "Папка";
                }
                folder.columns = clampFolder(f.optInt("columns", -1));
                folder.labelMode = clampLabel(f.optInt("labelMode", 0));
                folder.titlePos = clampTitle(f.optInt("titlePos", f.optBoolean("titleBottom", false) ? 1 : 0));
                folder.blur = clampBlur(f.optInt("blur", 0));
                folder.anim = clampAnim(f.optInt("anim", 0));
                folder.animSpeed = clampSpeed(f.optInt("animSpeed", 0));
                folder.icon = readIcon(f.optJSONObject("icon"));
                JSONArray entries = f.optJSONArray("entries");
                List<String> tokens = new ArrayList<String>();
                if (entries != null && entries.length() > 0) {
                    for (int j = 0; j < entries.length(); j++) {
                        String t = entries.optString(j, "");
                        if (isApp(t) || isFolder(t)) {
                            tokens.add(t);
                        }
                    }
                } else {
                    JSONArray apps = f.optJSONArray("apps");
                    if (apps != null) {
                        for (int j = 0; j < apps.length(); j++) {
                            String key = apps.optString(j, "");
                            if (key.length() > 0) {
                                tokens.add("a:" + key);
                            }
                        }
                    }
                }
                folder.setEntries(tokens);
                cfg.folders.add(folder);
            }
        } catch (Throwable ignored) {
            return new ConfigStore();
        }
        return cfg;
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("hideMembers", hideMembers);
            o.put("columns", clampGlobal(columns));
            o.put("lockDesktop", lockDesktop);
            o.put("showIcon", showIcon);
            o.put("scrim", clampScrim(scrim));
            o.put("grayScrim", scrim > 0);
            o.put("docksEnabled", docksEnabled);
            o.put("dockSlots", clampSlots(dockSlots));
            JSONArray dockArr = new JSONArray();
            for (int i = 0; i < 3; i++) {
                JSONArray page = new JSONArray();
                List<String> src = docks.get(i);
                int limit = clampSlots(dockSlots);
                for (int j = 0; j < src.size() && j < limit; j++) {
                    page.put(src.get(j));
                }
                dockArr.put(page);
            }
            o.put("docks", dockArr);
            JSONObject icons = new JSONObject();
            for (Map.Entry<String, IconRef> e : appIcons.entrySet()) {
                if (e.getValue() != null && !e.getValue().empty()) {
                    icons.put(e.getKey(), writeIcon(e.getValue()));
                }
            }
            o.put("appIcons", icons);
            JSONObject names = new JSONObject();
            for (Map.Entry<String, String> e : appNames.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) {
                    continue;
                }
                String v = e.getValue().trim();
                if (e.getKey().length() > 0 && v.length() > 0) {
                    names.put(e.getKey(), v);
                }
            }
            o.put("appNames", names);
            JSONArray arr = new JSONArray();
            for (int i = 0; i < folders.size(); i++) {
                Folder f = folders.get(i);
                JSONObject fo = new JSONObject();
                fo.put("id", f.id);
                fo.put("name", f.name == null ? "Папка" : f.name);
                fo.put("columns", clampFolder(f.columns));
                fo.put("labelMode", clampLabel(f.labelMode));
                fo.put("titlePos", clampTitle(f.titlePos));
                fo.put("blur", clampBlur(f.blur));
                fo.put("anim", clampAnim(f.anim));
                fo.put("animSpeed", clampSpeed(f.animSpeed));
                if (f.icon != null && !f.icon.empty()) {
                    fo.put("icon", writeIcon(f.icon));
                }
                JSONArray entries = new JSONArray();
                JSONArray apps = new JSONArray();
                for (int j = 0; j < f.entries.size(); j++) {
                    String t = f.entries.get(j);
                    entries.put(t);
                    if (isApp(t)) {
                        apps.put(payload(t));
                    }
                }
                fo.put("entries", entries);
                fo.put("apps", apps);
                arr.put(fo);
            }
            o.put("folders", arr);
            return o.toString();
        } catch (Throwable t) {
            return DEFAULT_JSON;
        }
    }

    public Folder find(String id) {
        if (id == null) {
            return null;
        }
        for (int i = 0; i < folders.size(); i++) {
            if (id.equals(folders.get(i).id)) {
                return folders.get(i);
            }
        }
        return null;
    }

    /** Папки, которые лежат в меню, а не внутри другой папки. */
    public List<Folder> roots() {
        Set<String> nested = new HashSet<String>();
        for (int i = 0; i < folders.size(); i++) {
            Folder f = folders.get(i);
            for (int j = 0; j < f.entries.size(); j++) {
                if (isFolder(f.entries.get(j))) {
                    nested.add(payload(f.entries.get(j)));
                }
            }
        }
        List<Folder> out = new ArrayList<Folder>();
        for (int i = 0; i < folders.size(); i++) {
            if (!nested.contains(folders.get(i).id)) {
                out.add(folders.get(i));
            }
        }
        return out;
    }

    public String parentName(String id) {
        for (int i = 0; i < folders.size(); i++) {
            Folder f = folders.get(i);
            for (int j = 0; j < f.entries.size(); j++) {
                if (isFolder(f.entries.get(j)) && id.equals(payload(f.entries.get(j)))) {
                    return f.name;
                }
            }
        }
        return null;
    }

    /** true, если положить child внутрь parent зациклит дерево. */
    public boolean wouldCycle(String parentId, String childId) {
        if (parentId == null || childId == null || parentId.equals(childId)) {
            return true;
        }
        return reaches(childId, parentId);
    }

    private boolean reaches(String fromId, String targetId) {
        Folder from = find(fromId);
        if (from == null) {
            return false;
        }
        for (int i = 0; i < from.entries.size(); i++) {
            if (!isFolder(from.entries.get(i))) {
                continue;
            }
            String next = payload(from.entries.get(i));
            if (targetId.equals(next) || reaches(next, targetId)) {
                return true;
            }
        }
        return false;
    }

    public String folderNameOfApp(String key) {
        for (int i = 0; i < folders.size(); i++) {
            if (folders.get(i).apps.contains(key)) {
                return folders.get(i).name;
            }
        }
        return null;
    }

    /** Сколько колонок рисовать внутри папки. */
    public int columnsFor(Folder folder, int count) {
        int configured = folder != null && folder.columns >= 0 ? folder.columns : columns;
        if (configured >= 2 && configured <= 5) {
            return configured;
        }
        if (count <= 1) {
            return 1;
        }
        if (count <= 4) {
            return 2;
        }
        if (count <= 9) {
            return 3;
        }
        if (count <= 16) {
            return 4;
        }
        return 5;
    }

    public boolean docksHaveIcons() {
        for (int i = 0; i < docks.size(); i++) {
            if (!docks.get(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static IconRef readIcon(JSONObject o) {
        if (o == null) {
            return null;
        }
        IconRef ref = new IconRef();
        ref.mode = o.optString("mode", "");
        ref.ref = o.optString("ref", "");
        return ref.empty() ? null : ref;
    }

    private static JSONObject writeIcon(IconRef ref) throws Exception {
        JSONObject o = new JSONObject();
        o.put("mode", ref.mode);
        o.put("ref", ref.ref);
        return o;
    }

    private static int clampGlobal(int v) {
        if (v >= 2 && v <= 5) {
            return v;
        }
        return 0;
    }

    private static int clampFolder(int v) {
        if (v == 0 || (v >= 2 && v <= 5)) {
            return v;
        }
        return -1;
    }

    public static int clampSlots(int v) {
        if (v < 4) {
            return 4;
        }
        if (v > 7) {
            return 7;
        }
        return v;
    }

    public static int clampLabel(int v) {
        if (v < 0 || v > 2) {
            return 0;
        }
        return v;
    }

    public static int clampTitle(int v) {
        if (v == 1 || v == 2) {
            return v;
        }
        return 0;
    }

    public static int clampAlpha(int v) {
        if (v < 0) {
            return 0;
        }
        if (v > 255) {
            return 255;
        }
        return v;
    }

    public static int clampBlur(int v) {
        if (v < 0) {
            return 0;
        }
        if (v > 4) {
            return 4;
        }
        return v;
    }

    public static int clampScrim(int v) {
        if (v < 0 || v > 4) {
            return 0;
        }
        return v;
    }

    public static int clampAnim(int v) {
        if (v < 0 || v > 14) {
            return 0;
        }
        return v;
    }

    public static int clampSpeed(int v) {
        if (v < 0 || v > 4) {
            return 0;
        }
        return v;
    }
}
