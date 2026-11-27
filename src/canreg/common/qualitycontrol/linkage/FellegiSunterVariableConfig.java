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

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import java.io.Serializable;
import java.util.EnumMap;
import java.util.Map;

/**
 * Per-variable Fellegi–Sunter configuration storing discrete {@code m} and {@code u}
 * probability distributions and term-frequency settings.
 */
public class FellegiSunterVariableConfig implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final double MIN_PROB = 1e-6;
    private static final double MAX_PROB = 1.0 - MIN_PROB;
    private static final double LN_2 = Math.log(2.0);

    private String variableName;
    private CompareAlgorithms algorithm = CompareAlgorithms.alpha;
    private int yearRange = 0;
    private boolean useTermFrequency = false;
    private Map<ComparisonLevel, Double> mProbabilities = new EnumMap<>(ComparisonLevel.class);
    private Map<ComparisonLevel, Double> uProbabilities = new EnumMap<>(ComparisonLevel.class);

    public FellegiSunterVariableConfig() {
        initializeUniformDefaults();
    }

    public FellegiSunterVariableConfig(
            String variableName,
            CompareAlgorithms algorithm,
            int yearRange,
            boolean useTermFrequency,
            Map<ComparisonLevel, Double> mProbabilities,
            Map<ComparisonLevel, Double> uProbabilities) {
        this.variableName = variableName;
        this.algorithm = (algorithm != null) ? algorithm : CompareAlgorithms.alpha;
        this.yearRange = Math.max(0, yearRange);
        this.useTermFrequency = useTermFrequency;
        initializeUniformDefaults();
        setMProbabilities(mProbabilities);
        setUProbabilities(uProbabilities);
    }

    private void initializeUniformDefaults() {
        for (ComparisonLevel level : ComparisonLevel.activeLevels()) {
            mProbabilities.put(level, 0.25);
            uProbabilities.put(level, 0.25);
        }
    }

    /**
     * Returns curated cancer-registry cold-start priors appropriate for {@code psv}'s comparator
     * and associated database variable metadata.
     */
    public static FellegiSunterVariableConfig defaultPriorsFor(PersonSearchVariable psv) {
        return defaultPriorsFor(psv, (psv != null) ? psv.getVariable() : null);
    }

    /**
     * Returns curated cancer-registry cold-start priors tailored to both comparator algorithm
     * and CanReg5 standard variable semantics / field type.
     */
    public static FellegiSunterVariableConfig defaultPriorsFor(
            PersonSearchVariable psv,
            DatabaseVariablesListElement dbVar) {
        CompareAlgorithms alg = (psv.getCompareAlgorithm() != null)
                ? psv.getCompareAlgorithm()
                : CompareAlgorithms.alpha;
        String stdName = (dbVar != null) ? dbVar.getStandardVariableName() : null;
        String varType = (dbVar != null) ? dbVar.getVariableType() : null;

        EnumMap<ComparisonLevel, Double> m = new EnumMap<>(ComparisonLevel.class);
        EnumMap<ComparisonLevel, Double> u = new EnumMap<>(ComparisonLevel.class);
        boolean tf;

        if (Globals.StandardVariableNames.Sex.toString().equalsIgnoreCase(stdName)) {
            m.put(ComparisonLevel.EXACT, 0.98);
            m.put(ComparisonLevel.HIGH_PARTIAL, 0.005);
            m.put(ComparisonLevel.LOW_PARTIAL, 0.005);
            m.put(ComparisonLevel.DISAGREE, 0.01);

            u.put(ComparisonLevel.EXACT, 0.50);
            u.put(ComparisonLevel.HIGH_PARTIAL, 0.005);
            u.put(ComparisonLevel.LOW_PARTIAL, 0.005);
            u.put(ComparisonLevel.DISAGREE, 0.49);
            tf = false;
        } else if (Globals.StandardVariableNames.BirthDate.toString().equalsIgnoreCase(stdName)
                || alg == CompareAlgorithms.date) {
            m.put(ComparisonLevel.EXACT, 0.92);
            m.put(ComparisonLevel.HIGH_PARTIAL, 0.04);
            m.put(ComparisonLevel.LOW_PARTIAL, 0.02);
            m.put(ComparisonLevel.DISAGREE, 0.02);

            u.put(ComparisonLevel.EXACT, 0.0005);
            u.put(ComparisonLevel.HIGH_PARTIAL, 0.0020);
            u.put(ComparisonLevel.LOW_PARTIAL, 0.0200);
            u.put(ComparisonLevel.DISAGREE, 0.9775);
            tf = true;
        } else if (Globals.StandardVariableNames.AddressCode.toString().equalsIgnoreCase(stdName)) {
            m.put(ComparisonLevel.EXACT, 0.85);
            m.put(ComparisonLevel.HIGH_PARTIAL, 0.03);
            m.put(ComparisonLevel.LOW_PARTIAL, 0.02);
            m.put(ComparisonLevel.DISAGREE, 0.10);

            u.put(ComparisonLevel.EXACT, 0.10);
            u.put(ComparisonLevel.HIGH_PARTIAL, 0.02);
            u.put(ComparisonLevel.LOW_PARTIAL, 0.03);
            u.put(ComparisonLevel.DISAGREE, 0.85);
            tf = false;
        } else if ((alg == CompareAlgorithms.exact || alg == CompareAlgorithms.number)
                && !Globals.VARIABLE_TYPE_DICTIONARY_NAME.equalsIgnoreCase(varType)) {
            m.put(ComparisonLevel.EXACT, 0.96);
            m.put(ComparisonLevel.HIGH_PARTIAL, 0.01);
            m.put(ComparisonLevel.LOW_PARTIAL, 0.01);
            m.put(ComparisonLevel.DISAGREE, 0.02);

            u.put(ComparisonLevel.EXACT, 0.0001);
            u.put(ComparisonLevel.HIGH_PARTIAL, 0.0005);
            u.put(ComparisonLevel.LOW_PARTIAL, 0.0014);
            u.put(ComparisonLevel.DISAGREE, 0.9980);
            tf = false;
        } else if (alg == CompareAlgorithms.code
                || alg == CompareAlgorithms.exact
                || alg == CompareAlgorithms.number
                || Globals.VARIABLE_TYPE_DICTIONARY_NAME.equalsIgnoreCase(varType)) {
            m.put(ComparisonLevel.EXACT, 0.95);
            m.put(ComparisonLevel.HIGH_PARTIAL, 0.02);
            m.put(ComparisonLevel.LOW_PARTIAL, 0.01);
            m.put(ComparisonLevel.DISAGREE, 0.02);

            u.put(ComparisonLevel.EXACT, 0.10);
            u.put(ComparisonLevel.HIGH_PARTIAL, 0.02);
            u.put(ComparisonLevel.LOW_PARTIAL, 0.03);
            u.put(ComparisonLevel.DISAGREE, 0.85);
            tf = false;
        } else {
            m.put(ComparisonLevel.EXACT, 0.88);
            m.put(ComparisonLevel.HIGH_PARTIAL, 0.07);
            m.put(ComparisonLevel.LOW_PARTIAL, 0.02);
            m.put(ComparisonLevel.DISAGREE, 0.03);

            u.put(ComparisonLevel.EXACT, 0.005);
            u.put(ComparisonLevel.HIGH_PARTIAL, 0.015);
            u.put(ComparisonLevel.LOW_PARTIAL, 0.030);
            u.put(ComparisonLevel.DISAGREE, 0.950);
            tf = true;
        }

        return new FellegiSunterVariableConfig(
                psv.getName(), alg, psv.getYearRange(), tf, m, u);
    }

    /**
     * Computes the Fellegi–Sunter log-likelihood weight {@code log2(m / u)} in bits.
     * Missing values always return {@code 0.0} (neutral evidence).
     */
    public double logWeight(ComparisonLevel level, String agreedNormalizedValue, TermFrequencyTable tfTable) {
        if (level == null || level == ComparisonLevel.MISSING) {
            return 0.0;
        }
        double m = clampProb(getMProbability(level));
        double u = clampProb(getUProbability(level));

        if (useTermFrequency
                && level == ComparisonLevel.EXACT
                && agreedNormalizedValue != null
                && tfTable != null
                && tfTable.hasVariable(variableName)) {
            double tf = tfTable.getFrequency(variableName, agreedNormalizedValue);
            if (!Double.isNaN(tf)) {
                u = clampProb(tf);
            }
        }
        return Math.log(m / u) / LN_2;
    }

    public double getMProbability(ComparisonLevel level) {
        return mProbabilities.getOrDefault(level, MIN_PROB);
    }

    public double getUProbability(ComparisonLevel level) {
        return uProbabilities.getOrDefault(level, MIN_PROB);
    }

    private static double clampProb(double value) {
        return Math.max(MIN_PROB, Math.min(MAX_PROB, value));
    }

    public String getVariableName() {
        return variableName;
    }

    public void setVariableName(String variableName) {
        this.variableName = variableName;
    }

    public CompareAlgorithms getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(CompareAlgorithms algorithm) {
        this.algorithm = (algorithm != null) ? algorithm : CompareAlgorithms.alpha;
    }

    public int getYearRange() {
        return yearRange;
    }

    public void setYearRange(int yearRange) {
        this.yearRange = Math.max(0, yearRange);
    }

    public boolean isUseTermFrequency() {
        return useTermFrequency;
    }

    public void setUseTermFrequency(boolean useTermFrequency) {
        this.useTermFrequency = useTermFrequency;
    }

    public Map<ComparisonLevel, Double> getMProbabilities() {
        return mProbabilities;
    }

    public void setMProbabilities(Map<ComparisonLevel, Double> mProbabilities) {
        if (mProbabilities == null) {
            return;
        }
        this.mProbabilities = new EnumMap<>(ComparisonLevel.class);
        for (ComparisonLevel level : ComparisonLevel.activeLevels()) {
            this.mProbabilities.put(level, clampProb(mProbabilities.getOrDefault(level, MIN_PROB)));
        }
    }

    public Map<ComparisonLevel, Double> getUProbabilities() {
        return uProbabilities;
    }

    public void setUProbabilities(Map<ComparisonLevel, Double> uProbabilities) {
        if (uProbabilities == null) {
            return;
        }
        this.uProbabilities = new EnumMap<>(ComparisonLevel.class);
        for (ComparisonLevel level : ComparisonLevel.activeLevels()) {
            this.uProbabilities.put(level, clampProb(uProbabilities.getOrDefault(level, MIN_PROB)));
        }
    }
}
