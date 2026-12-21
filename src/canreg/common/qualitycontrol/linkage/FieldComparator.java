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

import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;

/**
 * Maps pairwise field values to discrete {@link ComparisonLevel} outcomes
 * for Fellegi–Sunter scoring and EM estimation.
 */
public final class FieldComparator {

    private FieldComparator() {
    }

    /**
     * Discrete comparison outcome together with optional agreed normalized value for TF lookup.
     */
    public static final class ComparisonOutcome {

        private final ComparisonLevel level;
        private final String agreedNormalizedValue;

        public ComparisonOutcome(ComparisonLevel level, String agreedNormalizedValue) {
            this.level = level;
            this.agreedNormalizedValue = agreedNormalizedValue;
        }

        public ComparisonLevel getLevel() {
            return level;
        }

        public String getAgreedNormalizedValue() {
            return agreedNormalizedValue;
        }
    }

    /**
     * Evaluates two raw field strings under the specified comparator algorithm.
     */
    public static ComparisonOutcome compare(
            CompareAlgorithms algorithm,
            String raw1,
            String raw2,
            int yearRange,
            String unknownCode) {
        String s1 = (raw1 != null) ? raw1.trim() : "";
        String s2 = (raw2 != null) ? raw2.trim() : "";
        if (s1.isEmpty() || s2.isEmpty()
                || (unknownCode != null && (s1.equals(unknownCode) || s2.equals(unknownCode)))) {
            return new ComparisonOutcome(ComparisonLevel.MISSING, null);
        }

        CompareAlgorithms alg = (algorithm != null) ? algorithm : CompareAlgorithms.alpha;
        switch (alg) {
            case exact:
                return compareExact(s1, s2);
            case soundex:
                return comparePhoneticExactFirst(s1, s2, StringComparators.soundexMatches(s1, s2));
            case double_metaphone:
                return comparePhoneticExactFirst(s1, s2, StringComparators.doubleMetaphoneMatches(s1, s2));
            case cologne_phonetic:
                return comparePhoneticExactFirst(s1, s2, StringComparators.colognePhoneticMatches(s1, s2));
            case damerau_levenshtein:
                return compareDamerauLevenshtein(s1, s2);
            case code:
                return compareCode(s1, s2);
            case number:
                return compareNumber(s1, s2);
            case date:
                return compareDate(s1, s2, yearRange);
            case jaro_winkler:
            case alpha:
            default:
                return compareNameJaroWinkler(s1, s2);
        }
    }

    /**
     * Returns {@code true} when first and family names appear swapped across two records.
     */
    public static boolean isNameSwap(String first1, String fam1, String first2, String fam2) {
        String nFirst1 = StringComparators.normalize(first1);
        String nFam1 = StringComparators.normalize(fam1);
        String nFirst2 = StringComparators.normalize(first2);
        String nFam2 = StringComparators.normalize(fam2);
        if (nFirst1.isEmpty() || nFam1.isEmpty() || nFirst2.isEmpty() || nFam2.isEmpty()) {
            return false;
        }
        return StringComparators.jaroWinklerSimilarity(nFirst1, nFam2) >= 0.90
                && StringComparators.jaroWinklerSimilarity(nFam1, nFirst2) >= 0.90;
    }

