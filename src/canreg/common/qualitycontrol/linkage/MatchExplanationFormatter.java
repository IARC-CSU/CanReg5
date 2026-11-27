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

import canreg.common.qualitycontrol.linkage.MatchExplanation.FieldContribution;
import java.util.Locale;

/**
 * Formats {@link MatchExplanation} objects into aligned multi-line text suitable for
 * display in clerical review views such as {@code ComparePatientsInternalFrame}.
 */
public final class MatchExplanationFormatter {

    private MatchExplanationFormatter() {
    }

    /**
     * Renders a human-readable breakdown of a patient pair comparison.
     *
     * @param explanation  per-field comparison explanation
     * @param fsSearcher   optional Fellegi–Sunter searcher used to label decision zones
     *                     ({@code PROBABLE_MATCH}, {@code CLERICAL_REVIEW}, {@code NON_MATCH})
     */
    public static String format(MatchExplanation explanation, FellegiSunterPersonSearch fsSearcher) {
        if (explanation == null) {
            return "";
        }
        boolean isFs = fsSearcher != null
                || FellegiSunterPersonSearch.class.getSimpleName().equals(explanation.getMethodName());

        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "Match Method: %s | Score: %.2f%%",
                explanation.getMethodName(), explanation.getTotalScore()));
        if (explanation.isBlockedOut()) {
            sb.append(" | Status: BLOCKED");
        } else if (fsSearcher != null) {
            sb.append(" | Zone: ").append(formatDecision(fsSearcher.classifyScore(explanation.getTotalScore())));
        }
        sb.append('\n');

        if (isFs) {
            sb.append(String.format(Locale.ROOT, "%-14s %-18s %-16s %-16s %-10s %s%n",
                    "Variable", "Algorithm", "Original", "Candidate", "Match", "Weight (bits)"));
        } else {
            sb.append(String.format(Locale.ROOT, "%-14s %-18s %-16s %-16s %-10s %s%n",
                    "Variable", "Algorithm", "Original", "Candidate", "Sim %", "Contrib %"));
        }
        sb.append("--------------------------------------------------------------------------------------\n");

        for (FieldContribution fc : explanation.getContributions()) {
            String varName = truncate(fc.getVariableName(), 14);
            String alg = truncate(fc.getAlgorithm() != null ? fc.getAlgorithm().name() : "", 18);
            String v1 = truncate(fc.getValue1(), 16);
            String v2 = truncate(fc.getValue2(), 16);

            if (fc.isBlockedFailed()) {
                sb.append(String.format(Locale.ROOT, "%-14s %-18s %-16s %-16s %-10s %s%n",
                        varName, alg, v1, v2, "BLOCK", "0.00 (BLOCK_FAIL)"));
            } else if (fc.isMissing()) {
                sb.append(String.format(Locale.ROOT, "%-14s %-18s %-16s %-16s %-10s %s%n",
                        varName, alg, v1, v2, "MISSING", "0.00"));
            } else if (isFs) {
                String simLabel = formatLevelLabel(fc.getSimilarity());
                sb.append(String.format(Locale.ROOT, "%-14s %-18s %-16s %-16s %-10s %+.2f%n",
                        varName, alg, v1, v2, simLabel, fc.getContribution()));
            } else {
                sb.append(String.format(Locale.ROOT, "%-14s %-18s %-16s %-16s %-10.1f %.2f%%%n",
                        varName, alg, v1, v2, fc.getSimilarity(), fc.getContribution()));
            }
        }
        return sb.toString();
    }

    private static String formatDecision(FellegiSunterPersonSearch.MatchDecision decision) {
        switch (decision) {
            case PROBABLE_MATCH:
                return "PROBABLE MATCH";
            case CLERICAL_REVIEW:
                return "CLERICAL REVIEW";
            case NON_MATCH:
            default:
                return "NON-MATCH";
        }
    }

    private static String formatLevelLabel(float similarity) {
        if (similarity >= 99.0f) {
            return "EXACT";
        }
        if (similarity >= 70.0f) {
            return "HIGH_PART";
        }
        if (similarity >= 30.0f) {
            return "LOW_PART";
        }
        return "DISAGREE";
    }

    private static String truncate(String s, int maxLen) {
        if (s == null || s.isEmpty()) {
            return "-";
        }
        if (s.length() <= maxLen) {
            return s;
        }
        return s.substring(0, maxLen - 1) + "~";
    }
}
