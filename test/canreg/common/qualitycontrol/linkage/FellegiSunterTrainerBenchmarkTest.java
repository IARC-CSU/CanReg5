package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Synthetic cancer-registry benchmark validating unsupervised EM training,
 * multi-pass blocking precision/recall, twin discrimination, and cold-start fallback.
 */
public class FellegiSunterTrainerBenchmarkTest {

    private static final String[] SURNAMES = {
        "ANDERSEN", "KOWALSKI", "ZABKOWSKI", "BENNETT", "TAKAHASHI",
        "MENDOZA", "SCHNEIDER", "FERREIRA", "NOVAK", "JOHANSSON",
        "PATEL", "OGRADY", "DUBOIS", "HERNANDEZ", "LINDBERG",
        "KACZMAREK", "MOREAU", "SOLBERG", "ROSSI", "DELGADO",
        "MURPHY", "BIANCHI", "PETROV", "HADDAD", "NAKAMURA",
        "SANTOS", "KOVACS", "MULLER", "ALVAREZ", "BERGMAN"
    };

    private static final String[] PREFIXES = {
        "AL", "BE", "CA", "DA", "EL", "FA", "GA", "HA", "IV", "JO",
        "KA", "LA", "MA", "NA", "OL", "PA", "QU", "RA", "SA", "TA",
        "UL", "VA", "WA", "XA", "YO", "ZA"
    };

    private static final String[] FIRST_NAMES = {
        "ELENA", "MARCUS", "SOFIA", "DAVID", "HELENA",
        "LUCAS", "CLAIRE", "HENRIK", "MARTA", "TOMAS",
        "NADIA", "OLIVER", "ANITA", "PIOTR", "KAREN",
        "GABRIEL", "JULIA", "STEFAN", "INGRID", "RAFAEL"
    };

