package local.shutter.redirect;

import android.content.ComponentName;
import android.content.Intent;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Method;

public class ShutterRedirectHook implements IXposedHookLoadPackage {

    private static final String PROP_KEY = "persist.sys.shutter_target";
    private static final String ORIG_PKG = "com.sonymobile.photopro";
    private static final String ORIG_MAIN = "com.sonymobile.photopro.PhotoProGestureTriggerActivity";
    private static final String ORIG_LOCK = "com.sonymobile.photopro.PhotoProGestureTriggerActivityOnLockScreen";

    private static final String APQ_PKG  = "jp.co.sony.mc.cameraapq";
    private static final String APQ_MAIN = "jp.co.sony.mc.camera.CameraGestureTriggerActivity";
    private static final String APQ_LOCK = "jp.co.sony.mc.camera.CameraGestureTriggerActivityOnLockScreen";

    private static Method sPropGetMethod;

    private static String getTarget() {
        try {
            if (sPropGetMethod == null) {
                Class<?> sp = Class.forName("android.os.SystemProperties");
                sPropGetMethod = sp.getMethod("get", String.class, String.class);
            }
            Object val = sPropGetMethod.invoke(null, PROP_KEY, "apq");
            return val instanceof String ? (String) val : "apq";
        } catch (Throwable t) {
            return "apq";
        }
    }

    private static void rewriteIfShutter(Intent intent) {
        if (intent == null) return;
        if (!"apq".equals(getTarget())) return;

        String action = intent.getAction();
        if (Intent.ACTION_MAIN.equals(action)
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            return;
        }

        ComponentName cmp = intent.getComponent();
        String pkg = cmp != null ? cmp.getPackageName() : intent.getPackage();
        if (!ORIG_PKG.equals(pkg)) return;

        String cls = cmp != null ? cmp.getClassName() : "";
        boolean isLock = ORIG_LOCK.equals(cls)
                || "android.media.action.STILL_IMAGE_CAMERA_SECURE".equals(action)
                || cls.endsWith("GestureTriggerActivityOnLockScreen");
        boolean isMain = ORIG_MAIN.equals(cls)
                || "android.media.action.STILL_IMAGE_CAMERA".equals(action)
                || cls.endsWith("GestureTriggerActivity");

        if (!isLock && !isMain) return;

        String newCls = isLock ? APQ_LOCK : APQ_MAIN;
        intent.setPackage(APQ_PKG);
        intent.setComponent(new ComponentName(APQ_PKG, newCls));
        XposedBridge.log("ShutterRedirect: -> " + APQ_PKG + "/" + newCls);
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName)) return;

        boolean hooked = false;

        try {
            Class<?> ctrl = XposedHelpers.findClass(
                    "com.android.server.wm.ActivityStartController", lpparam.classLoader);
            XposedBridge.hookAllMethods(ctrl, "obtainStarter", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Intent) {
                        rewriteIfShutter((Intent) param.args[0]);
                    }
                }
            });
            XposedBridge.log("ShutterRedirect: hooked ActivityStartController.obtainStarter");
            hooked = true;
        } catch (Throwable t) {
            XposedBridge.log("ShutterRedirect: obtainStarter hook failed: " + t.getMessage());
        }

        if (!hooked) {
            try {
                Class<?> starter = XposedHelpers.findClass(
                        "com.android.server.wm.ActivityStarter", lpparam.classLoader);
                XposedBridge.hookAllMethods(starter, "executeRequest", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                            try {
                                Intent intent = (Intent) XposedHelpers.getObjectField(param.args[0], "intent");
                                rewriteIfShutter(intent);
                                XposedHelpers.setObjectField(param.args[0], "activityInfo", null);
                                XposedHelpers.setObjectField(param.args[0], "resolveInfo", null);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                });
                XposedBridge.log("ShutterRedirect: hooked ActivityStarter.executeRequest");
            } catch (Throwable t) {
                XposedBridge.log("ShutterRedirect: executeRequest hook failed: " + t.getMessage());
            }
        }
    }
}
