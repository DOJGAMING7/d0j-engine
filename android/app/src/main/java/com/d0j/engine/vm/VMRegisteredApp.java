package com.d0j.engine.vm;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One APK registered in the D0J virtual host. */
public final class VMRegisteredApp {
    public String packageName = "";
    public String label = "";
    public String apkPath = "";
    public final List<String> splitApkPaths = new ArrayList<String>();
    public String nativeLibraryDir = "";
    public String versionName = "";
    public long versionCode = 0;
    public int processIndex = 0;
    public String launchActivity = "";
    public final List<String> activities = new ArrayList<String>();

    // Identity copied from the APK archive at install time. A standalone APK
    // is not installed in the system package manager, so every one of these
    // must come from getPackageArchiveInfo(), never from a PM lookup.
    public String applicationClass = "";
    public int applicationTheme = 0;
    public int targetSdk = 0;
    public int minSdk = 0;
    public String primaryCpuAbi = "";
    public String dataDir = "";
    public String extractedLibDir = "";
    public final Map<String, Integer> activityThemes = new LinkedHashMap<String, Integer>();

    public JSONObject toJson() throws Exception {
        JSONObject value = new JSONObject();
        value.put("packageName", packageName);
        value.put("label", label);
        value.put("apkPath", apkPath);
        value.put("splitApkPaths", new JSONArray(splitApkPaths));
        value.put("nativeLibraryDir", nativeLibraryDir);
        value.put("versionName", versionName);
        value.put("versionCode", versionCode);
        value.put("processIndex", processIndex);
        value.put("process", ":p" + processIndex);
        value.put("launchActivity", launchActivity);
        value.put("activities", new JSONArray(activities));
        value.put("applicationClass", applicationClass);
        value.put("applicationTheme", applicationTheme);
        value.put("targetSdk", targetSdk);
        value.put("minSdk", minSdk);
        value.put("primaryCpuAbi", primaryCpuAbi);
        value.put("dataDir", dataDir);
        value.put("extractedLibDir", extractedLibDir);
        JSONObject themes = new JSONObject();
        for (Map.Entry<String, Integer> entry : activityThemes.entrySet()) {
            themes.put(entry.getKey(), entry.getValue());
        }
        value.put("activityThemes", themes);
        return value;
    }

    /** DexClassLoader accepts a colon-separated list of installed APK paths. */
    public String apkClassPath() {
        StringBuilder builder = new StringBuilder(apkPath == null ? "" : apkPath);
        for (String split : splitApkPaths) {
            if (split == null || split.trim().isEmpty()) continue;
            builder.append(':').append(split);
        }
        return builder.toString();
    }

    public static VMRegisteredApp fromJson(JSONObject value) throws Exception {
        VMRegisteredApp entry = new VMRegisteredApp();
        entry.packageName = value.optString("packageName", "");
        entry.label = value.optString("label", "");
        entry.apkPath = value.optString("apkPath", "");
        entry.nativeLibraryDir = value.optString("nativeLibraryDir", "");
        JSONArray splits = value.optJSONArray("splitApkPaths");
        if (splits != null) {
            for (int i = 0; i < splits.length(); i++) entry.splitApkPaths.add(splits.optString(i, ""));
        }
        entry.versionName = value.optString("versionName", "");
        entry.versionCode = value.optLong("versionCode", 0);
        entry.processIndex = value.optInt("processIndex", 0);
        entry.launchActivity = value.optString("launchActivity", "");
        JSONArray array = value.optJSONArray("activities");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) entry.activities.add(array.optString(i, ""));
        }
        entry.applicationClass = value.optString("applicationClass", "");
        entry.applicationTheme = value.optInt("applicationTheme", 0);
        entry.targetSdk = value.optInt("targetSdk", 0);
        entry.minSdk = value.optInt("minSdk", 0);
        entry.primaryCpuAbi = value.optString("primaryCpuAbi", "");
        entry.dataDir = value.optString("dataDir", "");
        entry.extractedLibDir = value.optString("extractedLibDir", "");
        JSONObject themes = value.optJSONObject("activityThemes");
        if (themes != null) {
            java.util.Iterator<String> keys = themes.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                entry.activityThemes.put(key, themes.optInt(key, 0));
            }
        }
        return entry;
    }
}
