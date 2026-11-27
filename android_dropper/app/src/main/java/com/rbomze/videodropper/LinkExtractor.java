package com.rbomze.videodropper;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the link in whatever text another app shares. Apps usually add a title or a sentence
 * before or after it ("I thought you might like … https://…"), so this picks out just the
 * first http(s) link. It does not look at the host: the TV decides what it can open.
 * Plain Java (no Android classes).
 */
public class LinkExtractor {
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);

    /** The first link in the text, or null. */
    public static String extract(String text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        while (m.find()) {
            // drop punctuation that belongs to the sentence, not to the link
            String u = m.group().replaceAll("[)\\]}>.,;:!?'\"]+$", "");
            if (u.matches("(?i)https?://[^/?#]+.*")) return u;
        }
        return null;
    }
}
