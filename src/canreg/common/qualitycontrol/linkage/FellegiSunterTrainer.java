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
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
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
 * sampling for {@code u}-probabilities and multi-block de-biased Expectation–Maximization
 * for {@code m}-probabilities and prior match rate {@code lambda}.
 */
public class FellegiSunterTrainer {

    private int randomPairSampleSize = 100_000;
    private int maxEmIterations = 50;
    private double convergenceTolerance = 1e-5;
    private int minRecordsForEm = 200;
    private int minCandidatePairsForEm = 20;
    private double minEstimatedMatchesForEm = 5.0;
    private double epsilon = 1e-4;
    private double dirichletPriorStrength = 0.5;
    private long randomSeed = 42L;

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

        if (computeTermFrequencies) {
            model.setTermFrequencyTable(TermFrequencyTable.build(varNames, unknownCodes, patientsData.values()));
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

        // 2. Collect candidate pairs across blocking passes with per-pass bitmasks
        Map<Long, Long> pairPassMasks = collectCandidatePairs(ids, patientsData, effectiveRules, unknownCodes);
        int numPairs = pairPassMasks.size();
        if (numPairs < minCandidatePairsForEm) {
            model.setDiagnostics(new TrainingDiagnostics(n, sampledPairs, numPairs, 0, false, true, 0.0));
            return model;
        }

        // 3. Precompute ComparisonLevel matrix + masks for EM
        ComparisonLevel[][] pairLevels = new ComparisonLevel[numPairs][k];
        long[] pairMasks = new long[numPairs];
        int pIdx = 0;
        for (Map.Entry<Long, Long> entry : pairPassMasks.entrySet()) {
            long packed = entry.getKey();
            int idA = (int) (packed >>> 32);
            int idB = (int) packed;
            Object[] recA = patientsData.get(idA);
            Object[] recB = patientsData.get(idB);
            pairLevels[pIdx] = evaluatePairLevels(
                    recA, recB, algorithms, yearRanges, unknownCodes, firstNameIdx, surnameIdx);
            pairMasks[pIdx] = entry.getValue();
            pIdx++;
        }

        long[] nonBlockingMasks = computeNonBlockingMasks(effectiveRules, varNames, k);
        TrainingDiagnostics diagnostics = runMultiBlockEm(
                model, configs, pairLevels, pairMasks, nonBlockingMasks, n, sampledPairs);
        model.setDiagnostics(diagnostics);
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

    private Map<Long, Long> collectCandidatePairs(
            List<Integer> ids,
            Map<Integer, Object[]> patientsData,
            List<BlockingRule> effectiveRules,
            String[] unknownCodes) {
        Map<Long, Long> pairPassMasks = new HashMap<>();
        if (effectiveRules.isEmpty()) {
            // Unblocked fallback for small/medium datasets when no blocking rules are defined
            int n = ids.size();
            if (n <= 1000) {
                for (int a = 0; a < n; a++) {
                    int idA = ids.get(a);
                    for (int b = a + 1; b < n; b++) {
                        int idB = ids.get(b);
                        pairPassMasks.put(packPair(idA, idB), 1L);
                    }
                }
            }
            return pairPassMasks;
        }

        int passCount = Math.min(effectiveRules.size(), 63);
        for (int pass = 0; pass < passCount; pass++) {
            BlockingRule rule = effectiveRules.get(pass);
            if (rule == null || rule.getKeySpecs().isEmpty()) {
                continue;
            }
            long passBit = 1L << pass;
            Map<String, List<Integer>> buckets = new HashMap<>();
            for (int id : ids) {
                List<String> keys = rule.extractCompositeKeys(patientsData.get(id), unknownCodes);
                for (String key : keys) {
                    buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(id);
                }
            }

            int maxBucketSize = rule.getMaxBucketSize();
            for (List<Integer> bucket : buckets.values()) {
                if (bucket.size() < 2 || (maxBucketSize > 0 && bucket.size() > maxBucketSize)) {
                    continue;
                }
                for (int a = 0; a < bucket.size(); a++) {
                    int idA = bucket.get(a);
                    for (int b = a + 1; b < bucket.size(); b++) {
                        int idB = bucket.get(b);
                        if (idA == idB) {
                            continue;
                        }
                        long pairKey = packPair(idA, idB);
                        pairPassMasks.merge(pairKey, passBit, (existing, added) -> existing | added);
                    }
                }
            }
        }
        return pairPassMasks;
    }

    private long[] computeNonBlockingMasks(List<BlockingRule> rules, String[] varNames, int numVars) {
        long[] nonBlocking = new long[numVars];
        if (rules.isEmpty()) {
            for (int i = 0; i < numVars; i++) {
                nonBlocking[i] = 1L;
            }
            return nonBlocking;
        }
        int passCount = Math.min(rules.size(), 63);
        for (int i = 0; i < numVars; i++) {
            long mask = 0L;
            for (int pass = 0; pass < passCount; pass++) {
                BlockingRule rule = rules.get(pass);
                boolean usesVar = false;
                if (rule != null) {
                    for (KeySpec spec : rule.getKeySpecs()) {
                        if (spec.getColumnIndex() == i
                                || (spec.getVariableName() != null && spec.getVariableName().equalsIgnoreCase(varNames[i]))) {
                            usesVar = true;
                            break;
                        }
                    }
                }
                if (!usesVar) {
                    mask |= (1L << pass);
                }
            }
            nonBlocking[i] = mask;
        }
        return nonBlocking;
    }

    private TrainingDiagnostics runMultiBlockEm(
            FellegiSunterModel model,
            List<FellegiSunterVariableConfig> configs,
            ComparisonLevel[][] pairLevels,
            long[] pairMasks,
            long[] nonBlockingMasks,
            int recordCount,
            int sampledPairs) {
        int numPairs = pairLevels.length;
        int k = configs.size();
        ComparisonLevel[] active = ComparisonLevel.activeLevels();
        int numLevels = active.length;

        double[][] mPrior = new double[k][numLevels];
        double[][] m = new double[k][numLevels];
        double[][] u = new double[k][numLevels];
        for (int i = 0; i < k; i++) {
            FellegiSunterVariableConfig cfg = configs.get(i);
            for (int l = 0; l < numLevels; l++) {
                mPrior[i][l] = clamp(cfg.getMProbability(active[l]), epsilon, 1.0 - epsilon);
                m[i][l] = mPrior[i][l];
                u[i][l] = clamp(cfg.getUProbability(active[l]), epsilon, 1.0 - epsilon);
            }
        }

        double lambdaBlock = 0.05;
        double finalDeltaLambda = 0.0;
        double sumG = 0.0;
        boolean converged = false;
        int iterationsRun = 0;

        for (int iter = 1; iter <= maxEmIterations; iter++) {
            iterationsRun = iter;
            double[] g = new double[numPairs];
            sumG = 0.0;
            double logitPrior = Math.log(lambdaBlock / (1.0 - lambdaBlock));

            // E-step
            for (int j = 0; j < numPairs; j++) {
                double lnLr = 0.0;
                ComparisonLevel[] levels = pairLevels[j];
                for (int i = 0; i < k; i++) {
                    int ord = levels[i].ordinal();
                    if (ord < numLevels) {
                        lnLr += Math.log(m[i][ord] / u[i][ord]);
                    }
                }
                double post = sigmoid(logitPrior + lnLr);
                g[j] = post;
                sumG += post;
            }

            if (sumG < minEstimatedMatchesForEm) {
                return new TrainingDiagnostics(
                        recordCount,
                        sampledPairs,
                        numPairs,
                        iter,
                        false,
                        true,
                        finalDeltaLambda);
            }

            // M-step
            double nextLambdaBlock = clamp(sumG / (double) numPairs, 1e-4, 0.99);
            finalDeltaLambda = Math.abs(nextLambdaBlock - lambdaBlock);
            lambdaBlock = nextLambdaBlock;

            double maxDeltaM = 0.0;
            for (int i = 0; i < k; i++) {
                if (nonBlockingMasks[i] == 0L) {
                    continue; // Blocked in all passes: keep prior m[i] to prevent blocking bias
                }
                double[] weighted = new double[numLevels];
                for (int l = 0; l < numLevels; l++) {
                    weighted[l] = dirichletPriorStrength * mPrior[i][l];
                }
                long varNonBlockMask = nonBlockingMasks[i];
                boolean hasNonMissing = false;
                for (int j = 0; j < numPairs; j++) {
                    if ((pairMasks[j] & varNonBlockMask) == 0L) {
                        continue;
                    }
                    int ord = pairLevels[j][i].ordinal();
                    if (ord < numLevels) {
                        weighted[ord] += g[j];
                        hasNonMissing = true;
                    }
                }
                if (!hasNonMissing) {
                    continue;
                }
                double[] nextM = normalizeAndClamp(weighted, epsilon);
                for (int l = 0; l < numLevels; l++) {
                    maxDeltaM = Math.max(maxDeltaM, Math.abs(nextM[l] - m[i][l]));
                    m[i][l] = nextM[l];
                }
            }

            if (finalDeltaLambda < convergenceTolerance && maxDeltaM < convergenceTolerance) {
                converged = true;
                break;
            }
        }

        int exactOrd = ComparisonLevel.EXACT.ordinal();
        int disagreeOrd = ComparisonLevel.DISAGREE.ordinal();
        int updatedVars = 0;
        int collapsedVars = 0;
        for (int i = 0; i < k; i++) {
            if (nonBlockingMasks[i] != 0L) {
                updatedVars++;
                if (m[i][exactOrd] <= u[i][exactOrd] || m[i][exactOrd] < m[i][disagreeOrd]) {
                    collapsedVars++;
                }
            }
        }

        if (sumG < minEstimatedMatchesForEm
                || (updatedVars > 0 && collapsedVars * 2 >= updatedVars)) {
            return new TrainingDiagnostics(
                    recordCount,
                    sampledPairs,
                    numPairs,
                    iterationsRun,
                    converged,
                    true,
                    finalDeltaLambda);
        }

        for (int i = 0; i < k; i++) {
            Map<ComparisonLevel, Double> mMap = new EnumMap<>(ComparisonLevel.class);
            for (int l = 0; l < numLevels; l++) {
                mMap.put(active[l], m[i][l]);
            }
            configs.get(i).setMProbabilities(mMap);
        }

        double totalPossiblePairs = ((double) recordCount * (recordCount - 1)) / 2.0;
        double globalLambda = clamp(sumG / Math.max(1.0, totalPossiblePairs), 1e-6, 0.5);
        model.setPriorLambda(globalLambda);

        return new TrainingDiagnostics(
                recordCount,
                sampledPairs,
                numPairs,
                iterationsRun,
                converged,
                false,
                finalDeltaLambda);
    }

    private ComparisonLevel[] evaluatePairLevels(
            Object[] recA,
            Object[] recB,
            CompareAlgorithms[] algorithms,
            int[] yearRanges,
            String[] unknownCodes,
            int firstNameIdx,
            int surnameIdx) {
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
