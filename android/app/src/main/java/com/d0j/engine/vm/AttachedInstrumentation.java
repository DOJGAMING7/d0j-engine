package com.d0j.engine.vm;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Used only after VMHookInstaller confirms that framework hooks attached. */
public final class AttachedInstrumentation implements VMInstrumentation {
    private static final Map<String, Integer> HOSTED = new ConcurrentHashMap<String, Integer>();
    private static volatile Context hostContext;

    @Override public boolean isReady() { return true; }

    @Override public String missingReason() { return ""; }

    @Override public boolean startActivity(Context context, VMRegisteredApp app, String activityName, int processIndex) {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(context.getPackageName(), VMHookInstaller.proxyActivity(processIndex)));
        intent.putExtra("vmPackage", app.packageName);
        intent.putExtra("vmActivity", activityName);
        intent.putExtra("processIndex", processIndex);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            hostContext = context.getApplicationContext();
            HOSTED.put(app.packageName, Integer.valueOf(processIndex));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override public void stop(String packageName) {
        if (packageName == null) return;
        Integer index = HOSTED.remove(packageName);
        // Finish the visible proxy first so the user does not keep a dead panel,
        // then kill our own hosted process. No other app is touched.
        try { VMProxyActivity.finishAll(); } catch (Throwable ignored) { }
        if (index != null) {
            try { VMAutoKill.killHostProcess(hostContext, index.intValue()); }
            catch (Throwable ignored) { }
        }
    }
}
