package dz.guelma.hanout;

import java.util.List;
import java.util.Map;

/** Pure update.json parsing/comparison:
 *  {versionCode, versionName, apkUrl? | apkParts?, notes, mandatory,
 *   size, sha256}. size + sha256 are REQUIRED and part/apk URLs are
 *  pinned to this repo on raw.githubusercontent.com — a publish that
 *  omits the hash or points elsewhere is rejected, never silently
 *  downgraded to TLS-only. apkParts = ordered HTTPS URLs of base64
 *  text parts that concatenate (in order) to the base64 of the APK.
 *  Returns null when malformed or not newer. JVM-testable. */
public final class UpdateCheck {
    private UpdateCheck() {}

    public static final String UPDATE_URL =
            "https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/update.json";
    static final String HOST_PREFIX =
            "https://raw.githubusercontent.com/Guelma-Dev/calc-_/";

    public static class Info {
        public int versionCode;
        public String versionName = "", apkUrl = "", notes = "", sha256 = "";
        public boolean mandatory;
        public long size;
        /** Ordered base64 part URLs; empty when legacy apkUrl is used. */
        public java.util.List<String> apkParts = new java.util.ArrayList<String>();
    }

    private static Long integral(Object o) {
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            if (d != Math.floor(d) || d < 0 || d > 100000000000L) return null;
            return (long) d;
        }
        if (o instanceof String) {
            try {
                long v = Long.parseLong(((String) o).trim());
                return v < 0 ? null : v;
            } catch (Exception e) { return null; }
        }
        return null;
    }

    public static Info parse(String json, int installedCode) {
        try {
            if (json == null || json.trim().isEmpty()) return null;
            Map<String, Object> o = JsonMini.asMap(JsonMini.parse(json));
            if (o == null) return null;
            Info u = new Info();
            Long vc = integral(o.get("versionCode"));
            if (vc == null || vc > 1000000) return null;
            u.versionCode = vc.intValue();
            u.versionName = JsonMini.str(o, "versionName");
            if (u.versionName.length() > 32) return null;
            u.apkUrl = JsonMini.str(o, "apkUrl").trim();
            u.sha256 = JsonMini.str(o, "sha256").trim()
                    .toLowerCase(java.util.Locale.US);
            Object m = o.get("mandatory");
            u.mandatory = Boolean.TRUE.equals(m) || "true".equals(String.valueOf(m));
            Long sz = integral(o.get("size"));
            if (sz == null || sz <= 0 || sz > 200L * 1024 * 1024) return null;
            u.size = sz;
            Object n = o.get("notes");
            if (n instanceof List) {
                StringBuilder sb = new StringBuilder();
                for (Object item : (List<?>) n) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(String.valueOf(item));
                }
                u.notes = sb.toString();
            } else if (n != null) {
                u.notes = String.valueOf(n);
            }
            if (u.notes.length() > 2000) u.notes = u.notes.substring(0, 2000);
            Object parts = o.get("apkParts");
            if (parts != null) {
                if (!(parts instanceof List)) return null;
                List<?> list = (List<?>) parts;
                if (list.isEmpty() || list.size() > 64) return null;
                for (Object item : list) {
                    if (!(item instanceof String)) return null;
                    String url = ((String) item).trim();
                    if (!url.startsWith(HOST_PREFIX)) return null;
                    u.apkParts.add(url);
                }
            }
            if (u.versionCode <= installedCode) return null;
            if (u.apkParts.isEmpty() && !u.apkUrl.startsWith(HOST_PREFIX))
                return null;
            if (!u.sha256.matches("[0-9a-f]{64}")) return null;
            return u;
        } catch (Throwable e) {
            return null;
        }
    }

    public static boolean isNewer(int remoteCode, int installedCode) {
        return remoteCode > installedCode;
    }

    /** Optional update deferred by the owner: same version stays quiet
     *  until the defer expiry; a newer version or a mandatory flag
     *  always prompts. Manual check bypasses this entirely. */
    public static boolean shouldPrompt(Info u, long deferredCode,
                                       long deferredUntil, long now) {
        if (u == null) return false;
        if (u.mandatory) return true;
        return !(u.versionCode == deferredCode && now < deferredUntil);
    }

    public static final long DEFER_MS = 3L * 86400000L;
    public static final long FAILURE_ANNOUNCE_AFTER_MS = 7L * 86400000L;

    /** Announce a silently failing update channel once it has been
     *  broken a week (no successful check), at most once a day. */
    public static boolean shouldAnnounceFailure(long lastOkTs,
                                                long firstAttemptTs,
                                                long lastAnnouncedTs,
                                                long now) {
        long since = lastOkTs > 0 ? lastOkTs : firstAttemptTs;
        if (since <= 0) return false;
        if (now - since < FAILURE_ANNOUNCE_AFTER_MS) return false;
        return now - lastAnnouncedTs >= 86400000L;
    }
}
