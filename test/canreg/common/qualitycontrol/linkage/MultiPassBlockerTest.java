package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.PersonSearchVariable;
import canreg.common.qualitycontrol.DefaultPersonSearch;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit tests for {@link BlockingRule} and {@link MultiPassBlocker}.
 */
public class MultiPassBlockerTest {

    @Test
    public void testMultiPassRecoversMissedRecordAndDeduplicatesPairs() {
        // Layout: [0]=FAMN, [1]=FIRSTN, [2]=BIRTHD, [3]=SEX, [4]=PRID
        BlockingRule pass1 = new BlockingRule("Sex_BirthYear_MetaphoneFamn", Arrays.asList(
                new KeySpec(3, "SEX", KeyTransform.EXACT, 0),
                new KeySpec(2, "BIRTHD", KeyTransform.YEAR, 0),
                new KeySpec(0, "FAMN", KeyTransform.DOUBLE_METAPHONE, 0)
        ));
        BlockingRule pass2 = new BlockingRule("BirthDate_FirstPrefix3", Arrays.asList(
                new KeySpec(2, "BIRTHD", KeyTransform.EXACT, 0),
                new KeySpec(1, "FIRSTN", KeyTransform.PREFIX_3, 0)
        ));

        Map<Integer, Object[]> patients = new LinkedHashMap<>();
        patients.put(1, new Object[]{"SMITH", "JOHN", "19700415", "1", "P001"});
        // Same person with exact match on both passes -> must appear once
        patients.put(2, new Object[]{"SMYTH", "JOHN", "19700415", "1", "P002"});
        // Same person with corrupted surname missed by Pass 1, caught by Pass 2
        patients.put(3, new Object[]{"ZMYTH", "JONATHAN", "19700415", "1", "P003"});
        // Non-matching person
        patients.put(4, new Object[]{"GARCIA", "MARIA", "19851201", "2", "P004"});

        MultiPassBlocker blocker = new MultiPassBlocker(Arrays.asList(pass1, pass2));
        Map<Integer, List<Integer>> adj = blocker.buildCandidateAdjacency(
                patients, new HashSet<>(Arrays.asList(1, 2, 3, 4)), new String[4]);

        List<Integer> candidatesFor1 = adj.get(1);
        assertNotNull(candidatesFor1);
        assertEquals(Arrays.asList(2, 3), candidatesFor1);
        assertFalse(adj.containsKey(4));
    }

    @Test
    public void testYearRangeBlocking() {
        BlockingRule rule = new BlockingRule("BirthYearPlusMinus1", Collections.singletonList(
                new KeySpec(0, "BIRTHD", KeyTransform.YEAR, 1)
        ));
        Map<Integer, Object[]> patients = new LinkedHashMap<>();
        patients.put(1, new Object[]{"19700415", "P1"});
        patients.put(2, new Object[]{"19710102", "P2"});
        patients.put(3, new Object[]{"19730520", "P3"});

        MultiPassBlocker blocker = new MultiPassBlocker(Collections.singletonList(rule));
        Set<Integer> candidates = blocker.findCandidatesForRecord(
                patients.get(1), 1, patients, new String[1]);

        assertTrue(candidates.contains(2));
        assertFalse(candidates.contains(3));
    }

    @Test
    public void testUnknownValuesNeverEnterBuckets() {
        BlockingRule rule = new BlockingRule("Sex_BirthYear", Arrays.asList(
                new KeySpec(0, "SEX", KeyTransform.EXACT, 0),
                new KeySpec(1, "BIRTHD", KeyTransform.YEAR, 0)
        ));
        Map<Integer, Object[]> patients = new LinkedHashMap<>();
        patients.put(1, new Object[]{"9", "19700415", "P1"}); // SEX unknown
        patients.put(2, new Object[]{"9", "19700415", "P2"}); // Should NOT block together
        patients.put(3, new Object[]{"1", "99999999", "P3"}); // BIRTHD unknown

        MultiPassBlocker blocker = new MultiPassBlocker(Collections.singletonList(rule));
        Map<Integer, List<Integer>> adj = blocker.buildCandidateAdjacency(
                patients, null, new String[]{"9", "99999999"});
        assertTrue(adj.isEmpty());
    }