    private static ComparisonOutcome compareExact(String s1, String s2) {
        String n1 = StringComparators.normalize(s1);
        String n2 = StringComparators.normalize(s2);
        if (n1.equals(n2)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, n1);
        }
        return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
    }

    private static ComparisonOutcome comparePhoneticExactFirst(String s1, String s2, boolean phoneticMatch) {
        String n1 = StringComparators.normalize(s1);
        String n2 = StringComparators.normalize(s2);
        if (n1.equals(n2)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, n1);
        }
        if (phoneticMatch) {
            return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
        }
        return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
    }

    private static ComparisonOutcome compareNameJaroWinkler(String s1, String s2) {
        String n1 = StringComparators.normalize(s1);
        String n2 = StringComparators.normalize(s2);
        if (n1.equals(n2)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, n1);
        }
        double jw = StringComparators.jaroWinklerSimilarity(n1, n2);
        if (jw >= 0.92 || StringComparators.doubleMetaphoneMatches(n1, n2)) {
            return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
        }
        if (jw >= 0.80) {
            return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
        }
        return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
    }

    private static ComparisonOutcome compareDamerauLevenshtein(String s1, String s2) {
        String n1 = StringComparators.normalize(s1);
        String n2 = StringComparators.normalize(s2);
        if (n1.equals(n2)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, n1);
        }
        double sim = StringComparators.damerauLevenshteinSimilarity(n1, n2);
        if (sim >= 0.85) {
            return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
        }
        if (sim >= 0.70) {
            return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
        }
        return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
    }

    private static ComparisonOutcome compareCode(String s1, String s2) {
        String n1 = StringComparators.normalize(s1);
        String n2 = StringComparators.normalize(s2);
        if (n1.equals(n2)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, n1);
        }
        int bigLen = Math.max(n1.length(), n2.length());
        int smallLen = Math.min(n1.length(), n2.length());
        int score = 0;
        boolean fromStart = true;
        for (int i = 0; i < smallLen; i++) {
            if (n1.charAt(i) == n2.charAt(i)) {
                score += 2;
                if (fromStart) {
                    score++;
                }
            } else {
                fromStart = false;
            }
        }
        int pct = (bigLen > 0) ? (100 * score) / (3 * bigLen) : 0;
        if (pct >= 70) {
            return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
        }
        if (pct >= 40) {
            return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
        }
        return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
    }

    private static ComparisonOutcome compareNumber(String s1, String s2) {
        String n1Str = StringComparators.normalize(s1);
        String n2Str = StringComparators.normalize(s2);
        if (n1Str.equals(n2Str)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, n1Str);
        }
        try {
            long n1 = Long.parseLong(n1Str);
            long n2 = Long.parseLong(n2Str);
            if (n1 == n2) {
                return new ComparisonOutcome(ComparisonLevel.EXACT, Long.toString(n1));
            }
            long maxAbs = Math.max(Math.abs(n1), Math.abs(n2));
            if (maxAbs == 0) {
                return new ComparisonOutcome(ComparisonLevel.EXACT, "0");
            }
            double relDiff = Math.abs(n1 - n2) / (double) maxAbs;
            if (relDiff <= 0.05) {
                return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
            }
            if (relDiff <= 0.25) {
                return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
            }
            return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
        } catch (NumberFormatException ex) {
            return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
        }
    }

    private static ComparisonOutcome compareDate(String s1, String s2, int yearRange) {
        if (s1.length() < 8 || s2.length() < 8) {
            return new ComparisonOutcome(ComparisonLevel.MISSING, null);
        }
        String d1 = s1.substring(0, 8);
        String d2 = s2.substring(0, 8);
        if (d1.equals(d2)) {
            return new ComparisonOutcome(ComparisonLevel.EXACT, d1);
        }

        String yr1 = d1.substring(0, 4);
        String yr2 = d2.substring(0, 4);
        String mon1 = d1.substring(4, 6);
        String mon2 = d2.substring(4, 6);
        String day1 = d1.substring(6, 8);
        String day2 = d2.substring(6, 8);

        boolean monthUnknown = isUnknownDatePart(mon1) || isUnknownDatePart(mon2);
        boolean dayUnknown = isUnknownDatePart(day1) || isUnknownDatePart(day2);

        if (yr1.equals(yr2)) {
            if (monthUnknown) {
                return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
            }
            if (mon1.equals(mon2)) {
                if (dayUnknown || isReversedTwoDigits(day1, day2)) {
                    return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
                }
                return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
            }
            if (!dayUnknown && mon1.equals(day2) && day1.equals(mon2)) {
                return new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
            }
            return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
        }

        try {
            int y1 = Integer.parseInt(yr1);
            int y2 = Integer.parseInt(yr2);
            if (yearRange > 0 && Math.abs(y1 - y2) <= yearRange) {
                return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
            }
            if (yr1.charAt(0) == yr2.charAt(0)
                    && isReversedTwoDigits(yr1.substring(2, 4), yr2.substring(2, 4))
                    && !monthUnknown && mon1.equals(mon2)
                    && !dayUnknown && day1.equals(day2)) {
                return new ComparisonOutcome(ComparisonLevel.LOW_PARTIAL, null);
            }
        } catch (NumberFormatException ex) {
            return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
        }
        return new ComparisonOutcome(ComparisonLevel.DISAGREE, null);
    }

    private static boolean isUnknownDatePart(String part) {
        return "00".equals(part) || "99".equals(part);
    }

    private static boolean isReversedTwoDigits(String a, String b) {
        return a.length() == 2 && b.length() == 2
                && a.charAt(0) == b.charAt(1) && a.charAt(1) == b.charAt(0);
    }
}
