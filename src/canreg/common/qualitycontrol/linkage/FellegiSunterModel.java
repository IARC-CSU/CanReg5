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

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Complete serialized configuration and trained parameter state for
 * {@link FellegiSunterPersonSearch}.
 */
public class FellegiSunterModel implements Serializable {

    private static final long serialVersionUID = 1L;

    private double priorLambda = 0.002;
    private float lowerThreshold = 50.0f;
    private float upperThreshold = 85.0f;
    private List<FellegiSunterVariableConfig> variables = new ArrayList<>();
    private List<BlockingRule> blockingRules = new ArrayList<>();
    private TermFrequencyTable termFrequencyTable;
    private String firstNameVariableName;
    private String surnameVariableName;
    private TrainingDiagnostics diagnostics;

    public FellegiSunterModel() {
    }

    public double getPriorLambda() {
        return priorLambda;
    }

    public void setPriorLambda(double priorLambda) {
        this.priorLambda = priorLambda;
    }

    public float getLowerThreshold() {
        return lowerThreshold;
    }

    public void setLowerThreshold(float lowerThreshold) {
        this.lowerThreshold = lowerThreshold;
    }

    public float getUpperThreshold() {
        return upperThreshold;
    }

    public void setUpperThreshold(float upperThreshold) {
        this.upperThreshold = upperThreshold;
    }

    public List<FellegiSunterVariableConfig> getVariables() {
        return variables;
    }

    public void setVariables(List<FellegiSunterVariableConfig> variables) {
        this.variables = (variables != null) ? new ArrayList<>(variables) : new ArrayList<>();
    }

    public List<BlockingRule> getBlockingRules() {
        return blockingRules;
    }

    public void setBlockingRules(List<BlockingRule> blockingRules) {
        this.blockingRules = (blockingRules != null)
                ? new ArrayList<>(blockingRules)
                : new ArrayList<>();
    }

    public TermFrequencyTable getTermFrequencyTable() {
        return termFrequencyTable;
    }

    public void setTermFrequencyTable(TermFrequencyTable termFrequencyTable) {
        this.termFrequencyTable = termFrequencyTable;
    }

    public String getFirstNameVariableName() {
        return firstNameVariableName;
    }

    public void setFirstNameVariableName(String firstNameVariableName) {
        this.firstNameVariableName = firstNameVariableName;
    }

    public String getSurnameVariableName() {
        return surnameVariableName;
    }

    public void setSurnameVariableName(String surnameVariableName) {
        this.surnameVariableName = surnameVariableName;
    }

    public TrainingDiagnostics getDiagnostics() {
        return diagnostics;
    }

    public void setDiagnostics(TrainingDiagnostics diagnostics) {
        this.diagnostics = diagnostics;
    }

    public List<BlockingRule> unmodifiableBlockingRules() {
        return (blockingRules == null) ? Collections.emptyList() : Collections.unmodifiableList(blockingRules);
    }

    /**
     * Summary metadata emitted by {@link FellegiSunterTrainer}.
     */
    public static class TrainingDiagnostics implements Serializable {

        private static final long serialVersionUID = 1L;

        private int recordCount;
        private int randomPairsSampled;
        private int emCandidatePairs;
        private int emIterations;
        private boolean converged;
        private boolean usedColdStartPriors;
        private double finalDeltaLambda;

        public TrainingDiagnostics() {
        }

        public TrainingDiagnostics(
                int recordCount,
                int randomPairsSampled,
                int emCandidatePairs,
                int emIterations,
                boolean converged,
                boolean usedColdStartPriors,
                double finalDeltaLambda) {
            this.recordCount = recordCount;
            this.randomPairsSampled = randomPairsSampled;
            this.emCandidatePairs = emCandidatePairs;
            this.emIterations = emIterations;
            this.converged = converged;
            this.usedColdStartPriors = usedColdStartPriors;
            this.finalDeltaLambda = finalDeltaLambda;
        }

        public int getRecordCount() {
            return recordCount;
        }

        public void setRecordCount(int recordCount) {
            this.recordCount = recordCount;
        }

        public int getRandomPairsSampled() {
            return randomPairsSampled;
        }

        public void setRandomPairsSampled(int randomPairsSampled) {
            this.randomPairsSampled = randomPairsSampled;
        }

        public int getEmCandidatePairs() {
            return emCandidatePairs;
        }

        public void setEmCandidatePairs(int emCandidatePairs) {
            this.emCandidatePairs = emCandidatePairs;
        }

        public int getEmIterations() {
            return emIterations;
        }

        public void setEmIterations(int emIterations) {
            this.emIterations = emIterations;
        }

        public boolean isConverged() {
            return converged;
        }

        public void setConverged(boolean converged) {
            this.converged = converged;
        }

        public boolean isUsedColdStartPriors() {
            return usedColdStartPriors;
        }

        public void setUsedColdStartPriors(boolean usedColdStartPriors) {
            this.usedColdStartPriors = usedColdStartPriors;
        }

        public double getFinalDeltaLambda() {
            return finalDeltaLambda;
        }

        public void setFinalDeltaLambda(double finalDeltaLambda) {
            this.finalDeltaLambda = finalDeltaLambda;
        }
    }
}