    @Test
    public void testUnsupervisedEmBenchmarkPrecisionRecallAndTwinSeparation() {
        DatabaseVariablesListElement famn = var("FAMN", "Alpha", Globals.StandardVariableNames.Surname, null);
        DatabaseVariablesListElement firstn = var("FIRSTN", "Alpha", Globals.StandardVariableNames.FirstName, null);
        DatabaseVariablesListElement birthd = var("BIRTHD", "Date", Globals.StandardVariableNames.BirthDate, "99999999");
        DatabaseVariablesListElement sex = var("SEX", "Dict", Globals.StandardVariableNames.Sex, "9");
        DatabaseVariablesListElement addr = var("ADDR", "Dict", Globals.StandardVariableNames.AddressCode, "999");
        DatabaseVariablesListElement[] dbVars = {famn, firstn, birthd, sex, addr};

        PersonSearchVariable[] searchVars = {
            psv(famn, CompareAlgorithms.jaro_winkler, 0),
            psv(firstn, CompareAlgorithms.jaro_winkler, 0),
            psv(birthd, CompareAlgorithms.date, 1),
            psv(sex, CompareAlgorithms.code, 0),
            psv(addr, CompareAlgorithms.code, 0)
        };

        List<BlockingRule> rules = Arrays.asList(
                new BlockingRule("Pass1_Sex_BirthYear_MetaphoneFamn", Arrays.asList(
                        new KeySpec(3, "SEX", KeyTransform.EXACT, 0),
                        new KeySpec(2, "BIRTHD", KeyTransform.YEAR, 1),
                        new KeySpec(0, "FAMN", KeyTransform.DOUBLE_METAPHONE, 0))),
                new BlockingRule("Pass2_BirthDate_FirstPrefix", Arrays.asList(
                        new KeySpec(2, "BIRTHD", KeyTransform.EXACT, 0),
                        new KeySpec(1, "FIRSTN", KeyTransform.PREFIX_3, 0))),
                new BlockingRule("Pass3_BirthDate_Addr", Arrays.asList(
                        new KeySpec(2, "BIRTHD", KeyTransform.EXACT, 0),
                        new KeySpec(4, "ADDR", KeyTransform.EXACT, 0)))
        );

        Random rng = new Random(12345L);
        Map<Integer, Object[]> records = new LinkedHashMap<>();
        int nextId = 1;

        // 500 distinct baseline patients drawn independently with realistic registry variance
        for (int i = 0; i < 500; i++) {
            String baseF = SURNAMES[rng.nextInt(SURNAMES.length)];
            String f = PREFIXES[rng.nextInt(PREFIXES.length)] + baseF
                    + PREFIXES[rng.nextInt(PREFIXES.length)];
            String g = FIRST_NAMES[rng.nextInt(FIRST_NAMES.length)];
            int yr = 1930 + rng.nextInt(70);
            int mo = 1 + rng.nextInt(12);
            int dy = 1 + rng.nextInt(28);
            String bd = String.format("%04d%02d%02d", yr, mo, dy);
            String sx = rng.nextBoolean() ? "1" : "2";
            String ad = String.format("%03d", 100 + rng.nextInt(850));
            records.put(nextId++, new Object[]{f, g, bd, sx, ad, "P" + i});
        }

        // Inject 80 true duplicates with realistic clerical errors
        Set<Long> trueDuplicatePairs = new HashSet<>();
        for (int d = 0; d < 80; d++) {
            int baseId = 1 + d * 5;
            Object[] base = records.get(baseId);
            String f = base[0].toString();
            String g = base[1].toString();
            String bd = base[2].toString();
            String sx = base[3].toString();
            String ad = base[4].toString();

            int mode = d % 5;
            if (mode == 0 && f.length() > 4) {
                // Single typo in surname (swap chars 2 & 3)
                char[] ch = f.toCharArray();
                char tmp = ch[2];
                ch[2] = ch[3];
                ch[3] = tmp;
                f = new String(ch);
            } else if (mode == 1) {
                // Day/month swap when possible, else missing address
                int m = Integer.parseInt(bd.substring(4, 6));
                int dy = Integer.parseInt(bd.substring(6, 8));
                if (dy <= 12 && m != dy) {
                    bd = bd.substring(0, 4) + String.format("%02d%02d", dy, m);
                } else {
                    ad = "999";
                }
            } else if (mode == 2) {
                // Off-by-1 birth year or missing sex
                int yr = Integer.parseInt(bd.substring(0, 4)) + 1;
                bd = String.format("%04d%s", yr, bd.substring(4));
            } else if (mode == 3) {
                // Missing first name + missing address
                g = "";
                ad = "999";
            } else {
                // First/last name swap
                String origF = f;
                f = g;
                g = origF;
            }

            int dupId = nextId++;
            records.put(dupId, new Object[]{f, g, bd, sx, ad, "DUP" + d});
            trueDuplicatePairs.add(pack(baseId, dupId));
        }

        // Inject 10 pairs of real-looking twins (distinct family to family; each pair shares surname/DOB/sex/addr, differs only on first name)
        String[] twinSurnames = {
            "THORNTON", "ZAPATA", "MULLIGAN", "KROGH", "ISHIKAWA",
            "BAPTISTA", "VOLKOV", "ALMANSUR", "LINDQVIST", "CHOWDHURY"
        };
        List<int[]> twinPairs = new ArrayList<>();
        for (int t = 0; t < 10; t++) {
            String f = twinSurnames[t];
            int yr = 1933 + t * 6;
            int mo = 1 + (t * 3) % 12;
            int dy = 2 + (t * 5) % 26;
            String bd = String.format("%04d%02d%02d", yr, mo, dy);
            String sx = (t % 2 == 0) ? "1" : "2";
            String ad = String.format("%03d", 950 + t * 4);
            String nameA = FIRST_NAMES[(t * 2) % FIRST_NAMES.length];
            String nameB = FIRST_NAMES[(t * 2 + 7) % FIRST_NAMES.length];
            int idA = nextId++;
            int idB = nextId++;
            records.put(idA, new Object[]{f, nameA, bd, sx, ad, "TWA" + t});
            records.put(idB, new Object[]{f, nameB, bd, sx, ad, "TWB" + t});
            twinPairs.add(new int[]{idA, idB});
        }

        FellegiSunterTrainer trainer = new FellegiSunterTrainer();
        FellegiSunterModel model = trainer.train(dbVars, searchVars, rules, records, true);
        FellegiSunterModel.TrainingDiagnostics diag = model.getDiagnostics();

        assertFalse("Expected full EM training rather than cold start", diag.isUsedColdStartPriors());
        assertTrue("Expected EM to converge, deltaLambda=" + diag.getFinalDeltaLambda(), diag.isConverged());

        for (FellegiSunterVariableConfig cfg : model.getVariables()) {
            assertTrue("Expected m(EXACT) > u(EXACT) for " + cfg.getVariableName(),
                    cfg.getMProbability(ComparisonLevel.EXACT) > cfg.getUProbability(ComparisonLevel.EXACT));
        }

        FellegiSunterPersonSearch searcher = new FellegiSunterPersonSearch(dbVars, model);
        searcher.setThreshold(50.0f);

        MultiPassBlocker blocker = new MultiPassBlocker(searcher.getBlockingRules());
        Map<Integer, List<Integer>> adjacency = blocker.buildCandidateAdjacency(
                records, null, searcher.getUnknownCodes());

        Set<Long> twinPairKeys = new HashSet<>();
        for (int[] tp : twinPairs) {
            twinPairKeys.add(pack(tp[0], tp[1]));
        }

        int truePositives = 0;
        int falsePositives = 0;
        for (Map.Entry<Integer, List<Integer>> entry : adjacency.entrySet()) {
            int idA = entry.getKey();
            Object[] recA = records.get(idA);
            for (int idB : entry.getValue()) {
                Object[] recB = records.get(idB);
                float score = searcher.compareDataOnly(recA, recB);
                if (score >= searcher.getThreshold()) {
                    long key = pack(idA, idB);
                    if (trueDuplicatePairs.contains(key)) {
                        truePositives++;
                    } else if (!twinPairKeys.contains(key)) {
                        // Identical twins differing only by first name legitimately enter clerical review;
                        // count all unrelated pairs as false positives.
                        falsePositives++;
                    }
                }
            }
        }

        double precision = (double) truePositives / Math.max(1, truePositives + falsePositives);
        double recall = (double) truePositives / trueDuplicatePairs.size();
        assertTrue("Expected recall >= 0.90, got " + recall + " (TP=" + truePositives + ")", recall >= 0.90);
        assertTrue("Expected precision >= 0.90, got " + precision + " (TP=" + truePositives + ", FP=" + falsePositives + ")",
                precision >= 0.90);

        // Verify twin pair scores strictly lower than true exact/near-duplicate pair due to FIRSTN disagreement
        int[] firstTwin = twinPairs.get(0);
        float twinScore = searcher.compareDataOnly(records.get(firstTwin[0]), records.get(firstTwin[1]));
        Object[] dup0 = records.get(1);
        Object[] dup1 = records.get(501);
        float dupScore = searcher.compareDataOnly(dup0, dup1);
        assertTrue("Expected true duplicate (" + dupScore + ") to outrank twin pair (" + twinScore + ")",
                dupScore > twinScore);
    }

