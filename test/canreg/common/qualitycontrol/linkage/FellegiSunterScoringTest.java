package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.FellegiSunterPersonSearch.MatchDecision;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit tests for {@link ComparisonLevel}, {@link FieldComparator},
 * {@link TermFrequencyTable}, and {@link FellegiSunterPersonSearch}.
 */
public class FellegiSunterScoringTest {

    private DatabaseVariablesListElement famnVar;
    private DatabaseVariablesListElement firstnVar;
    private DatabaseVariablesListElement birthdVar;
    private DatabaseVariablesListElement sexVar;
    private DatabaseVariablesListElement addrVar;
    private DatabaseVariablesListElement[] allVars;
    private FellegiSunterPersonSearch searcher;

    @Before
    public void setUp() {
        famnVar = new DatabaseVariablesListElement("Patient", 1, "FAMN", "Alpha");
        famnVar.setStandardVariableName(Globals.StandardVariableNames.Surname.toString());
        firstnVar = new DatabaseVariablesListElement("Patient", 2, "FIRSTN", "Alpha");
        firstnVar.setStandardVariableName(Globals.StandardVariableNames.FirstName.toString());
        birthdVar = new DatabaseVariablesListElement("Patient", 3, "BIRTHD", "Date");
        birthdVar.setUnknownCode("99999999");
        sexVar = new DatabaseVariablesListElement("Patient", 4, "SEX", "Dict");
        sexVar.setStandardVariableName(Globals.StandardVariableNames.Sex.toString());
        sexVar.setUnknownCode("9");
        addrVar = new DatabaseVariablesListElement("Patient", 5, "ADDR", "Dict");
        addrVar.setStandardVariableName(Globals.StandardVariableNames.AddressCode.toString());
        addrVar.setUnknownCode("999");
        allVars = new DatabaseVariablesListElement[]{famnVar, firstnVar, birthdVar, sexVar, addrVar};

        FellegiSunterModel model = new FellegiSunterModel();
        model.setPriorLambda(0.002);
        model.setLowerThreshold(50.0f);
        model.setUpperThreshold(85.0f);
        model.setFirstNameVariableName("FIRSTN");
        model.setSurnameVariableName("FAMN");

        List<FellegiSunterVariableConfig> configs = new ArrayList<>();
        configs.add(configFor(famnVar, CompareAlgorithms.jaro_winkler, 0, true));
        configs.add(configFor(firstnVar, CompareAlgorithms.jaro_winkler, 0, true));
        configs.add(configFor(birthdVar, CompareAlgorithms.date, 1, true));
        configs.add(configFor(sexVar, CompareAlgorithms.code, 0, false));
        configs.add(configFor(addrVar, CompareAlgorithms.code, 0, false));
        model.setVariables(configs);

        searcher = new FellegiSunterPersonSearch(allVars, model);
    }

    private static FellegiSunterVariableConfig configFor(
            DatabaseVariablesListElement var, CompareAlgorithms alg, int yearRange, boolean tf) {
        PersonSearchVariable psv = new PersonSearchVariable();
        psv.setVariable(var);
        psv.setAlgorithm(alg);
        psv.setYearRange(yearRange);
        FellegiSunterVariableConfig cfg = FellegiSunterVariableConfig.defaultPriorsFor(psv);
        cfg.setUseTermFrequency(tf);
        return cfg;
    }

    @Test
    public void testIdenticalVsDifferentPatientsAndDecisionZones() {
        Patient p1 = patient("ZABKOWSKI", "HELENA", "19680723", "2", "105");
        Patient p2 = patient("ZABKOWSKI", "HELENA", "19680723", "2", "105");
        Patient p3 = patient("GONZALEZ", "CARLOS", "20021104", "1", "901");

        float identicalScore = searcher.compare(p1, p2);
        assertTrue("Expected >99% for identical records, got " + identicalScore, identicalScore > 99.0f);
        assertEquals(MatchDecision.PROBABLE_MATCH, searcher.classifyScore(identicalScore));

        float differentScore = searcher.compare(p1, p3);
        assertTrue("Expected <5% for completely different records, got " + differentScore, differentScore < 5.0f);
        assertEquals(MatchDecision.NON_MATCH, searcher.classifyScore(differentScore));
        assertEquals(MatchDecision.CLERICAL_REVIEW, searcher.classifyScore(70.0f));
    }

    @Test
    public void testMissingFieldContributionIsNeutralZeroBits() {
        Patient p1 = patient("ZABKOWSKI", "HELENA", "19680723", "2", "105");
        Patient pMissingSex = patient("ZABKOWSKI", "HELENA", "19680723", "9", "");

        MatchExplanation exp = searcher.explain(p1, pMissingSex);
        assertFalse(exp.isBlockedOut());
        assertEquals(5, exp.getContributions().size());
        assertTrue(exp.getContributions().get(3).isMissing());
        assertEquals(0.0f, exp.getContributions().get(3).getContribution(), 0.0001f);
        assertTrue(exp.getContributions().get(4).isMissing());
        assertEquals(0.0f, exp.getContributions().get(4).getContribution(), 0.0001f);
        assertTrue("Match should stay high despite missing fields: " + exp.getTotalScore(),
                exp.getTotalScore() > 95.0f);
    }

