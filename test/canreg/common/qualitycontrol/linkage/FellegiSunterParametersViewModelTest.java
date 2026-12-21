package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.PersonSearchVariable;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import canreg.common.qualitycontrol.linkage.FellegiSunterModel.TrainingDiagnostics;
import canreg.common.qualitycontrol.linkage.FellegiSunterParametersViewModel.BlockingRuleRow;
import canreg.common.qualitycontrol.linkage.FellegiSunterParametersViewModel.VariableRow;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit tests for {@link FellegiSunterParametersViewModel}.
 */
public class FellegiSunterParametersViewModelTest {

    @Test
    public void testNullModelProducesSafeFallback() {
        FellegiSunterParametersViewModel vm = FellegiSunterParametersViewModel.fromModel(null);
        assertEquals("No Fellegi-Sunter model configured", vm.getStatusText());
        assertEquals("-", vm.getPriorLambdaText());
        assertEquals("-", vm.getThresholdsText());
        assertEquals("Not loaded", vm.getTermFrequencyText());
        assertTrue(vm.getVariableRows().isEmpty());
        assertTrue(vm.getBlockingRuleRows().isEmpty());
    }

    @Test
    public void testTrainedModelPopulatesDiagnosticsProbabilitiesWeightsAndBlockingRules() {
        FellegiSunterModel model = new FellegiSunterModel();
        model.setPriorLambda(0.00425);
        model.setLowerThreshold(52.5f);
        model.setUpperThreshold(87.0f);
        model.setDiagnostics(new TrainingDiagnostics(1250, 50000, 3400, 14, true, false, 1e-6));

        Map<ComparisonLevel, Double> m = new EnumMap<>(ComparisonLevel.class);
        m.put(ComparisonLevel.EXACT, 0.90);
        m.put(ComparisonLevel.HIGH_PARTIAL, 0.05);
        m.put(ComparisonLevel.LOW_PARTIAL, 0.03);
        m.put(ComparisonLevel.DISAGREE, 0.02);

        Map<ComparisonLevel, Double> u = new EnumMap<>(ComparisonLevel.class);
        u.put(ComparisonLevel.EXACT, 0.005);
        u.put(ComparisonLevel.HIGH_PARTIAL, 0.015);
        u.put(ComparisonLevel.LOW_PARTIAL, 0.030);
        u.put(ComparisonLevel.DISAGREE, 0.950);

        FellegiSunterVariableConfig surnameCfg = new FellegiSunterVariableConfig(
                "FAMN", CompareAlgorithms.jaro_winkler, 0, true, m, u);
        PersonSearchVariable psvSex = new PersonSearchVariable();
        psvSex.setVariable(new DatabaseVariablesListElement("Patient", 2, "SEX", "Dict"));
        psvSex.setAlgorithm(CompareAlgorithms.code);
        FellegiSunterVariableConfig sexDefaults = FellegiSunterVariableConfig.defaultPriorsFor(psvSex);
        FellegiSunterVariableConfig sexCfg = new FellegiSunterVariableConfig(
                "SEX", CompareAlgorithms.code, 0, false,
                sexDefaults.getMProbabilities(),
                sexDefaults.getUProbabilities());
        model.setVariables(Arrays.asList(surnameCfg, sexCfg));

        TermFrequencyTable tf = TermFrequencyTable.build(
                new String[]{"FAMN"},
                new String[]{null},
                Arrays.asList(new Object[]{"SMITH"}, new Object[]{"JONES"}));
        model.setTermFrequencyTable(tf);

        model.setBlockingRules(Arrays.asList(
                new BlockingRule("Pass1_SoundexBirth", Arrays.asList(
                        new KeySpec(0, "FAMN", KeyTransform.SOUNDEX, 0),
                        new KeySpec(1, "BIRTHD", KeyTransform.YEAR, 1)), 2000),
                new BlockingRule("Pass2_SexExact", Collections.singletonList(
                        new KeySpec(2, "SEX", KeyTransform.EXACT, 0)), 5000)));

        FellegiSunterParametersViewModel vm = FellegiSunterParametersViewModel.fromModel(model);
        assertEquals("EM trained (1250 records, 3400 pairs, 14 iterations, converged)", vm.getStatusText());
        assertEquals("0.004250", vm.getPriorLambdaText());
        assertEquals("52.5% / 87.0%", vm.getThresholdsText());
        assertEquals("Loaded (1 variable)", vm.getTermFrequencyText());

        assertEquals(2, vm.getVariableRows().size());
        VariableRow famnRow = vm.getVariableRows().get(0);
        assertEquals("FAMN", famnRow.getVariableName());
        assertEquals("jaro_winkler", famnRow.getAlgorithm());
        assertTrue(famnRow.isUseTermFrequency());
        assertEquals(0.90, famnRow.getMExact(), 1e-9);
        assertEquals(0.005, famnRow.getUExact(), 1e-9);
        assertEquals(Math.log(0.90 / 0.005) / Math.log(2.0), famnRow.getExactWeightBits(), 1e-6);
        assertEquals(Math.log(0.02 / 0.950) / Math.log(2.0), famnRow.getDisagreeWeightBits(), 1e-6);

        Object[] tableRow = famnRow.toTableRow();
        assertEquals(13, tableRow.length);
        assertEquals("FAMN", tableRow[0]);
        assertEquals("Yes", tableRow[2]);
        assertEquals("0.9000", tableRow[3]);

        assertEquals(2, vm.getBlockingRuleRows().size());
        BlockingRuleRow pass1 = vm.getBlockingRuleRows().get(0);
        assertEquals("Pass1_SoundexBirth", pass1.getRuleName());
        assertEquals("FAMN (SOUNDEX), BIRTHD (YEAR \u00b11)", pass1.getKeysDescription());
        assertEquals(2000, pass1.getMaxBucketSize());
    }

    @Test
    public void testXmlConfiguredAndColdStartStatuses() {
        FellegiSunterModel xmlOnly = new FellegiSunterModel();
        FellegiSunterParametersViewModel xmlVm = FellegiSunterParametersViewModel.fromModel(xmlOnly);
        assertEquals("Configured from XML / default priors (run EM to estimate on registry data)", xmlVm.getStatusText());
        assertEquals("Not loaded (using global u probabilities)", xmlVm.getTermFrequencyText());

        FellegiSunterModel coldStart = new FellegiSunterModel();
        coldStart.setDiagnostics(new TrainingDiagnostics(12, 66, 40, 0, true, true, 0.0));
        FellegiSunterParametersViewModel coldVm = FellegiSunterParametersViewModel.fromModel(coldStart);
        assertEquals("Cold-start priors (12 records; insufficient data/duplicates for EM)", coldVm.getStatusText());
    }
}
