package com.d0j.engine.vm;

import android.content.Context;

import java.io.File;

/**
 * Kills a hosted :pN process from the client process. Both processes share the
 * app UID, so a signal to our own child is permitted without root. This is an
 * auto-kill of OUR host, never of another installed app.
 */
public final class VMAutoKill {
    private VMAutoKill() { }

    public static boolean killHostProcess(Context context, int index) {
        if (context == null) return false;
        String name = context.getPackageName() + (index < 0 ? ":vmdaemon" : ":p" + index);
        int pid = findPid(name);
        if (pid <= 0) {
            VMHosting.markStage(context, "AUTO_KILL_NO_PID:" + name);
            return false;
        }
        return kill(context, pid, "AUTO_KILL:" + name + ":" + pid);
    }

    /** Returns the pid of our own process with this exact /proc cmdline. */
    public static int findPid(String processName) {
        File[] entries = new File("/proc").listFiles();
        if (entries == null) return -1;
        for (File entry : entries) {
            String name = entry.getName();
            if (name.isEmpty() || name.charAt(0) < '0' || name.charAt(0) > '9') continue;
            String cmdline = readTrim(new File(entry, "cmdline"));
            if (processName.equals(cmdline)) {
                try { return Integer.parseInt(name); } catch (NumberFormatException ignored) { }
            }
        }
        return -1;
    }

    private static boolean kill(Context context, int pid, String stage) {
        try {
            android.os.Process.sendSignal(pid, 9);
            VMHosting.markStage(context, stage);
            return true;
        } catch (Throwable first) {
            try {
                Runtime.getRuntime().exec(new String[] { "kill", "-9", String.valueOf(pid) });
                VMHosting.markStage(context, stage + ":SHELL");
                return true;
            } catch (Throwable second) {
                VMHosting.markStage(context, "AUTO_KILL_FAIL:" + pid + ":" + second.getClass().getSimpleName());
                return false;
            }
        }
    }

    private static String readTrim(File file) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            byte[] buffer = new byte[256];
            int count = in.read(buffer);
            if (count <= 0) return "";
            int end = 0;
            while (end < count && buffer[end] != 0) end++;
            return new String(buffer, 0, end, "UTF-8").trim();
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }
}
