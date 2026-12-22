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
import canreg.common.qualitycontrol.linkage.FellegiSunterModel.TrainingDiagnostics;
import canreg.common.qualitycontrol.linkage.FieldComparator.ComparisonOutcome;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Unsupervised Fellegi–Sunter parameter estimator using unblocked random-pair
 * sampling for {@code u}-probabilities and Expectation–Maximization for
 * {@code m}-probabilities and prior match rate {@code lambda}.
 *
 * <p>EM runs over the candidate pairs of the search blocking passes plus the default passes
 * (one of which does not use the birth date). Every search variable is estimated, and the prior
 * {@code lambda} is the estimated number of matches over all possible pairs, so a pair found by
 * blocking is judged as it would be among all pairs: agreeing on a blocked value is evidence
 * only to the extent random pairs rarely agree on it. Pairs outside the candidate set would have
 * a posterior close to 0 and are left out.</p>
 *
 * <p>Two refinements keep people who share a name ("namesakes") from being taken for matches:
 * an exact agreement on a variable that uses term frequencies is weighed with the frequency of
 * the agreed value (agreeing on a common name is weak evidence), and sex agreement adds nothing
 * when the first name already agrees exactly (first names largely determine sex).</p>
 */
public class FellegiSunterTrainer {

    private int randomPairSampleSize = 100_000;
    /** Random pairs agreeing more often than this (like sex) do not count as informative. */
    static final double MAX_INFORMATIVE_U_EXACT = 0.2;

    private int maxEmIterations = 200;
    private int maxTrainingPairs = 1_000_000;
    private double convergenceTolerance = 1e-5;
    private int minRecordsForEm = 200;
    private int minCandidatePairsForEm = 20;
    private double minEstimatedMatchesForEm = 5.0;
    private double epsilon = 1e-4;
    private double dirichletPriorStrength = 0.5;
    private long randomSeed = 42L;

    public int getMaxTrainingPairs() {
        return maxTrainingPairs;
    }

    public void setMaxTrainingPairs(int maxTrainingPairs) {
        this.maxTrainingPairs = maxTrainingPairs;
    }

    public int getRandomPairSampleSize() {
        return randomPairSampleSize;
    }

    public void setRandomPairSampleSize(int randomPairSampleSize) {
        this.randomPairSampleSize = Math.max(100, randomPairSampleSize);
    }

    public int getMaxEmIterations() {
        return maxEmIterations;
    }

    public void setMaxEmIterations(int maxEmIterations) {
        this.maxEmIterations = Math.max(1, maxEmIterations);
    }

    public double getConvergenceTolerance() {
        return convergenceTolerance;
    }

    public void setConvergenceTolerance(double convergenceTolerance) {
        this.convergenceTolerance = convergenceTolerance;
    }

    public int getMinRecordsForEm() {
        return minRecordsForEm;
    }

    public void setMinRecordsForEm(int minRecordsForEm) {
        this.minRecordsForEm = Math.max(2, minRecordsForEm);
    }

    public int getMinCandidatePairsForEm() {
        return minCandidatePairsForEm;
    }

    public void setMinCandidatePairsForEm(int minCandidatePairsForEm) {
        this.minCandidatePairsForEm = Math.max(2, minCandidatePairsForEm);
    }

    public double getMinEstimatedMatchesForEm() {
        return minEstimatedMatchesForEm;
    }

    public void setMinEstimatedMatchesForEm(double minEstimatedMatchesForEm) {
        this.minEstimatedMatchesForEm = Math.max(0.0, minEstimatedMatchesForEm);
    }

    public double getEpsilon() {
        return epsilon;
    }

    public void setEpsilon(double epsilon) {
        this.epsilon = epsilon;
    }

    public long getRandomSeed() {
        return randomSeed;
    }

    public void setRandomSeed(long randomSeed) {
        this.randomSeed = randomSeed;
    }

