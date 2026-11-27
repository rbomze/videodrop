package com.rbomze.videodrop;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** Loads the list of services from services.json, which is bundled in the APK (app/src/main/assets). */
public final class ServiceConfig {
    public final List<VideoService> services = new ArrayList<>();
    /** Query parameters removed from every link before it is matched (tracking, referrers). */
    public final List<String> stripParams = new ArrayList<>();
    /** Problems found while reading (bad JSON, bad pattern, ...); empty when all is fine. */
    public final List<String> problems = new ArrayList<>();

    public static ServiceConfig load(Context c) {
        ServiceConfig cfg = new ServiceConfig();
        try (InputStream in = c.getAssets().open("services.json")) {
            cfg.parse(read(in));
        } catch (Exception e) {
            cfg.problems.add("services.json is broken: " + e.getMessage());
        }
        return cfg;
    }

    private void parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        JSONArray strip = root.optJSONArray("stripParams");
        if (strip != null) for (int i = 0; i < strip.length(); i++) stripParams.add(strip.getString(i).trim());
        JSONArray arr = root.getJSONArray("services");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            String name = o.optString("name", "").trim();
            String where = "Service #" + (i + 1) + (name.isEmpty() ? "" : " (" + name + ")");
            try {
                if (name.isEmpty()) throw new IllegalArgumentException("no name");
                List<String> apps = strings(o, "apps", "app");
                List<String> pats = strings(o, "patterns", "pattern");
                if (apps.isEmpty()) throw new IllegalArgumentException("no apps");
                if (pats.isEmpty()) throw new IllegalArgumentException("no patterns");
                List<Pattern> compiled = new ArrayList<>();
                for (String p : pats) compiled.add(Pattern.compile(p, Pattern.CASE_INSENSITIVE));
                List<VideoService.Rewrite> rewrites = new ArrayList<>();
                JSONArray rws = o.optJSONArray("rewrite");
                if (rws == null && o.optJSONObject("rewrite") != null) rws = new JSONArray().put(o.getJSONObject("rewrite"));
                if (rws != null) for (int k = 0; k < rws.length(); k++) {
                    JSONObject rw = rws.getJSONObject(k);
                    rewrites.add(new VideoService.Rewrite(Pattern.compile(rw.getString("match"), Pattern.CASE_INSENSITIVE), rw.getString("to")));
                }
                Map<String, String> extras = new LinkedHashMap<>();
                JSONObject ex = o.optJSONObject("extras");
                if (ex != null) for (Iterator<String> it = ex.keys(); it.hasNext(); ) { String key = it.next(); extras.put(key, ex.getString(key)); }
                services.add(new VideoService(name, apps, compiled, rewrites, extras));
            } catch (Exception e) {
                problems.add(where + " skipped: " + e.getMessage());
            }
        }
    }

    /** Accepts either an array under `plural` or a single string under `singular`. */
    private static List<String> strings(JSONObject o, String plural, String singular) throws JSONException {
        List<String> out = new ArrayList<>();
        JSONArray a = o.optJSONArray(plural);
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.getString(i).trim());
        else if (o.has(singular)) out.add(o.getString(singular).trim());
        else if (o.has(plural)) out.add(o.getString(plural).trim());
        out.removeIf(String::isEmpty);
        return out;
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[4096]; int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        return o.toString("UTF-8");
    }

    // ---- which of a service's apps is installed ----

    /** Package ids of this service's apps that are installed (and enabled) on this device, in the order of the file. */
    public static List<String> installed(PackageManager pm, VideoService s) {
        List<String> out = new ArrayList<>();
        for (String id : s.apps) {
            try {
                PackageInfo pi = pm.getPackageInfo(id, 0);
                if (pi.applicationInfo != null && pi.applicationInfo.enabled) out.add(id);
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        return out;
    }

    public static String version(PackageManager pm, String pkg) {
        try { return pm.getPackageInfo(pkg, 0).versionName; } catch (Exception e) { return null; }
    }
}
