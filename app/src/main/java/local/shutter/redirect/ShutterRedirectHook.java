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
        boolean isLock = "android.media.action.STILL_IMAGE_CAMERA_SECURE".equals(action)
                || cls.contains("Lock");
        boolean isShutter = isLock
                || "android.media.action.STILL_IMAGE_CAMERA".equals(action)
                || cls.contains("Gesture")
                || cls.contains("Image");

        if (!isShutter) return;

        intent.setPackage(APQ_PKG);
        intent.setComponent(new ComponentName(APQ_PKG, isLock ? APQ_LOCK : APQ_MAIN));
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName)) return;

        try {
            Class<?> starter = XposedHelpers.findClass(
                    "com.android.server.wm.ActivityStarter", lpparam.classLoader);
            XposedBridge.hookAllMethods(starter, "execute", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object req = XposedHelpers.getObjectField(param.thisObject, "mRequest");
                        if (req != null) {
                            Intent intent = (Intent) XposedHelpers.getObjectField(req, "intent");
                            rewriteIfShutter(intent);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedBridge.log("ShutterRedirect: hooked ActivityStarter.execute in system_server");
        } catch (Throwable t) {
            XposedBridge.log("ShutterRedirect: hook failed: " + t.getMessage());
        }
    }
}