    /**
     * Trains a {@link FellegiSunterModel} from in-memory extracted patient variable rows.
     */
    public FellegiSunterModel train(
            DatabaseVariablesListElement[] variablesInDB,
            PersonSearchVariable[] searchVariables,
            List<BlockingRule> blockingRules,
            Map<Integer, Object[]> patientsData,
            boolean computeTermFrequencies) {
        FellegiSunterModel model = new FellegiSunterModel();
        if (searchVariables == null || searchVariables.length == 0) {
            model.setDiagnostics(new TrainingDiagnostics(0, 0, 0, 0, false, true, 0.0));
            return model;
        }

        Map<String, DatabaseVariablesListElement> dbVarMap = new HashMap<>();
        if (variablesInDB != null) {
            for (DatabaseVariablesListElement el : variablesInDB) {
                if (el != null) {
                    dbVarMap.put(el.getShortName().toUpperCase(), el);
                }
            }
        }

        int k = searchVariables.length;
        String[] varNames = new String[k];
        String[] unknownCodes = new String[k];
        CompareAlgorithms[] algorithms = new CompareAlgorithms[k];
        int[] yearRanges = new int[k];
        List<FellegiSunterVariableConfig> configs = new ArrayList<>(k);

        int firstNameIdx = -1;
        int surnameIdx = -1;

        for (int i = 0; i < k; i++) {
            PersonSearchVariable psv = searchVariables[i];
            varNames[i] = psv.getName();
            algorithms[i] = (psv.getCompareAlgorithm() != null) ? psv.getCompareAlgorithm() : CompareAlgorithms.alpha;
            yearRanges[i] = psv.getYearRange();
            DatabaseVariablesListElement el = dbVarMap.get(varNames[i].toUpperCase());
            if (el != null) {
                if (el.getUnknownCode() != null) {
                    unknownCodes[i] = el.getUnknownCode().toString();
                }
                if (firstNameIdx < 0
                        && Globals.StandardVariableNames.FirstName.toString().equalsIgnoreCase(el.getStandardVariableName())) {
                    firstNameIdx = i;
                    model.setFirstNameVariableName(varNames[i]);
                } else if (surnameIdx < 0
                        && Globals.StandardVariableNames.Surname.toString().equalsIgnoreCase(el.getStandardVariableName())) {
                    surnameIdx = i;
                    model.setSurnameVariableName(varNames[i]);
                }
            }
            configs.add(FellegiSunterVariableConfig.defaultPriorsFor(psv, el));
        }

        List<BlockingRule> effectiveRules = resolveEffectiveBlockingRules(blockingRules, searchVariables);
        model.setVariables(configs);
        model.setBlockingRules(effectiveRules);

        if (patientsData == null || patientsData.size() < 2) {
            int n = (patientsData == null) ? 0 : patientsData.size();
            model.setDiagnostics(new TrainingDiagnostics(n, 0, 0, 0, false, true, 0.0));
            return model;
        }

        TermFrequencyTable tfTable = TermFrequencyTable.build(varNames, unknownCodes, patientsData.values());
        if (computeTermFrequencies) {
            model.setTermFrequencyTable(tfTable);
        }

        List<Integer> ids = new ArrayList<>(patientsData.keySet());
        Collections.sort(ids);
        int n = ids.size();

        // 1. Estimate u-probabilities via unblocked random-pair sampling
        int sampledPairs = estimateUProbabilities(
                ids, patientsData, configs, algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx);

        if (n < minRecordsForEm) {
            model.setDiagnostics(new TrainingDiagnostics(n, sampledPairs, 0, 0, false, true, 0.0));
            return model;
        }

        // 2. Candidate pairs: the search passes plus the default passes
        int sexIdx = -1;
        for (int i = 0; i < k; i++) {
            DatabaseVariablesListElement el = dbVarMap.get(varNames[i].toUpperCase());
            if (el != null && Globals.StandardVariableNames.Sex.toString()
                    .equalsIgnoreCase(el.getStandardVariableName())) {
                sexIdx = i;
                break;
            }
        }
        List<BlockingRule> trainingRules = new ArrayList<>(effectiveRules);
        trainingRules.addAll(BlockingRule.defaultMultiPassRules(variablesInDB, searchVariables));
        long[] pairs = collectTrainingPairs(ids, patientsData, trainingRules, unknownCodes);
        int numPairs = pairs.length;
        if (numPairs < minCandidatePairsForEm) {
            model.setDiagnostics(new TrainingDiagnostics(n, sampledPairs, numPairs, 0, false, true, 0.0));
            return model;
        }
        long allPairs = countTrainingPairs;
        double sampleRate = (double) numPairs / Math.max(1L, allPairs);

        // 3. Comparison levels and the u to use for each pair and variable
        int numLevels = ComparisonLevel.activeLevels().length;
        double[][] mPrior = new double[k][numLevels];
        double[][] u = new double[k][numLevels];
        for (int i = 0; i < k; i++) {
            for (int l = 0; l < numLevels; l++) {
                ComparisonLevel level = ComparisonLevel.activeLevels()[l];
                mPrior[i][l] = clamp(configs.get(i).getMProbability(level), epsilon, 1.0 - epsilon);
                u[i][l] = clamp(configs.get(i).getUProbability(level), epsilon, 1.0 - epsilon);
            }
        }
        byte[] levels = new byte[numPairs * k];
        float[] uPair = new float[numPairs * k];
        String[] agreed = new String[k];
        int exactOrd = ComparisonLevel.EXACT.ordinal();
        for (int j = 0; j < numPairs; j++) {
            long packed = pairs[j];
            ComparisonLevel[] pairLevels = evaluatePairLevels(
                    patientsData.get((int) (packed >>> 32)), patientsData.get((int) packed),
                    algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx, agreed);
            for (int i = 0; i < k; i++) {
                int ord = pairLevels[i].ordinal();
                levels[j * k + i] = (byte) ord;
                if (ord >= numLevels) {
                    continue;
                }
                double uj = u[i][ord];
                if (ord == exactOrd && configs.get(i).isUseTermFrequency() && agreed[i] != null
                        && tfTable.hasVariable(varNames[i])) {
                    double freq = tfTable.getFrequency(varNames[i], agreed[i]);
                    if (!Double.isNaN(freq)) {
                        uj = clamp(freq, epsilon, 1.0 - epsilon);
                    }
                }
                if (ord == exactOrd && i == sexIdx && firstNameIdx >= 0
                        && pairLevels[firstNameIdx] == ComparisonLevel.EXACT) {
                    uj = Double.NaN; // same first name: sex agreement is no extra evidence
                }
                uPair[j * k + i] = (float) uj;
            }
        }

        // 4. EM with a global lambda; every variable is estimated
        double totalPossiblePairs = ((double) n * (n - 1)) / 2.0;
        double[][] m = new double[k][];
        for (int i = 0; i < k; i++) {
            m[i] = mPrior[i].clone();
        }
        double lambda = model.getPriorLambda();
        double[] g = new double[numPairs];
        double estimatedMatches = 0.0;
        double finalDeltaLambda = 0.0;
        boolean converged = false;
        int iterationsRun = 0;
        for (int iter = 1; iter <= maxEmIterations; iter++) {
            iterationsRun = iter;
            double logitPrior = Math.log(lambda / (1.0 - lambda));
            double sumG = 0.0;
            for (int j = 0; j < numPairs; j++) {
                double lnLr = logitPrior;
                for (int i = 0; i < k; i++) {
                    int ord = levels[j * k + i];
                    float uj = uPair[j * k + i];
                    if (ord < numLevels && !Float.isNaN(uj)) {
                        lnLr += Math.log(m[i][ord] / uj);
                    }
                }
                g[j] = sigmoid(lnLr) / sampleRate;
                sumG += g[j];
            }
            estimatedMatches = sumG;
            if (sumG < minEstimatedMatchesForEm) {
                model.setDiagnostics(new TrainingDiagnostics(n, sampledPairs, numPairs, iter, false, true, 0.0));
                return model;
            }
            double nextLambda = clamp(sumG / Math.max(1.0, totalPossiblePairs), 1e-7, 0.5);
            finalDeltaLambda = Math.abs(nextLambda - lambda) / lambda;
            lambda = nextLambda;

            double maxDeltaM = 0.0;
            for (int i = 0; i < k; i++) {
                double[] weighted = new double[numLevels];
                for (int l = 0; l < numLevels; l++) {
                    weighted[l] = dirichletPriorStrength * mPrior[i][l];
                }
                for (int j = 0; j < numPairs; j++) {
                    int ord = levels[j * k + i];
                    if (ord < numLevels) {
                        weighted[ord] += g[j];
                    }
                }
                double[] nextM = normalizeAndClamp(weighted, epsilon);
                for (int l = 0; l < numLevels; l++) {
                    maxDeltaM = Math.max(maxDeltaM, Math.abs(nextM[l] - m[i][l]));
                }
                m[i] = nextM;
            }
            if (finalDeltaLambda < convergenceTolerance && maxDeltaM < convergenceTolerance) {
                converged = true;
                break;
            }
        }

        // 5. Keep the priors when EM collapsed (matches agreeing less than random pairs)
        int disagreeOrd = ComparisonLevel.DISAGREE.ordinal();
        int informativeVars = 0;
        int collapsed = 0;
        for (int i = 0; i < k; i++) {
            if (u[i][exactOrd] < MAX_INFORMATIVE_U_EXACT) {
                informativeVars++;
                if (m[i][exactOrd] <= u[i][exactOrd] || m[i][exactOrd] < m[i][disagreeOrd]) {
                    collapsed++;
                }
            }
        }
        if (estimatedMatches < minEstimatedMatchesForEm || (informativeVars > 0 && collapsed * 2 >= informativeVars)) {
            model.setDiagnostics(new TrainingDiagnostics(
                    n, sampledPairs, numPairs, iterationsRun, converged, true, finalDeltaLambda));
            return model;
        }

        for (int i = 0; i < k; i++) {
            Map<ComparisonLevel, Double> mMap = new EnumMap<>(ComparisonLevel.class);
            for (int l = 0; l < numLevels; l++) {
                mMap.put(ComparisonLevel.activeLevels()[l], m[i][l]);
            }
            configs.get(i).setMProbabilities(mMap);
        }
        model.setPriorLambda(lambda);
        model.setDiagnostics(new TrainingDiagnostics(
                n, sampledPairs, numPairs, iterationsRun, converged, false, finalDeltaLambda));
        return model;
    }