    @Test
    public void testTermFrequencyBoostsRareSurnameOverCommonSurname() {
        List<Object[]> corpus = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            corpus.add(new Object[]{"SMITH", "JOHN", "19700101", "1", "100"});
        }
        for (int i = 0; i < 2; i++) {
            corpus.add(new Object[]{"ZABKOWSKI", "JOHN", "19700101", "1", "100"});
        }
        String[] varNames = {"FAMN", "FIRSTN", "BIRTHD", "SEX", "ADDR"};
        String[] unknownCodes = {null, null, "99999999", "9", "999"};
        TermFrequencyTable tfTable = TermFrequencyTable.build(varNames, unknownCodes, corpus);
        searcher.getModel().setTermFrequencyTable(tfTable);

        Patient common1 = patient("SMITH", "ALICE", "19800214", "2", "100");
        Patient common2 = patient("SMITH", "ALICIA", "19800315", "2", "100");
        MatchExplanation commonExp = searcher.explain(common1, common2);

        Patient rare1 = patient("ZABKOWSKI", "ALICE", "19800214", "2", "100");
        Patient rare2 = patient("ZABKOWSKI", "ALICIA", "19800315", "2", "100");
        MatchExplanation rareExp = searcher.explain(rare1, rare2);

        float commonFamnBits = commonExp.getContributions().get(0).getContribution();
        float rareFamnBits = rareExp.getContributions().get(0).getContribution();
        assertTrue("Rare surname weight (" + rareFamnBits + ") should exceed common surname (" + commonFamnBits + ")",
                rareFamnBits > commonFamnBits + 4.0f);
    }

    @Test
    public void testFirstAndSurnameSwapDetection() {
        Patient normal = patient("KOWALSKI", "MAREK", "19750618", "1", "210");
        Patient swapped = patient("MAREK", "KOWALSKI", "19750618", "1", "210");

        float score = searcher.compare(normal, swapped);
        assertTrue("Swapped First/Last name should yield high match probability, got " + score, score > 90.0f);
    }

    @Test
    public void testStandardVariableAwareColdStartPriors() {
        DatabaseVariablesListElement nidVar = new DatabaseVariablesListElement("Patient", 6, "NID", "Alpha");
        PersonSearchVariable nidPsv = new PersonSearchVariable();
        nidPsv.setVariable(nidVar);
        nidPsv.setAlgorithm(CompareAlgorithms.exact);

        FellegiSunterVariableConfig sexCfg = configFor(sexVar, CompareAlgorithms.code, 0, false);
        assertEquals(0.98, sexCfg.getMProbability(ComparisonLevel.EXACT), 1e-9);
        assertEquals(0.50, sexCfg.getUProbability(ComparisonLevel.EXACT), 1e-9);
        assertEquals(Math.log(0.98 / 0.50) / Math.log(2.0),
                sexCfg.logWeight(ComparisonLevel.EXACT, null, null), 1e-6);
        assertTrue("Sex disagreement should incur strong negative weight",
                sexCfg.logWeight(ComparisonLevel.DISAGREE, null, null) < -5.0);

        FellegiSunterVariableConfig addrCfg = configFor(addrVar, CompareAlgorithms.code, 0, false);
        assertEquals(0.85, addrCfg.getMProbability(ComparisonLevel.EXACT), 1e-9);
        assertEquals(0.10, addrCfg.getUProbability(ComparisonLevel.EXACT), 1e-9);

        FellegiSunterVariableConfig nidCfg = FellegiSunterVariableConfig.defaultPriorsFor(nidPsv);
        assertFalse("Unique ID should not enable name term frequency by default", nidCfg.isUseTermFrequency());
        assertEquals(0.0001, nidCfg.getUProbability(ComparisonLevel.EXACT), 1e-9);
        assertTrue("Exact unique ID match should carry >13 bits",
                nidCfg.logWeight(ComparisonLevel.EXACT, null, null) > 13.0);

        FellegiSunterVariableConfig famnCfg = configFor(famnVar, CompareAlgorithms.jaro_winkler, 0, true);
        assertTrue(famnCfg.isUseTermFrequency());
        assertEquals(0.88, famnCfg.getMProbability(ComparisonLevel.EXACT), 1e-9);
        assertEquals(0.005, famnCfg.getUProbability(ComparisonLevel.EXACT), 1e-9);
    }

    @Test
    public void testNumericalStabilityOnExtremeLogOdds() {
        double pHigh = FellegiSunterPersonSearch.computePosteriorProbability(0.5, 200.0);
        double pLow = FellegiSunterPersonSearch.computePosteriorProbability(1e-6, -200.0);
        assertFalse(Double.isNaN(pHigh));
        assertFalse(Double.isNaN(pLow));
        assertEquals(1.0, pHigh, 1e-9);
        assertEquals(0.0, pLow, 1e-9);
    }

    private static Patient patient(String famn, String firstn, String birthd, String sex, String addr) {
        Patient p = new Patient();
        p.setVariable("FAMN", famn);
        p.setVariable("FIRSTN", firstn);
        p.setVariable("BIRTHD", birthd);
        p.setVariable("SEX", sex);
        p.setVariable("ADDR", addr);
        return p;
    }
}
