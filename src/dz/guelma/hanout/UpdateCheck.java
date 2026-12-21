package dz.guelma.hanout;

import java.util.List;
import java.util.Map;

/** Pure update.json parsing/comparison:
 *  {versionCode, versionName, apkUrl? | apkParts?, notes, mandatory, size?, sha256?}.
 *  apkParts = ordered HTTPS URLs of base64 text parts that concatenate
 *  (in order) to the base64 of the APK — used because the GitHub push
 *  channel is text-only, so the APK ships as base64 parts in the repo.
 *  Returns null when malformed, not HTTPS, or not newer. JVM-testable. */
public final class UpdateCheck {
    private UpdateCheck() {}

    public static final String UPDATE_URL =
            "https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/update.json";

    public static class Info {
        public int versionCode;
        public String versionName = "", apkUrl = "", notes = "", sha256 = "";
        public boolean mandatory;
        public long size;
        /** Ordered base64 part URLs; empty when legacy apkUrl is used. */
        public java.util.List<String> apkParts = new java.util.ArrayList<String>();
    }

    public static Info parse(String json, int installedCode) {
        try {
            if (json == null || json.trim().isEmpty()) return null;
            Map<String, Object> o = JsonMini.asMap(JsonMini.parse(json));
            if (o == null) return null;
            Info u = new Info();
            Object vc = o.get("versionCode");
            if (vc instanceof Number) u.versionCode = ((Number) vc).intValue();
            else if (vc instanceof String) {
                try { u.versionCode = Integer.parseInt(((String) vc).trim()); }
                catch (Exception e) { return null; }
            } else return null;
            u.versionName = JsonMini.str(o, "versionName");
            u.apkUrl = JsonMini.str(o, "apkUrl").trim();
            u.sha256 = JsonMini.str(o, "sha256").trim().toLowerCase(java.util.Locale.US);
            Object m = o.get("mandatory");
            u.mandatory = Boolean.TRUE.equals(m) || "true".equals(String.valueOf(m));
            Object sz = o.get("size");
            if (sz instanceof Number) u.size = ((Number) sz).longValue();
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
            Object parts = o.get("apkParts");
            if (parts != null) {
                if (!(parts instanceof List)) return null;
                List<?> list = (List<?>) parts;
                if (list.isEmpty() || list.size() > 64) return null;
                for (Object item : list) {
                    if (!(item instanceof String)) return null;
                    String url = ((String) item).trim();
                    if (!url.startsWith("https://")) return null;
                    u.apkParts.add(url);
                }
            }
            if (u.versionCode <= installedCode) return null;
            if (u.apkParts.isEmpty() && !u.apkUrl.startsWith("https://")) return null;
            if (!u.sha256.isEmpty() && !u.sha256.matches("[0-9a-f]{64}")) return null;
            return u;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isNewer(int remoteCode, int installedCode) {
        return remoteCode > installedCode;
    }
}
