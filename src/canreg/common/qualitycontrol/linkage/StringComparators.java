/**
 * CanReg5 - a tool to input, store, check and analyse cancer registry data.
 * Copyright (C) 2008-2026  International Agency for Research on Cancer
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package canreg.common.qualitycontrol.linkage;

import canreg.common.Soundex;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
import org.apache.commons.codec.language.ColognePhonetic;
import org.apache.commons.codec.language.DoubleMetaphone;

/**
 * Stateless string normalization, similarity metrics, and phonetic encoders
 * used by CanReg5 record linkage.
 */
public final class StringComparators {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final double JARO_WINKLER_PREFIX_SCALE = 0.1;
    private static final double JARO_WINKLER_BOOST_THRESHOLD = 0.7;
    private static final int JARO_WINKLER_MAX_PREFIX = 4;

    private StringComparators() {
    }

    /**
     * Trims input, decomposes Unicode accents (NFD), removes combining marks,
     * and converts characters to uppercase using {@link Locale#ROOT}.
     */
    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD);
        String stripped = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        return stripped.toUpperCase(Locale.ROOT);
    }

    /**
     * Computes Jaro similarity in {@code [0.0, 1.0]} after normalization.
     */
    public static double jaroSimilarity(String s1, String s2) {
        String a = normalize(s1);
        String b = normalize(s2);
        int lenA = a.length();
        int lenB = b.length();
        if (lenA == 0 && lenB == 0) {
            return 1.0;
        }
        if (lenA == 0 || lenB == 0) {
            return 0.0;
        }
        if (a.equals(b)) {
            return 1.0;
        }

        int matchDistance = Math.max(0, Math.max(lenA, lenB) / 2 - 1);
        boolean[] matchedA = new boolean[lenA];
        boolean[] matchedB = new boolean[lenB];

        int matches = 0;
        for (int i = 0; i < lenA; i++) {
            int start = Math.max(0, i - matchDistance);
            int end = Math.min(i + matchDistance + 1, lenB);
            for (int j = start; j < end; j++) {
                if (!matchedB[j] && a.charAt(i) == b.charAt(j)) {
                    matchedA[i] = true;
                    matchedB[j] = true;
                    matches++;
                    break;
                }
            }
        }

        if (matches == 0) {
            return 0.0;
        }

        double transpositions = 0.0;
        int k = 0;
        for (int i = 0; i < lenA; i++) {
            if (!matchedA[i]) {
                continue;
            }
            while (!matchedB[k]) {
                k++;
            }
            if (a.charAt(i) != b.charAt(k)) {
                transpositions += 1.0;
            }
            k++;
        }

        double m = matches;
        return ((m / lenA) + (m / lenB) + ((m - transpositions / 2.0) / m)) / 3.0;
    }

    /**
     * Computes Jaro–Winkler similarity in {@code [0.0, 1.0]} after normalization.
     */
    public static double jaroWinklerSimilarity(String s1, String s2) {
        String a = normalize(s1);
        String b = normalize(s2);
        double jaro = jaroSimilarity(a, b);
        if (jaro < JARO_WINKLER_BOOST_THRESHOLD) {
            return jaro;
        }
        int prefixLimit = Math.min(JARO_WINKLER_MAX_PREFIX, Math.min(a.length(), b.length()));
        int prefix = 0;
        while (prefix < prefixLimit && a.charAt(prefix) == b.charAt(prefix)) {
            prefix++;
        }
        return Math.min(1.0, jaro + prefix * JARO_WINKLER_PREFIX_SCALE * (1.0 - jaro));
    }

    /**
     * Jaro–Winkler similarity scaled to an integer percentage {@code [0, 100]}.
     */
    public static int jaroWinklerPercent(String s1, String s2) {
        if (normalize(s1).isEmpty() || normalize(s2).isEmpty()) {
            return 0;
        }
        return (int) Math.round(100.0 * jaroWinklerSimilarity(s1, s2));
    }

    /**
     * Computes Optimal String Alignment (restricted Damerau–Levenshtein) edit distance
     * after normalization, counting adjacent transpositions as cost 1.
     */
    public static int damerauLevenshteinDistance(String s1, String s2) {
        String a = normalize(s1);
        String b = normalize(s2);
        int lenA = a.length();
        int lenB = b.length();
        if (lenA == 0) {
            return lenB;
        }
        if (lenB == 0) {
            return lenA;
        }

        int[][] d = new int[lenA + 1][lenB + 1];
        for (int i = 0; i <= lenA; i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= lenB; j++) {
            d[0][j] = j;
        }

        for (int i = 1; i <= lenA; i++) {
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                char cb = b.charAt(j - 1);
                int cost = (ca == cb) ? 0 : 1;
                int best = Math.min(
                        Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1),
                        d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == cb) {
                    best = Math.min(best, d[i - 2][j - 2] + cost);
                }
                d[i][j] = best;
            }
        }
        return d[lenA][lenB];
    }

    /**
     * Normalized Damerau–Levenshtein similarity in {@code [0.0, 1.0]}.
     */
    public static double damerauLevenshteinSimilarity(String s1, String s2) {
        String a = normalize(s1);
        String b = normalize(s2);
        int maxLen = Math.max(a.length(), b.length());
        if (maxLen == 0) {
            return 1.0;
        }
        int dist = damerauLevenshteinDistance(a, b);
        return Math.max(0.0, 1.0 - ((double) dist / maxLen));
    }

    /**
     * Normalized Damerau–Levenshtein similarity scaled to {@code [0, 100]}.
     */
    public static int damerauLevenshteinPercent(String s1, String s2) {
        if (normalize(s1).isEmpty() || normalize(s2).isEmpty()) {
            return 0;
        }
        return (int) Math.round(100.0 * damerauLevenshteinSimilarity(s1, s2));
    }

    /**
     * Computes Double Metaphone primary (and distinct alternate, if present) keys.
     * Returns an empty array when the input has no encodable Latin letters.
     */
    public static String[] doubleMetaphoneKeys(String input) {
        String norm = normalize(input);
        if (norm.isEmpty()) {
            return new String[0];
        }
        DoubleMetaphone dm = new DoubleMetaphone();
        String primary = dm.doubleMetaphone(norm, false);
        String alternate = dm.doubleMetaphone(norm, true);
        boolean hasPrimary = primary != null && !primary.isEmpty();
        boolean hasAlternate = alternate != null && !alternate.isEmpty() && !alternate.equals(primary);
        if (!hasPrimary && !hasAlternate) {
            return new String[0];
        }
        if (hasPrimary && hasAlternate) {
            return new String[]{primary, alternate};
        }
        return new String[]{hasPrimary ? primary : alternate};
    }

    /**
     * Returns {@code true} if any non-empty Double Metaphone key overlaps between {@code s1} and {@code s2}.
     */
    public static boolean doubleMetaphoneMatches(String s1, String s2) {
        String[] keys1 = doubleMetaphoneKeys(s1);
        String[] keys2 = doubleMetaphoneKeys(s2);
        if (keys1.length == 0 || keys2.length == 0) {
            return false;
        }
        for (String k1 : keys1) {
            for (String k2 : keys2) {
                if (k1.equals(k2)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Computes the Cologne Phonetic key (adapted for German/Central European names).
     * Returns {@code ""} if input cannot be encoded.
     */
    public static String colognePhoneticKey(String input) {
        String norm = normalize(input);
        if (norm.isEmpty()) {
            return "";
        }
        ColognePhonetic cp = new ColognePhonetic();
        String encoded = cp.colognePhonetic(norm);
        return (encoded != null) ? encoded : "";
    }

    /**
     * Returns {@code true} if both inputs produce identical non-empty Cologne Phonetic keys.
     */
    public static boolean colognePhoneticMatches(String s1, String s2) {
        String k1 = colognePhoneticKey(s1);
        String k2 = colognePhoneticKey(s2);
        return !k1.isEmpty() && k1.equals(k2);
    }

    /**
     * Computes English Soundex safely after accent stripping. Returns {@code ""} instead of {@code null}
     * for non-Latin or non-alphabetic inputs.
     */
    public static String soundexKey(String input) {
        String norm = normalize(input);
        if (norm.isEmpty()) {
            return "";
        }
        String code = Soundex.soundex(norm);
        return (code != null) ? code : "";
    }

    /**
     * Null-safe Soundex equality check.
     */
    public static boolean soundexMatches(String s1, String s2) {
        String k1 = soundexKey(s1);
        String k2 = soundexKey(s2);
        return !k1.isEmpty() && k1.equals(k2);
    }
}
