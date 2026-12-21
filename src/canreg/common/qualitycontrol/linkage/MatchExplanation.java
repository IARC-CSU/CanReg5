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
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Per-variable scoring breakdown explaining how two patient records matched.
 */
public class MatchExplanation implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String methodName;
    private final float totalScore;
    private final boolean blockedOut;
    private final List<FieldContribution> contributions;

    public MatchExplanation(
            String methodName,
            float totalScore,
            boolean blockedOut,
            List<FieldContribution> contributions) {
        this.methodName = methodName;
        this.totalScore = totalScore;
        this.blockedOut = blockedOut;
        this.contributions = (contributions != null)
                ? Collections.unmodifiableList(new ArrayList<>(contributions))
                : Collections.emptyList();
    }

    public String getMethodName() {
        return methodName;
    }

    public float getTotalScore() {
        return totalScore;
    }

    public boolean isBlockedOut() {
        return blockedOut;
    }

    public List<FieldContribution> getContributions() {
        return contributions;
    }

    public String toSummaryString() {
        StringBuilder sb = new StringBuilder();
        sb.append(methodName).append(" score=").append(String.format("%.2f%%", totalScore));
        if (blockedOut) {
            sb.append(" [BLOCKED]");
        }
        for (FieldContribution fc : contributions) {
            sb.append("; ").append(fc.getVariableName()).append("(").append(fc.getAlgorithm()).append("): ");
            if (fc.isBlockedFailed()) {
                sb.append("BLOCK_FAIL");
            } else if (fc.isMissing()) {
                sb.append("MISSING");
            } else {
                sb.append(String.format("sim=%.1f%%, contrib=%.2f", fc.getSimilarity(), fc.getContribution()));
            }
        }
        return sb.toString();
    }

    /**
     * Individual field contribution inside a {@link MatchExplanation}.
     */
    public static final class FieldContribution implements Serializable {

        private static final long serialVersionUID = 1L;

        private final String variableName;
        private final CompareAlgorithms algorithm;
        private final String value1;
        private final String value2;
        private final float similarity;
        private final float weight;
        private final float contribution;
        private final boolean missing;
        private final boolean blockedFailed;

        public FieldContribution(
                String variableName,
                CompareAlgorithms algorithm,
                String value1,
                String value2,
                float similarity,
                float weight,
                float contribution,
                boolean missing,
                boolean blockedFailed) {
            this.variableName = variableName;
            this.algorithm = algorithm;
            this.value1 = value1;
            this.value2 = value2;
            this.similarity = similarity;
            this.weight = weight;
            this.contribution = contribution;
            this.missing = missing;
            this.blockedFailed = blockedFailed;
        }

        public String getVariableName() {
            return variableName;
        }

        public CompareAlgorithms getAlgorithm() {
            return algorithm;
        }

        public String getValue1() {
            return value1;
        }

        public String getValue2() {
            return value2;
        }

        public float getSimilarity() {
            return similarity;
        }

        public float getWeight() {
            return weight;
        }

        public float getContribution() {
            return contribution;
        }

        public boolean isMissing() {
            return missing;
        }

        public boolean isBlockedFailed() {
            return blockedFailed;
        }
    }
}
