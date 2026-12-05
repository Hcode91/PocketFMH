package net.pocket.fmhy;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tidies addresses typed or pasted by the user. */
final class Urls {
    /** One or more scheme prefixes, including broken ones like "https//" or "https:/". */
    private static final Pattern SCHEMES = Pattern.compile("^(?i)\\s*((?:https?(?::/{0,3}|/{1,3}))+)");

    /**
     * Fixes pasted addresses: "https://https://site", "https://https//site", "http//site", spaces and
     * line breaks; adds https:// when there's no scheme. Keeps the last scheme the user gave (http or https).
     */
    static String clean(String s) {
        if (s == null) return "";
        s = s.trim().replaceAll("\\s+", "");
        if (s.isEmpty()) return s;
        Matcher m = SCHEMES.matcher(s);
        String scheme = "https";
        if (m.lookingAt() && m.group(1).length() > 0) {
            String pre = m.group(1).toLowerCase(Locale.ROOT);
            // the last scheme named wins (someone pasting an http:// link into a box that started with https://)
            int lastHttps = pre.lastIndexOf("https"), lastHttp = pre.lastIndexOf("http");
            scheme = lastHttp > lastHttps ? "http" : "https";
            String rest = s.substring(m.end());
            if (rest.isEmpty()) return "";
            return scheme + "://" + rest;
        }
        if (s.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) return s; // other schemes (ftp://, file://) as given
        return "https://" + s;
    }
}