    private List<BlockingRule> resolveEffectiveBlockingRules(
            List<BlockingRule> blockingRules,
            PersonSearchVariable[] searchVariables) {
        if (blockingRules != null && !blockingRules.isEmpty()) {
            return new ArrayList<>(blockingRules);
        }
        BlockingRule legacy = BlockingRule.fromLegacyBlockedVariables(searchVariables);
        if (legacy != null) {
            return Collections.singletonList(legacy);
        }
        return Collections.emptyList();
    }

    private int estimateUProbabilities(
            List<Integer> ids,
            Map<Integer, Object[]> patientsData,
            List<FellegiSunterVariableConfig> configs,
            CompareAlgorithms[] algorithms,
            int[] yearRanges,
            String[] unknownCodes,
            int firstNameIdx,
            int surnameIdx) {
        int n = ids.size();
        int k = configs.size();
        ComparisonLevel[] active = ComparisonLevel.activeLevels();
        double[][] counts = new double[k][active.length];
        for (int i = 0; i < k; i++) {
            for (int l = 0; l < active.length; l++) {
                counts[i][l] = 1.0; // Laplace smoothing
            }
        }

        long totalPossible = ((long) n * (n - 1)) / 2L;
        int sampled = 0;
        if (totalPossible <= randomPairSampleSize) {
            for (int a = 0; a < n; a++) {
                Object[] recA = patientsData.get(ids.get(a));
                for (int b = a + 1; b < n; b++) {
                    Object[] recB = patientsData.get(ids.get(b));
                    accumulateUCounts(recA, recB, algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx, counts);
                    sampled++;
                }
            }
        } else {
            SplittableRandom rng = new SplittableRandom(randomSeed);
            Set<Long> seen = new HashSet<>(randomPairSampleSize);
            int maxAttempts = randomPairSampleSize * 3;
            for (int attempt = 0; attempt < maxAttempts && sampled < randomPairSampleSize; attempt++) {
                int idxA = rng.nextInt(n);
                int idxB = rng.nextInt(n);
                if (idxA == idxB) {
                    continue;
                }
                int lo = Math.min(idxA, idxB);
                int hi = Math.max(idxA, idxB);
                long key = (((long) lo) << 32) | (hi & 0xffffffffL);
                if (!seen.add(key)) {
                    continue;
                }
                Object[] recA = patientsData.get(ids.get(lo));
                Object[] recB = patientsData.get(ids.get(hi));
                accumulateUCounts(recA, recB, algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx, counts);
                sampled++;
            }
        }

        for (int i = 0; i < k; i++) {
            double[] probs = normalizeAndClamp(counts[i], epsilon);
            Map<ComparisonLevel, Double> uMap = new EnumMap<>(ComparisonLevel.class);
            for (int l = 0; l < active.length; l++) {
                uMap.put(active[l], probs[l]);
            }
            configs.get(i).setUProbabilities(uMap);
        }
        return sampled;
    }