    @Test
    public void testColdStartFallbackOnTinyRegistry() {
        DatabaseVariablesListElement famn = var("FAMN", "Alpha", Globals.StandardVariableNames.Surname, null);
        PersonSearchVariable[] searchVars = {psv(famn, CompareAlgorithms.jaro_winkler, 0)};

        Map<Integer, Object[]> tiny = new LinkedHashMap<>();
        for (int i = 1; i <= 100; i++) {
            tiny.put(i, new Object[]{"NAME" + i, "P" + i});
        }

        FellegiSunterTrainer trainer = new FellegiSunterTrainer();
        FellegiSunterModel model = trainer.train(
                new DatabaseVariablesListElement[]{famn}, searchVars, null, tiny, true);

        assertTrue("Datasets under minRecordsForEm (200) must retain cold-start priors",
                model.getDiagnostics().isUsedColdStartPriors());
        assertEquals(0.002, model.getPriorLambda(), 1e-9);
    }

    @Test
    public void testColdStartSafeguardWhenCleanLargeRegistryHasTooFewDuplicates() {
        DatabaseVariablesListElement famn = var("FAMN", "Alpha", Globals.StandardVariableNames.Surname, null);
        DatabaseVariablesListElement firstn = var("FIRSTN", "Alpha", Globals.StandardVariableNames.FirstName, null);
        DatabaseVariablesListElement birthd = var("BIRTHD", "Date", Globals.StandardVariableNames.BirthDate, "99999999");
        DatabaseVariablesListElement sex = var("SEX", "Dict", Globals.StandardVariableNames.Sex, "9");
        DatabaseVariablesListElement[] dbVars = {famn, firstn, birthd, sex};

        PersonSearchVariable[] searchVars = {
            psv(famn, CompareAlgorithms.jaro_winkler, 0),
            psv(firstn, CompareAlgorithms.jaro_winkler, 0),
            psv(birthd, CompareAlgorithms.date, 1),
            psv(sex, CompareAlgorithms.code, 0)
        };

        // Block only by SEX so candidate pairs exist, while every patient has distinct name and DOB
        List<BlockingRule> sexBlock = Arrays.asList(new BlockingRule(
                "SexOnly",
                Arrays.asList(new KeySpec(3, "SEX", KeyTransform.EXACT, 0)),
                5000));

        Map<Integer, Object[]> cleanRegistry = new LinkedHashMap<>();
        Random rng = new Random(98765L);
        for (int i = 0; i < 220; i++) {
            String f = PREFIXES[(i * 7) % PREFIXES.length]
                    + SURNAMES[(i * 11) % SURNAMES.length]
                    + PREFIXES[(i * 13) % PREFIXES.length];
            String g = PREFIXES[(i * 5 + 3) % PREFIXES.length]
                    + FIRST_NAMES[(i * 17) % FIRST_NAMES.length];
            String bd = String.format("%04d%02d%02d",
                    1920 + rng.nextInt(80), 1 + rng.nextInt(12), 1 + rng.nextInt(28));
            String sx = (i % 2 == 0) ? "1" : "2";
            cleanRegistry.put(i + 1, new Object[]{f, g, bd, sx, "P" + i});
        }

        FellegiSunterTrainer trainer = new FellegiSunterTrainer();
        FellegiSunterModel model = trainer.train(dbVars, searchVars, sexBlock, cleanRegistry, true);

        assertTrue("Clean registry with <5 expected duplicate pairs should fall back to cold-start priors",
                model.getDiagnostics().isUsedColdStartPriors());
        assertEquals("Curated prior lambda should remain untouched", 0.002, model.getPriorLambda(), 1e-9);
        assertEquals("Curated FAMN m(EXACT) should remain untouched",
                0.88, model.getVariables().get(0).getMProbability(ComparisonLevel.EXACT), 1e-9);
    }

    private static DatabaseVariablesListElement var(
            String name, String type, Globals.StandardVariableNames std, String unknown) {
        DatabaseVariablesListElement el = new DatabaseVariablesListElement("Patient", 1, name, type);
        if (std != null) {
            el.setStandardVariableName(std.toString());
        }
        if (unknown != null) {
            el.setUnknownCode(unknown);
        }
        return el;
    }

    private static PersonSearchVariable psv(
            DatabaseVariablesListElement el, CompareAlgorithms alg, int yearRange) {
        PersonSearchVariable psv = new PersonSearchVariable();
        psv.setVariable(el);
        psv.setAlgorithm(alg);
        psv.setYearRange(yearRange);
        return psv;
    }

    private static long pack(int a, int b) {
        int lo = Math.min(a, b);
        int hi = Math.max(a, b);
        return (((long) lo) << 32) | (hi & 0xffffffffL);
    }
}