    @Test
    public void testMaxBucketSizeGuardrailVsUnlimited() {
        BlockingRule limited = new BlockingRule("Sex_Limited",
                Collections.singletonList(new KeySpec(0, "SEX", KeyTransform.EXACT, 0)), 2);
        BlockingRule unlimited = new BlockingRule("Sex_Unlimited",
                Collections.singletonList(new KeySpec(0, "SEX", KeyTransform.EXACT, 0)), 0);

        Map<Integer, Object[]> patients = new LinkedHashMap<>();
        patients.put(1, new Object[]{"1", "P1"});
        patients.put(2, new Object[]{"1", "P2"});
        patients.put(3, new Object[]{"1", "P3"});

        MultiPassBlocker limitedBlocker = new MultiPassBlocker(Collections.singletonList(limited));
        Map<Integer, List<Integer>> limitedAdj = limitedBlocker.buildCandidateAdjacency(patients, null, null);
        assertTrue("Oversized bucket should be skipped when > maxBucketSize", limitedAdj.isEmpty());
        assertTrue(limitedBlocker.getSkippedOversizedBuckets() > 0);

        MultiPassBlocker unlimitedBlocker = new MultiPassBlocker(Collections.singletonList(unlimited));
        Map<Integer, List<Integer>> unlimitedAdj = unlimitedBlocker.buildCandidateAdjacency(patients, null, null);
        assertEquals(Arrays.asList(2, 3), unlimitedAdj.get(1));
        assertEquals(0, unlimitedBlocker.getSkippedOversizedBuckets());
    }

    @Test
    public void testLegacyBlockedVariablesProduceIdenticalCandidates() {
        DatabaseVariablesListElement sexVar = new DatabaseVariablesListElement("Patient", 1, "SEX", "Dict");
        sexVar.setUnknownCode("9");
        DatabaseVariablesListElement birthVar = new DatabaseVariablesListElement("Patient", 2, "BIRTHD", "Date");
        birthVar.setUnknownCode("99999999");

        PersonSearchVariable psvSex = new PersonSearchVariable();
        psvSex.setVariable(sexVar);
        psvSex.setWeight(50f);
        psvSex.setAlgorithm(CompareAlgorithms.code);
        psvSex.setBlock(true);

        PersonSearchVariable psvBirth = new PersonSearchVariable();
        psvBirth.setVariable(birthVar);
        psvBirth.setWeight(50f);
        psvBirth.setYearRange(1);
        psvBirth.setAlgorithm(CompareAlgorithms.date);
        psvBirth.setBlock(true);

        DefaultPersonSearch legacySearcher = new DefaultPersonSearch(new DatabaseVariablesListElement[]{sexVar, birthVar});
        legacySearcher.setSearchVariables(new PersonSearchVariable[]{psvSex, psvBirth});

        List<BlockingRule> rules = legacySearcher.getBlockingRules();
        assertEquals(1, rules.size());

        Map<Integer, Object[]> patients = new LinkedHashMap<>();
        patients.put(1, new Object[]{"1", "19700415", "P1"});
        patients.put(2, new Object[]{"1", "19710415", "P2"});
        patients.put(3, new Object[]{"2", "19700415", "P3"});

        MultiPassBlocker blocker = new MultiPassBlocker(rules);
        Map<Integer, List<Integer>> adj = blocker.buildCandidateAdjacency(
                patients, null, legacySearcher.getUnknownCodes());
        assertEquals(Collections.singletonList(2), adj.get(1));
        assertFalse(adj.get(1).contains(3));
    }
}