    private void accumulateUCounts(
            Object[] recA,
            Object[] recB,
            CompareAlgorithms[] algorithms,
            int[] yearRanges,
            String[] unknownCodes,
            int firstNameIdx,
            int surnameIdx,
            double[][] counts) {
        ComparisonLevel[] levels = evaluatePairLevels(
                recA, recB, algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx);
        for (int i = 0; i < levels.length; i++) {
            int ord = levels[i].ordinal();
            if (ord < 4) { // non-MISSING
                counts[i][ord] += 1.0;
            }
        }
    }

    /** Number of distinct candidate pairs found by the last {@link #collectTrainingPairs} call. */
    private long countTrainingPairs;

    /**
     * Distinct candidate pairs of all the passes, packed as {@code (lo << 32) | hi}. Above
     * {@link #maxTrainingPairs} a uniform random sample is returned; EM scales its counts back.
     */
    private long[] collectTrainingPairs(
            List<Integer> ids,
            Map<Integer, Object[]> patientsData,
            List<BlockingRule> rules,
            String[] unknownCodes) {
        Set<Long> seen = new HashSet<>();
        if (rules.isEmpty()) {
            int n = ids.size();
            if (n <= 1000) {
                for (int a = 0; a < n; a++) {
                    for (int b = a + 1; b < n; b++) {
                        seen.add(packPair(ids.get(a), ids.get(b)));
                    }
                }
            }
        }
        for (BlockingRule rule : rules) {
            if (rule == null || rule.getKeySpecs().isEmpty()) {
                continue;
            }
            Map<String, List<Integer>> buckets = new HashMap<>();
            for (int id : ids) {
                for (String key : rule.extractCompositeKeys(patientsData.get(id), unknownCodes)) {
                    buckets.computeIfAbsent(key, x -> new ArrayList<>()).add(id);
                }
            }
            int maxBucketSize = rule.getMaxBucketSize();
            for (List<Integer> bucket : buckets.values()) {
                if (bucket.size() < 2 || (maxBucketSize > 0 && bucket.size() > maxBucketSize)) {
                    continue;
                }
                for (int a = 0; a < bucket.size(); a++) {
                    for (int b = a + 1; b < bucket.size(); b++) {
                        if (!bucket.get(a).equals(bucket.get(b))) {
                            seen.add(packPair(bucket.get(a), bucket.get(b)));
                        }
                    }
                }
            }
        }
        countTrainingPairs = seen.size();
        long[] all = new long[seen.size()];
        int idx = 0;
        for (long p : seen) {
            all[idx++] = p;
        }
        java.util.Arrays.sort(all); // deterministic order (and sample) for the same data
        if (all.length <= maxTrainingPairs) {
            return all;
        }
        double rate = (double) maxTrainingPairs / all.length;
        SplittableRandom rng = new SplittableRandom(randomSeed);
        long[] sample = new long[all.length];
        int count = 0;
        for (long p : all) {
            if (rng.nextDouble() < rate) {
                sample[count++] = p;
            }
        }
        return java.util.Arrays.copyOf(sample, count);
    }

