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

import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import canreg.common.qualitycontrol.linkage.FellegiSunterModel.TrainingDiagnostics;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable UI view-model snapshot of a {@link FellegiSunterModel}, formatting
 * EM training diagnostics, term-frequency status, per-variable {@code m}/{@code u}
 * probabilities, bit weights, and active multi-pass blocking rules.
 */
public final class FellegiSunterParametersViewModel {

    public static final class VariableRow {

        private final String variableName;
        private final String algorithm;
        private final boolean useTermFrequency;
        private final double mExact;
        private final double uExact;
        private final double mHighPartial;
        private final double uHighPartial;
        private final double mLowPartial;
        private final double uLowPartial;
        private final double mDisagree;
        private final double uDisagree;
        private final double exactWeightBits;
        private final double disagreeWeightBits;

        public VariableRow(
                String variableName,
                String algorithm,
                boolean useTermFrequency,
                double mExact,
                double uExact,
                double mHighPartial,
                double uHighPartial,
                double mLowPartial,
                double uLowPartial,
                double mDisagree,
                double uDisagree,
                double exactWeightBits,
                double disagreeWeightBits) {
            this.variableName = variableName;
            this.algorithm = algorithm;
            this.useTermFrequency = useTermFrequency;
            this.mExact = mExact;
            this.uExact = uExact;
            this.mHighPartial = mHighPartial;
            this.uHighPartial = uHighPartial;
            this.mLowPartial = mLowPartial;
            this.uLowPartial = uLowPartial;
            this.mDisagree = mDisagree;
            this.uDisagree = uDisagree;
            this.exactWeightBits = exactWeightBits;
            this.disagreeWeightBits = disagreeWeightBits;
        }

        public String getVariableName() {
            return variableName;
        }

        public String getAlgorithm() {
            return algorithm;
        }

        public boolean isUseTermFrequency() {
            return useTermFrequency;
        }

        public double getMExact() {
            return mExact;
        }

        public double getUExact() {
            return uExact;
        }

        public double getMHighPartial() {
            return mHighPartial;
        }

        public double getUHighPartial() {
            return uHighPartial;
        }

        public double getMLowPartial() {
            return mLowPartial;
        }

        public double getULowPartial() {
            return uLowPartial;
        }

        public double getMDisagree() {
            return mDisagree;
        }

        public double getUDisagree() {
            return uDisagree;
        }

        public double getExactWeightBits() {
            return exactWeightBits;
        }

        public double getDisagreeWeightBits() {
            return disagreeWeightBits;
        }

        public Object[] toTableRow() {
            return new Object[]{
                variableName,
                algorithm,
                useTermFrequency ? "Yes" : "No",
                formatProb(mExact),
                formatProb(uExact),
                formatProb(mHighPartial),
                formatProb(uHighPartial),
                formatProb(mLowPartial),
                formatProb(uLowPartial),
                formatProb(mDisagree),
                formatProb(uDisagree),
                formatBits(exactWeightBits),
                formatBits(disagreeWeightBits)
            };
        }
    }

    public static final class BlockingRuleRow {

        private final String ruleName;
        private final String keysDescription;
        private final int maxBucketSize;

        public BlockingRuleRow(String ruleName, String keysDescription, int maxBucketSize) {
            this.ruleName = ruleName;
            this.keysDescription = keysDescription;
            this.maxBucketSize = maxBucketSize;
        }

        public String getRuleName() {
            return ruleName;
        }

        public String getKeysDescription() {
            return keysDescription;
        }

        public int getMaxBucketSize() {
            return maxBucketSize;
        }

        public Object[] toTableRow() {
            return new Object[]{ruleName, keysDescription, maxBucketSize};
        }
    }

    private final String statusText;
    private final String priorLambdaText;
    private final String thresholdsText;
    private final String termFrequencyText;
    private final List<VariableRow> variableRows;
    private final List<BlockingRuleRow> blockingRuleRows;

    private FellegiSunterParametersViewModel(
            String statusText,
            String priorLambdaText,
            String thresholdsText,
            String termFrequencyText,
            List<VariableRow> variableRows,
            List<BlockingRuleRow> blockingRuleRows) {
        this.statusText = statusText;
        this.priorLambdaText = priorLambdaText;
        this.thresholdsText = thresholdsText;
        this.termFrequencyText = termFrequencyText;
        this.variableRows = Collections.unmodifiableList(variableRows);
        this.blockingRuleRows = Collections.unmodifiableList(blockingRuleRows);
    }

