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
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.PersonSearcher;
import canreg.common.qualitycontrol.linkage.FieldComparator.ComparisonOutcome;
import canreg.common.qualitycontrol.linkage.MatchExplanation.FieldContribution;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fellegi–Sunter probabilistic record linkage implementation of {@link PersonSearcher}.
 * Computes Bayes posterior match probabilities scaled to {@code [0, 100]}% from
 * per-field log-likelihood weights {@code log2(m / u)} and optional term-frequency tables.
 */
public class FellegiSunterPersonSearch implements PersonSearcher, Serializable {

    private static final long serialVersionUID = 1L;
    private static final double LN_2 = Math.log(2.0);

    public enum MatchDecision {
        NON_MATCH,
        CLERICAL_REVIEW,
        PROBABLE_MATCH
    }

    private final Map<String, DatabaseVariablesListElement> variablesInDBMap;
    private FellegiSunterModel model;
    private PersonSearchVariable[] searchVariables;
    private int firstNameIndex = -1;
    private int surnameIndex = -1;

    public FellegiSunterPersonSearch(DatabaseVariablesListElement[] variablesInDB, FellegiSunterModel model) {
        this.variablesInDBMap = new LinkedHashMap<>();
        if (variablesInDB != null) {
            for (DatabaseVariablesListElement dbvle : variablesInDB) {
                if (dbvle != null) {
                    variablesInDBMap.put(dbvle.getShortName(), dbvle);
                }
            }
        }
        setModel(model != null ? model : new FellegiSunterModel());
    }

    public final synchronized void setModel(FellegiSunterModel model) {
        this.model = model;
        List<FellegiSunterVariableConfig> configs = model.getVariables();
        this.searchVariables = new PersonSearchVariable[configs.size()];
        this.firstNameIndex = -1;
        this.surnameIndex = -1;

        for (int i = 0; i < configs.size(); i++) {
            FellegiSunterVariableConfig cfg = configs.get(i);
            DatabaseVariablesListElement dbvle = findVariableElement(cfg.getVariableName());
            if (dbvle == null) {
                dbvle = new DatabaseVariablesListElement(Globals.PATIENT_TABLE_NAME, i, cfg.getVariableName(), "Alpha");
            }
            PersonSearchVariable psv = new PersonSearchVariable();
            psv.setVariable(dbvle);
            psv.setAlgorithm(cfg.getAlgorithm());
            psv.setYearRange(cfg.getYearRange());
            this.searchVariables[i] = psv;

            if (model.getFirstNameVariableName() != null
                    && model.getFirstNameVariableName().equalsIgnoreCase(cfg.getVariableName())) {
                this.firstNameIndex = i;
            } else if (model.getFirstNameVariableName() == null
                    && Globals.StandardVariableNames.FirstName.toString().equalsIgnoreCase(dbvle.getStandardVariableName())) {
                this.firstNameIndex = i;
            }

            if (model.getSurnameVariableName() != null
                    && model.getSurnameVariableName().equalsIgnoreCase(cfg.getVariableName())) {
                this.surnameIndex = i;
            } else if (model.getSurnameVariableName() == null
                    && Globals.StandardVariableNames.Surname.toString().equalsIgnoreCase(dbvle.getStandardVariableName())) {
                this.surnameIndex = i;
            }
        }
    }