    private ComparisonLevel[] evaluatePairLevels(
            Object[] recA,
            Object[] recB,
            CompareAlgorithms[] algorithms,
            int[] yearRanges,
            String[] unknownCodes,
            int firstNameIdx,
            int surnameIdx) {
        return evaluatePairLevels(recA, recB, algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx, null);
    }

    private ComparisonLevel[] evaluatePairLevels(
            Object[] recA,
            Object[] recB,
            CompareAlgorithms[] algorithms,
            int[] yearRanges,
            String[] unknownCodes,
            int firstNameIdx,
            int surnameIdx,
            String[] agreedOut) {
        int k = algorithms.length;
        String[] raw1 = new String[k];
        String[] raw2 = new String[k];
        ComparisonLevel[] levels = new ComparisonLevel[k];

        for (int i = 0; i < k; i++) {
            raw1[i] = (recA != null && i < recA.length && recA[i] != null) ? recA[i].toString().trim() : "";
            raw2[i] = (recB != null && i < recB.length && recB[i] != null) ? recB[i].toString().trim() : "";
            ComparisonOutcome outcome = FieldComparator.compare(
                    algorithms[i], raw1[i], raw2[i], yearRanges[i], unknownCodes[i]);
            levels[i] = outcome.getLevel();
            if (agreedOut != null) {
                agreedOut[i] = outcome.getAgreedNormalizedValue();
            }
        }

        if (firstNameIdx >= 0 && surnameIdx >= 0 && firstNameIdx < k && surnameIdx < k) {
            if ((levels[firstNameIdx] == ComparisonLevel.DISAGREE || levels[firstNameIdx] == ComparisonLevel.LOW_PARTIAL)
                    && (levels[surnameIdx] == ComparisonLevel.DISAGREE || levels[surnameIdx] == ComparisonLevel.LOW_PARTIAL)
                    && FieldComparator.isNameSwap(raw1[firstNameIdx], raw1[surnameIdx], raw2[firstNameIdx], raw2[surnameIdx])) {
                levels[firstNameIdx] = ComparisonLevel.HIGH_PARTIAL;
                levels[surnameIdx] = ComparisonLevel.HIGH_PARTIAL;
            }
        }
        return levels;
    }

    private static double[] normalizeAndClamp(double[] rawCounts, double eps) {
        double sum = 0.0;
        for (double c : rawCounts) {
            sum += c;
        }
        double[] clamped = new double[rawCounts.length];
        double clampedSum = 0.0;
        for (int i = 0; i < rawCounts.length; i++) {
            double p = (sum > 0.0) ? (rawCounts[i] / sum) : (1.0 / rawCounts.length);
            clamped[i] = clamp(p, eps, 1.0 - eps);
            clampedSum += clamped[i];
        }
        for (int i = 0; i < clamped.length; i++) {
            clamped[i] /= clampedSum;
        }
        return clamped;
    }

    private static double sigmoid(double x) {
        if (x >= 0.0) {
            return 1.0 / (1.0 + Math.exp(-x));
        }
        double expX = Math.exp(x);
        return expX / (1.0 + expX);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long packPair(int id1, int id2) {
        int lo = Math.min(id1, id2);
        int hi = Math.max(id1, id2);
        return (((long) lo) << 32) | (hi & 0xffffffffL);
    }
}
