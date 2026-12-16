package ru.nickstokes215.folders1plus;

import android.content.Context;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Локализация: английский как универсальный запасной для языков кроме русского. */
public final class L {

    private static final Map<String, String> EN = new HashMap<>();

    static {
        // Основные заголовки и кнопки
        EN.put("Папки в меню", "Folders in Drawer");
        EN.put("Папка", "Folder");
        EN.put("ПОВЕДЕНИЕ", "BEHAVIOR");
        EN.put("СЕТКА ВНУТРИ ПАПКИ", "GRID INSIDE FOLDER");
        EN.put("Авто", "Auto");
        EN.put("Прятать приложения из меню", "Hide apps from drawer");
        EN.put("Они остаются внутри папки и в подсказках не дублируются.", "They stay inside the folder and are not duplicated in search.");
        EN.put("Перезапустить лаунчер", "Restart launcher");
        EN.put("Пока пусто. Новая папка появится в меню на свою букву.", "Empty for now. A new folder will appear in the drawer under its letter.");
        EN.put("Удалить", "Delete");
        EN.put("Удалить «", "Delete “");
        EN.put("Приложения останутся в меню, просто без этой папки.", "Apps will stay in the drawer, just without this folder.");
        EN.put("Заблокировать стол и меню", "Lock home screen and drawer");
        EN.put("Долгое нажатие не двигает значки. Замок сам на экране не висит: он всплывает у значка, который удержали. Удержи замок — правки открыты до следующей блокировки экрана.", "Long press does not move icons. The lock does not stay on screen: it pops up next to the icon you held. Hold the lock — edits stay open until the next screen lock.");
        EN.put("Иконки и имена", "Icons and names");
        EN.put("Иконка", "Icon");
        EN.put("Своя иконка", "Custom icon");
        EN.put("Иконка приложения", "App icon");
        EN.put("Выбрать иконку", "Choose icon");
        EN.put("Сохранить", "Save");
        EN.put("Без", "None");
        EN.put("Без анимации", "No animation");
        EN.put("Без размытия", "No blur");
        EN.put("Быстрая", "Fast");
        EN.put("АНИМАЦИЯ", "ANIMATION");
        EN.put("В папке пока пусто", "Folder is empty");
        EN.put("Добавить папку внутрь", "Add folder inside");
        // Добавляй остальные по мере необходимости. Непереведённые остаются на русском только для ru-локали.
    }

    private L() {}

    /** Возвращает английский перевод, если язык системы не русский. Иначе исходную строку. */
    public static String get(Context c, String ru) {
        if (c == null || ru == null) return ru;
        String lang = Locale.getDefault().getLanguage();
        if ("ru".equals(lang)) {
            return ru;
        }
        String en = EN.get(ru);
        return en != null ? en : ru; // fallback to original if no translation yet
    }
}
