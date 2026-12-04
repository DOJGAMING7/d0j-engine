package com.d0j.engine.vm;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.d0j.engine.D0JGameHud;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Host entry point. It never pretends to be the game: it prepares the installed
 * APK's classloader, attempts a real Activity substitution inside this process,
 * and falls back to an honest status panel with in-window controls.
 */
public class VMProxyActivity extends Activity {
    private static final List<WeakReference<VMProxyActivity>> LIVE =
            new CopyOnWriteArrayList<WeakReference<VMProxyActivity>>();

    protected int processIndex() { return 0; }

    /** Called on hosting failure so the user never returns to a stale panel. */
    public static void finishAll() {
        for (WeakReference<VMProxyActivity> ref : LIVE) {
            VMProxyActivity activity = ref.get();
            if (activity != null) {
                try { activity.finish(); } catch (Throwable ignored) { }
            }
        }
        LIVE.clear();
    }

    @Override protected void onResume() {
        super.onResume();
        LIVE.add(new WeakReference<VMProxyActivity>(this));
        VMActivityInputInjector.bind(this);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VMLifecycleMonitor.install(this, processIndex());
        VMHosting.installCrashRecorder(this);
        if (VMHosting.isDisabled(this)) {
            // Never pretend this is a redirect: an external launch would run the
            // game outside our UID, where /proc/self/mem is not our process.
            // Show the containment reason and let the user retry in-window.
            String reason = VMHosting.reason(this);
            String stage = VMHosting.stage(this);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(Color.parseColor("#0B0E0F"));
            panel.setPadding(32, 48, 32, 48);
            TextView view = new TextView(this);
            view.setText("In-window hosting stopped\n" + (reason.isEmpty() ? "UNKNOWN" : reason)
                    + "\n\nStage: " + (stage.isEmpty() ? "none" : stage));
            view.setTextColor(Color.parseColor("#9A9AA2"));
            view.setTextSize(13f);
            panel.addView(view);
            Button retry = new Button(this);
            retry.setText("Retry in-window");
            retry.setOnClickListener(new android.view.View.OnClickListener() {
                @Override public void onClick(android.view.View ignored) {
                    VMHosting.reset(VMProxyActivity.this);
                    int index = processIndex();
                    Class<?> proxy = index == 1 ? VMProxyActivity1.class
                            : index == 2 ? VMProxyActivity2.class
                            : index == 3 ? VMProxyActivity3.class : VMProxyActivity0.class;
                    Intent again = new Intent(VMProxyActivity.this, proxy)
                            .putExtra("vmPackage", getIntent().getStringExtra("vmPackage"))
                            .putExtra("vmActivity", getIntent().getStringExtra("vmActivity"))
                            .putExtra("processIndex", index)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(again);
                    finish();
                }
            });
            panel.addView(retry);
            setContentView(panel);
            return;
        }
        Intent incoming = getIntent();
        String pkg = incoming == null ? null : incoming.getStringExtra("vmPackage");
        String act = incoming == null ? null : incoming.getStringExtra("vmActivity");
        if (pkg == null) pkg = "";
        if (act == null) act = "";

        boolean substitute = incoming != null && incoming.getBooleanExtra("vmSubstitute", false);
        String detail = "D0J VM host · :p" + processIndex() + "\n" + pkg;
        if (!substitute && !pkg.isEmpty() && !act.isEmpty()) {
            // The HUD belongs to the game Activity, never to this dark status
            // panel. Attaching it here leaves a menu over a black screen when
            // the game dies after onCreate.
            VMHosting.markStage(this, "PROXY_SUBSTITUTION_REQUESTED");
            try {
                // The hook must be installed in this process too: the game
                // Activity is created here, not in the client's main process.
                VMHosting.markStage(this, "PROXY_ATTACH_START");
                VMHookInstaller.attach(this);
                VMHosting.markStage(this, "PROXY_ATTACH_DONE");
                VMHosting.markStage(this, "PROXY_PREPARE_START");
                boolean prepared = VMCore.get(this).prepare(pkg);
                VMHosting.markStage(this, "PROXY_PREPARE_DONE:" + prepared);
                if (!prepared) {
                    detail = "Host prepare failed · " + pkg
                            + "\nReason: " + (VMHosting.reason(this).isEmpty() ? "see stage" : VMHosting.reason(this))
                            + "\nStage: " + VMHosting.stage(this);
                } else {
                    Intent real = new Intent()
                            .setComponent(new ComponentName(getPackageName(), VMHookInstaller.proxyActivity(processIndex())))
                            .putExtra("vmPackage", pkg)
                            .putExtra("vmActivity", act)
                            .putExtra("processIndex", processIndex())
                            .putExtra("vmSubstitute", true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(real);
                    VMHosting.markStage(this, "PROXY_SUBSTITUTION_STARTED");
                    detail = "Hosting " + pkg + "\nAttempting real game Activity inside this window";
                }
            } catch (Throwable e) {
                detail = "Host substitution unavailable: " + String.valueOf(e.getMessage());
            }
        }

        TextView view = new TextView(this);
        view.setText(detail);
        view.setTextColor(Color.parseColor("#9A9AA2"));
        view.setBackgroundColor(Color.parseColor("#0B0E0F"));
        view.setPadding(32, 48, 32, 48);
        view.setTextSize(15f);
        setContentView(view);
    }

    @Override protected void onDestroy() {
        for (WeakReference<VMProxyActivity> ref : LIVE) {
            if (ref.get() == this) { LIVE.remove(ref); break; }
        }
        D0JGameHud.detach(this);
        super.onDestroy();
    }
}