    public static FellegiSunterParametersViewModel fromModel(FellegiSunterModel model) {
        if (model == null) {
            return new FellegiSunterParametersViewModel(
                    "No Fellegi-Sunter model configured",
                    "-",
                    "-",
                    "Not loaded",
                    Collections.emptyList(),
                    Collections.emptyList());
        }

        String statusText;
        TrainingDiagnostics d = model.getDiagnostics();
        if (d != null) {
            if (d.isUsedColdStartPriors()) {
                statusText = String.format(Locale.ROOT,
                        "Cold-start priors (%d records; insufficient data/duplicates for EM)",
                        d.getRecordCount());
            } else {
                statusText = String.format(Locale.ROOT,
                        "EM trained (%d records, %d pairs, %d iterations, %s)",
                        d.getRecordCount(),
                        d.getEmCandidatePairs(),
                        d.getEmIterations(),
                        d.isConverged() ? "converged" : "max iterations reached");
            }
        } else {
            statusText = "Configured from XML / default priors (run EM to estimate on registry data)";
        }

        String priorLambdaText = String.format(Locale.ROOT, "%.6f", model.getPriorLambda());
        String thresholdsText = String.format(Locale.ROOT, "%.1f%% / %.1f%%",
                model.getLowerThreshold(), model.getUpperThreshold());

        int tfVarCount = 0;
        TermFrequencyTable tfTable = model.getTermFrequencyTable();
        if (tfTable != null && tfTable.getTotalCounts() != null) {
            for (Map.Entry<String, Integer> entry : tfTable.getTotalCounts().entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0) {
                    tfVarCount++;
                }
            }
        }
        String termFrequencyText = (tfVarCount > 0)
                ? String.format(Locale.ROOT, "Loaded (%d variable%s)", tfVarCount, tfVarCount == 1 ? "" : "s")
                : "Not loaded (using global u probabilities)";

        List<VariableRow> varRows = new ArrayList<>();
        if (model.getVariables() != null) {
            for (FellegiSunterVariableConfig cfg : model.getVariables()) {
                if (cfg == null) {
                    continue;
                }
                varRows.add(new VariableRow(
                        cfg.getVariableName() != null ? cfg.getVariableName() : "",
                        cfg.getAlgorithm() != null ? cfg.getAlgorithm().name() : "",
                        cfg.isUseTermFrequency(),
                        cfg.getMProbability(ComparisonLevel.EXACT),
                        cfg.getUProbability(ComparisonLevel.EXACT),
                        cfg.getMProbability(ComparisonLevel.HIGH_PARTIAL),
                        cfg.getUProbability(ComparisonLevel.HIGH_PARTIAL),
                        cfg.getMProbability(ComparisonLevel.LOW_PARTIAL),
                        cfg.getUProbability(ComparisonLevel.LOW_PARTIAL),
                        cfg.getMProbability(ComparisonLevel.DISAGREE),
                        cfg.getUProbability(ComparisonLevel.DISAGREE),
                        cfg.logWeight(ComparisonLevel.EXACT, null, null),
                        cfg.logWeight(ComparisonLevel.DISAGREE, null, null)));
            }
        }

        List<BlockingRuleRow> ruleRows = new ArrayList<>();
        if (model.getBlockingRules() != null) {
            for (BlockingRule rule : model.getBlockingRules()) {
                if (rule == null) {
                    continue;
                }
                ruleRows.add(new BlockingRuleRow(
                        rule.getName(),
                        formatKeys(rule.getKeySpecs()),
                        rule.getMaxBucketSize()));
            }
        }

        return new FellegiSunterParametersViewModel(
                statusText, priorLambdaText, thresholdsText, termFrequencyText, varRows, ruleRows);
    }

    private static String formatKeys(List<KeySpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < specs.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            KeySpec spec = specs.get(i);
            sb.append(spec.getVariableName())
                    .append(" (")
                    .append(spec.getTransform().name());
            if (spec.getTransform() == KeyTransform.YEAR && spec.getYearRange() > 0) {
                sb.append(" \u00b1").append(spec.getYearRange());
            }
            sb.append(')');
        }
        return sb.toString();
    }

    public static String formatProb(double prob) {
        return String.format(Locale.ROOT, "%.4f", prob);
    }

    public static String formatBits(double bits) {
        return String.format(Locale.ROOT, "%+.2f", bits);
    }

    public String getStatusText() {
        return statusText;
    }

    public String getPriorLambdaText() {
        return priorLambdaText;
    }

    public String getThresholdsText() {
        return thresholdsText;
    }

    public String getTermFrequencyText() {
        return termFrequencyText;
    }

    public List<VariableRow> getVariableRows() {
        return variableRows;
    }

    public List<BlockingRuleRow> getBlockingRuleRows() {
        return blockingRuleRows;
    }
}
