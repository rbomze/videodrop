package com.rbomze.videodrop;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One streaming service / app the receiver can forward links to, as defined in services.json.
 * Plain Java (no Android classes) so the matching can be tested on a PC.
 */
public final class VideoService {
    public final String name;
    /** Package ids to try, in order: the first one installed on the TV is used. */
    public final List<String> apps;
    /** A link belongs to this service if it matches (completely) one of these. */
    public final List<Pattern> patterns;
    /** Optional rules that turn the link into what the app expects (autoplay flag, internal link, ...). Applied in order. */
    public final List<Rewrite> rewrites;
    /** Optional text extras added to the intent that opens the app (some apps only read the link when one is present). */
    public final Map<String, String> extras;

    /** If the whole link matches `match`, it is replaced by `to` ($1, $2 ... are the groups of `match`). */
    public static final class Rewrite {
        public final Pattern match;
        public final String to;
        public Rewrite(Pattern match, String to) { this.match = match; this.to = to; }
    }

    public VideoService(String name, List<String> apps, List<Pattern> patterns, List<Rewrite> rewrites, Map<String, String> extras) {
        this.name = name; this.apps = apps; this.patterns = patterns; this.rewrites = rewrites; this.extras = extras;
    }

    public boolean matches(String url) {
        for (Pattern p : patterns) if (p.matcher(url).matches()) return true;
        return false;
    }

    /** The link as it is handed to the app: every rewrite rule that matches is applied, in order. */
    public String target(String url) {
        for (Rewrite r : rewrites) {
            Matcher m = r.match.matcher(url);
            if (m.matches()) url = m.replaceFirst(r.to);
        }
        return url;
    }

    private static final Pattern HOST = Pattern.compile("(?i)^[a-z][a-z0-9+.-]*://(?:[^/?#@]*@)?([^/?#:]+).*", Pattern.DOTALL);

    /** For the log: only the domain of a link, never the path or query ("https://www.zdf.de/x/y?a=b" becomes "www.zdf.de/..."). */
    public static String redact(String url) {
        Matcher m = url == null ? null : HOST.matcher(url);
        return m != null && m.matches() ? m.group(1) + "/..." : "...";
    }

    /** The first service (in file order) that claims this link, or null. */
    public static VideoService find(List<VideoService> services, String url) {
        for (VideoService s : services) if (s.matches(url)) return s;
        return null;
    }
}
