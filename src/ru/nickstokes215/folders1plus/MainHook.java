package ru.nickstokes215.folders1plus;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed-модуль только для com.android.launcher 15.8.24.
 * Классический API IXposedHookLoadPackage, LSPosed его по-прежнему грузит.
 */
public class MainHook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.launcher".equals(lpparam.packageName)) {
            return;
        }
        try {
            DrawerHooks.install(lpparam.classLoader);
            XposedBridge.log("DrawerFolders: хуки поставлены на " + lpparam.packageName);
        } catch (Throwable t) {
            XposedBridge.log("DrawerFolders: не удалось поставить хуки");
            XposedBridge.log(t);
        }
    }
}
