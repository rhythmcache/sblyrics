package io.github.rhythmcache.sblyrics;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class XposedInit implements IXposedHookLoadPackage {

    private static final String PKG = "com.android.systemui";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        try {
            if (lp == null || !PKG.equals(lp.packageName)) return;
            if (!lp.packageName.equals(lp.processName)) return;
            XposedBridge.log("SBLyrics: loading into " + lp.processName);
            try {
                StatusBarHooks.install(lp.classLoader);
            } catch (Throwable t) {
                XposedBridge.log("SBLyrics: StatusBarHooks install failed: " + t);
                XposedBridge.log(t);
            }
            try {
                MediaHooks.install(lp.classLoader);
            } catch (Throwable t) {
                XposedBridge.log("SBLyrics: MediaHooks install failed: " + t);
                XposedBridge.log(t);
            }
        } catch (Throwable t) {
            XposedBridge.log("SBLyrics: handleLoadPackage failed: " + t);
            XposedBridge.log(t);
        }
    }
}