    private DatabaseVariablesListElement findVariableElement(String name) {
        if (name == null) {
            return null;
        }
        DatabaseVariablesListElement exact = variablesInDBMap.get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, DatabaseVariablesListElement> e : variablesInDBMap.entrySet()) {
            if (name.equalsIgnoreCase(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }

    public synchronized FellegiSunterModel getModel() {
        return model;
    }

    @Override
    public synchronized PersonSearchVariable[] getSearchVariables() {
        return searchVariables;
    }

    @Override
    public synchronized void setSearchVariables(PersonSearchVariable[] searchVariables) {
        if (searchVariables == null) {
            return;
        }
        List<FellegiSunterVariableConfig> configs = new ArrayList<>(searchVariables.length);
        for (PersonSearchVariable psv : searchVariables) {
            configs.add(FellegiSunterVariableConfig.defaultPriorsFor(psv));
        }
        model.setVariables(configs);
        setModel(model);
    }

    @Override
    public synchronized float getThreshold() {
        return model.getLowerThreshold();
    }

    @Override
    public synchronized void setThreshold(float threshold) {
        model.setLowerThreshold(threshold);
    }

    public synchronized float getUpperThreshold() {
        return model.getUpperThreshold();
    }

    public synchronized void setUpperThreshold(float upperThreshold) {
        model.setUpperThreshold(upperThreshold);
    }

    public synchronized MatchDecision classifyScore(float scorePercent) {
        if (scorePercent < model.getLowerThreshold()) {
            return MatchDecision.NON_MATCH;
        }
        if (scorePercent < model.getUpperThreshold()) {
            return MatchDecision.CLERICAL_REVIEW;
        }
        return MatchDecision.PROBABLE_MATCH;
    }

    @Override
    public synchronized Object[] getPatientVariables(Patient patient, String patientRecordIDvariableName) {
        List<FellegiSunterVariableConfig> configs = model.getVariables();
        Object[] result = new Object[configs.size() + 1];
        for (int i = 0; i < configs.size(); i++) {
            result[i] = patient.getVariable(configs.get(i).getVariableName());
        }
        result[configs.size()] = patient.getVariable(patientRecordIDvariableName);
        return result;
    }

    @Override
    public synchronized float compare(Patient patient1, Patient patient2) {
        Object[] p1 = extractVariables(patient1);
        Object[] p2 = extractVariables(patient2);
        return evaluateDataOnly(p1, p2, null);
    }

    @Override
    public synchronized float compareDataOnly(Object[] patient1, Object[] patient2) {
        return evaluateDataOnly(patient1, patient2, null);
    }

    @Override
    public synchronized MatchExplanation explain(Patient patient1, Patient patient2) {
        Object[] p1 = extractVariables(patient1);
        Object[] p2 = extractVariables(patient2);
        List<FieldContribution> contributions = new ArrayList<>(model.getVariables().size());
        float posteriorPct = evaluateDataOnly(p1, p2, contributions);
        return new MatchExplanation(FellegiSunterPersonSearch.class.getSimpleName(), posteriorPct, false, contributions);
    }

    @Override
    public synchronized List<BlockingRule> getBlockingRules() {
        return model.unmodifiableBlockingRules();
    }

    @Override
    public synchronized String[] getUnknownCodes() {
        List<FellegiSunterVariableConfig> configs = model.getVariables();
        String[] codes = new String[configs.size()];
        for (int i = 0; i < configs.size(); i++) {
            DatabaseVariablesListElement dbvle = findVariableElement(configs.get(i).getVariableName());
            if (dbvle != null && dbvle.getUnknownCode() != null) {
                codes[i] = dbvle.getUnknownCode().toString();
            }
        }
        return codes;
    }

    private Object[] extractVariables(Patient patient) {
        List<FellegiSunterVariableConfig> configs = model.getVariables();
        Object[] data = new Object[configs.size()];
        for (int i = 0; i < configs.size(); i++) {
            data[i] = patient.getVariable(configs.get(i).getVariableName());
        }
        return data;
    }

    private float evaluateDataOnly(Object[] patient1, Object[] patient2, List<FieldContribution> contributions) {
        List<FellegiSunterVariableConfig> configs = model.getVariables();
        int k = configs.size();
        if (k == 0) {
            return 0.0f;
        }

        String[] unknownCodes = getUnknownCodes();
        String[] raw1 = new String[k];
        String[] raw2 = new String[k];
        ComparisonOutcome[] outcomes = new ComparisonOutcome[k];

        for (int i = 0; i < k; i++) {
            FellegiSunterVariableConfig cfg = configs.get(i);
            raw1[i] = (i < patient1.length && patient1[i] != null) ? patient1[i].toString().trim() : "";
            raw2[i] = (i < patient2.length && patient2[i] != null) ? patient2[i].toString().trim() : "";
            outcomes[i] = FieldComparator.compare(
                    cfg.getAlgorithm(), raw1[i], raw2[i], cfg.getYearRange(), unknownCodes[i]);
        }

        // Cross-field given/family name swap check
        if (firstNameIndex >= 0 && surnameIndex >= 0
                && firstNameIndex < k && surnameIndex < k) {
            ComparisonLevel firstLevel = outcomes[firstNameIndex].getLevel();
            ComparisonLevel famLevel = outcomes[surnameIndex].getLevel();
            if (isWeakOrDisagree(firstLevel) && isWeakOrDisagree(famLevel)
                    && FieldComparator.isNameSwap(
                            raw1[firstNameIndex], raw1[surnameIndex],
                            raw2[firstNameIndex], raw2[surnameIndex])) {
                outcomes[firstNameIndex] = new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
                outcomes[surnameIndex] = new ComparisonOutcome(ComparisonLevel.HIGH_PARTIAL, null);
            }
        }

        TermFrequencyTable tfTable = model.getTermFrequencyTable();
        double totalBits = 0.0;
        for (int i = 0; i < k; i++) {
            FellegiSunterVariableConfig cfg = configs.get(i);
            ComparisonOutcome outcome = outcomes[i];
            ComparisonLevel level = outcome.getLevel();
            double weightBits = cfg.logWeight(level, outcome.getAgreedNormalizedValue(), tfTable);
            totalBits += weightBits;

            if (contributions != null) {
                boolean isMissing = (level == ComparisonLevel.MISSING);
                contributions.add(new FieldContribution(
                        cfg.getVariableName(),
                        cfg.getAlgorithm(),
                        raw1[i],
                        raw2[i],
                        level.toDisplaySimilarity(),
                        1.0f,
                        (float) weightBits,
                        isMissing,
                        false));
            }
        }

        double posterior = computePosteriorProbability(model.getPriorLambda(), totalBits);
        return (float) (100.0 * posterior);
    }

    private static boolean isWeakOrDisagree(ComparisonLevel level) {
        return level == ComparisonLevel.DISAGREE || level == ComparisonLevel.LOW_PARTIAL;
    }

    static double computePosteriorProbability(double priorLambda, double totalLog2LikelihoodRatio) {
        double clampedLambda = Math.max(1e-9, Math.min(1.0 - 1e-9, priorLambda));
        double lnOdds = Math.log(clampedLambda / (1.0 - clampedLambda)) + totalLog2LikelihoodRatio * LN_2;
        if (lnOdds >= 0.0) {
            return 1.0 / (1.0 + Math.exp(-lnOdds));
        }
        double expLnOdds = Math.exp(lnOdds);
        return expLnOdds / (1.0 + expLnOdds);
    }
}
