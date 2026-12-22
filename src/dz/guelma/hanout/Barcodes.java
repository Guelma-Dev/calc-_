package dz.guelma.hanout;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Single barcode canonicalization used on SAVE and on LOOKUP everywhere.
 *  Pure Java — JVM-testable.
 *
 *  Canonical form:
 *   - Arabic-Indic (٠١٢٣), Eastern Arabic (۰۱۲۳) and fullwidth (０１２３)
 *     digits folded to ASCII; spaces/hyphens/underscores removed.
 *   - UPC-E (8 digits, number system 0/1, valid check digit) expanded to
 *     UPC-A (12), then to EAN-13 with leading 0.
 *   - GTIN-14 with leading 0 -> EAN-13; UPC-A (12) -> EAN-13 (leading 0).
 *   - EAN-8 stays 8 digits; EAN-13 stays 13.
 *   - Anything else (non-digit, odd length) returned cleaned as-is so
 *     legacy/manual codes still match themselves. */
public final class Barcodes {
    private Barcodes() {}

    public static String foldDigits(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '٠' && c <= '٩') sb.append((char) ('0' + c - '٠'));
            else if (c >= '۰' && c <= '۹') sb.append((char) ('0' + c - '۰'));
            else if (c >= '０' && c <= '９') sb.append((char) ('0' + c - '０'));
            else sb.append(c);
        }
        return sb.toString();
    }

    /** Cleaned only: folded digits, no spaces/hyphens. */
    public static String clean(String code) {
        if (code == null) return "";
        return foldDigits(code).trim()
                .replace(" ", "").replace("-", "").replace("_", "")
                .replace("\u00A0", "").replace("\t", "");
    }

    public static boolean allDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++)
            if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        return true;
    }

    public static String canonical(String code) {
        String c = clean(code);
        if (c.isEmpty() || !allDigits(c)) return c;
        if (c.length() == 14 && c.charAt(0) == '0') c = c.substring(1);
        if (c.length() == 12) return "0" + c;                 // UPC-A -> EAN-13
        if (c.length() == 8) {
            String upca = expandUpcE(c);
            if (upca != null) return "0" + upca;              // UPC-E -> EAN-13
            return c;                                         // EAN-8
        }
        return c;
    }

    /** UPC-E (NS + 6 digits + check) -> UPC-A 12 digits, or null if the
     *  code is not a valid UPC-E (bad number system or check digit). */
    public static String expandUpcE(String c) {
        if (c == null || c.length() != 8 || !allDigits(c)) return null;
        char ns = c.charAt(0);
        if (ns != '0' && ns != '1') return null;
        String d = c.substring(1, 7); // 6 compressed digits
        char last = d.charAt(5);
        String mfr, item;
        if (last == '0' || last == '1' || last == '2') {
            mfr = d.substring(0, 2) + last + "00";
            item = "00" + d.substring(2, 5);
        } else if (last == '3') {
            mfr = d.substring(0, 3) + "00";
            item = "000" + d.substring(3, 5);
        } else if (last == '4') {
            mfr = d.substring(0, 4) + "0";
            item = "0000" + d.charAt(4);
        } else {
            mfr = d.substring(0, 5);
            item = "0000" + last;
        }
        String upca11 = ns + mfr + item;
        if (upca11.length() != 11) return null;
        int check = gtinCheckDigit(upca11);
        if (check != c.charAt(7) - '0') return null;
        return upca11 + check;
    }

    /** GTIN check digit for a body (without check digit), any length. */
    public static int gtinCheckDigit(String body) {
        int sum = 0;
        boolean triple = true; // rightmost body digit is weighted x3
        for (int i = body.length() - 1; i >= 0; i--) {
            int d = body.charAt(i) - '0';
            sum += triple ? d * 3 : d;
            triple = !triple;
        }
        return (10 - (sum % 10)) % 10;
    }

    /** All legacy spellings that must match this code: canonical first,
     *  then cleaned original, UPC-A form, GTIN-14 form, zero-stripped and
     *  zero-padded 8/12/13/14. Used for byBarcode/off_cache lookups so rows
     *  saved before canonicalization still match. */
    public static List<String> variants(String code) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        String c = clean(code);
        if (c.isEmpty()) return new ArrayList<String>(out);
        out.add(canonical(c));
        out.add(c);
        if (allDigits(c)) {
            String stripped = c.replaceFirst("^0+(?!$)", "");
            out.add(stripped);
            int[] lens = {8, 12, 13, 14};
            for (int len : lens) {
                if (stripped.length() < len) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = stripped.length(); i < len; i++) sb.append('0');
                    out.add(sb.append(stripped).toString());
                }
            }
            if (c.length() == 13 && c.charAt(0) == '0') out.add(c.substring(1));
            if (c.length() == 12) out.add("0" + c);
            if (c.length() == 14 && c.charAt(0) == '0') out.add(c.substring(1));
            String upca = expandUpcE(c);
            if (upca != null) { out.add(upca); out.add("0" + upca); }
        }
        out.remove("");
        return new ArrayList<String>(out);
    }

    /** GTIN-shaped: 8/12/13/14 digits (EAN-8, UPC-A, EAN-13, GTIN-14). */
    public static boolean isGtinShaped(String code) {
        String c = clean(code);
        return allDigits(c) && (c.length() == 8 || c.length() == 12
                || c.length() == 13 || c.length() == 14);
    }

    /** Check-digit validation for a GTIN-shaped code. An 8-digit code is
     *  valid as EAN-8 (check digit) or as UPC-E (expandable). */
    public static boolean isValidGtin(String code) {
        String c = clean(code);
        if (!isGtinShaped(c)) return false;
        if (c.length() == 8 && expandUpcE(c) != null) return true;
        return gtinCheckDigit(c.substring(0, c.length() - 1))
                == c.charAt(c.length() - 1) - '0';
    }

    /** Manual entry gate: a GTIN-shaped code must pass its check digit
     *  (one wrong digit must never register a phantom product), unless
     *  it already matches a shop product. Short internal codes are
     *  accepted only when they already exist in the shop. */
    public static boolean manualCodeAcceptable(String code, boolean shopHit) {
        String c = clean(code);
        if (c.isEmpty()) return false;
        if (shopHit) return true;
        return isValidGtin(c);
    }

    public static boolean sameCode(String a, String b) {
        String ca = canonical(a), cb = canonical(b);
        return !ca.isEmpty() && ca.equals(cb);
    }
}
