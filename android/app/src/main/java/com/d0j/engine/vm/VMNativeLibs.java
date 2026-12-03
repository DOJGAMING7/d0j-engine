package com.d0j.engine.vm;

import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Extracts the first supported ABI's native libraries from a hosted APK. */
public final class VMNativeLibs {
    private VMNativeLibs() {}

    public static int extract(String[] apkPaths, File destDir) throws IOException {
        int total = 0;
        for (String path : apkPaths) {
            if (path == null || path.trim().isEmpty()) continue;
            total += extract(path, destDir);
        }
        return total;
    }

    public static int extract(String apkPath, File destDir) throws IOException {
        File target = destDir;
        if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Cannot create " + target);

        String[] abis;
        if (Build.VERSION.SDK_INT >= 21) abis = Build.SUPPORTED_ABIS;
        else abis = new String[] { Build.CPU_ABI };

        ZipFile zip = new ZipFile(apkPath);
        try {
            Map<String, List<ZipEntry>> byAbi = new LinkedHashMap<String, List<ZipEntry>>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("lib/")) continue;
                String[] parts = name.split("/");
                if (parts.length != 3 || parts[2].length() == 0) continue;
                List<ZipEntry> bucket = byAbi.get(parts[1]);
                if (bucket == null) {
                    bucket = new ArrayList<ZipEntry>();
                    byAbi.put(parts[1], bucket);
                }
                bucket.add(entry);
            }

            for (String abi : abis) {
                List<ZipEntry> bucket = byAbi.get(abi);
                if (bucket == null) continue;
                for (ZipEntry entry : bucket) {
                    String[] parts = entry.getName().split("/");
                    File out = new File(target, parts[2]);
                    InputStream in = zip.getInputStream(entry);
                    try {
                        copy(in, out);
                    } finally {
                        in.close();
                    }
                    try {
                        out.setExecutable(true, false);
                    } catch (SecurityException ignored) { }
                }
                return bucket.size();
            }
            return 0;
        } finally {
            zip.close();
        }
    }

    /** Result of attempting to preload the extracted native libraries. */
    public static final class PreloadResult {
        private final String stage;

        PreloadResult(String stage) { this.stage = stage; }

        public String stage() { return stage; }
    }

    /**
     * Loads only real ELF libraries into this process. Packed games ship
     * encrypted payloads (libgame-*.so starts with packer magic, not 0x7f ELF)
     * that the guest's own libloader decrypts at runtime; handing those to the
     * dynamic linker fails and would hide the real failure stage.
     */
    public static PreloadResult preload(File dir) {
        StringBuilder stage = new StringBuilder("LIBS_PRELOAD_START");
        if (dir == null || !dir.isDirectory()) {
            return new PreloadResult(stage.append("|NO_LIB_DIR").toString());
        }
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return new PreloadResult(stage.append("|EMPTY_LIB_DIR").toString());
        }
        List<File> realElf = new ArrayList<File>();
        for (File file : files) {
            if (file == null || !file.isFile()) continue;
            String name = file.getName();
            if (!name.endsWith(".so")) continue;
            if (!isElf(file)) {
                stage.append("|SKIP_NON_ELF:").append(name);
                continue;
            }
            realElf.add(file);
        }
        // The unpacker has to be first: it installs the decryption path that
        // the encrypted payloads rely on.
        java.util.Collections.sort(realElf, new java.util.Comparator<File>() {
            @Override public int compare(File left, File right) {
                return loadRank(left.getName()) - loadRank(right.getName());
            }
        });
        int loaded = 0;
        for (File file : realElf) {
            try {
                System.load(file.getAbsolutePath());
                loaded++;
                stage.append("|LOAD_OK:").append(file.getName());
            } catch (Throwable e) {
                stage.append("|LOAD_FAIL:").append(file.getName()).append(":").append(describe(e));
            }
        }
        stage.append("|LIBS_PRELOADED:").append(loaded).append("/").append(realElf.size());
        return new PreloadResult(stage.toString());
    }

    private static int loadRank(String name) {
        if ("libloader.so".equals(name)) return 0;
        if (name.startsWith("libc++")) return 1;
        return 2;
    }

    private static boolean isElf(File file) {
        InputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            byte[] magic = new byte[4];
            int read = 0;
            while (read < 4) {
                int count = in.read(magic, read, 4 - read);
                if (count <= 0) return false;
                read += count;
            }
            return (magic[0] & 0xff) == 0x7f && magic[1] == 'E' && magic[2] == 'L' && magic[3] == 'F';
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static String describe(Throwable e) {
        String message = String.valueOf(e.getMessage());
        return e.getClass().getSimpleName() + (message.isEmpty() ? "" : ":" + message);
    }

    private static void copy(InputStream in, File out) throws IOException {
        FileOutputStream stream = new FileOutputStream(out);
        try {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = in.read(buffer)) != -1) stream.write(buffer, 0, count);
        } finally {
            stream.close();
        }
    }
}
