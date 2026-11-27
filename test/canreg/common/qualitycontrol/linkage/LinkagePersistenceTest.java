package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.Tools;
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.DefaultPersonSearch;
import canreg.common.qualitycontrol.PersonSearcher;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import canreg.server.management.SystemDescription;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Persistence tests for JSON model storage ({@link LinkageModelStore}) and
 * backward-compatible XML configuration ({@link SystemDescription} / {@link Tools}).
 */
public class LinkagePersistenceTest {

    @Test
    public void testJsonModelRoundTripPreservesExactScoresAndTfTable() throws Exception {
        DatabaseVariablesListElement famn = new DatabaseVariablesListElement("Patient", 1, "FAMN", "Alpha");
        famn.setStandardVariableName(Globals.StandardVariableNames.Surname.toString());
        DatabaseVariablesListElement birthd = new DatabaseVariablesListElement("Patient", 2, "BIRTHD", "Date");
        birthd.setUnknownCode("99999999");

        DatabaseVariablesListElement[] dbVars = {famn, birthd};
        PersonSearchVariable p1 = new PersonSearchVariable();
        p1.setVariable(famn);
        p1.setAlgorithm(CompareAlgorithms.jaro_winkler);
        PersonSearchVariable p2 = new PersonSearchVariable();
        p2.setVariable(birthd);
        p2.setAlgorithm(CompareAlgorithms.date);
        p2.setYearRange(1);

        Map<Integer, Object[]> corpus = new LinkedHashMap<>();
        corpus.put(1, new Object[]{"ZABKOWSKI", "19700415", "P1"});
        corpus.put(2, new Object[]{"SMITH", "19750101", "P2"});
        corpus.put(3, new Object[]{"SMITH", "19800202", "P3"});

        FellegiSunterTrainer trainer = new FellegiSunterTrainer();
        FellegiSunterModel model = trainer.train(
                dbVars,
                new PersonSearchVariable[]{p1, p2},
                Collections.singletonList(new BlockingRule("BirthYear",
                        Collections.singletonList(new KeySpec(1, "BIRTHD", KeyTransform.YEAR, 0)), 5000)),
                corpus,
                true);

        File tempJson = Files.createTempFile("canreg-fs-model-", ".json").toFile();
        tempJson.deleteOnExit();

        LinkageModelStore.save(model, tempJson);
        FellegiSunterModel reloaded = LinkageModelStore.load(tempJson);

        assertNotNull(reloaded.getTermFrequencyTable());
        assertEquals(model.getPriorLambda(), reloaded.getPriorLambda(), 1e-9);
        assertEquals(model.getBlockingRules().size(), reloaded.getBlockingRules().size());

        FellegiSunterPersonSearch before = new FellegiSunterPersonSearch(dbVars, model);
        FellegiSunterPersonSearch after = new FellegiSunterPersonSearch(dbVars, reloaded);

        Patient a = new Patient();
        a.setVariable("FAMN", "ZABKOWSKI");
        a.setVariable("BIRTHD", "19700415");
        Patient b = new Patient();
        b.setVariable("FAMN", "ZABKOWSKI");
        b.setVariable("BIRTHD", "19700415");

        assertEquals(before.compare(a, b), after.compare(a, b), 0.0001f);
    }

    @Test
    public void testSystemXmlRoundTripForLegacyAndFellegiSunterSearchers() throws Exception {
        SystemDescription sysDesc = new SystemDescription("test/canreg/test-system.xml");

        // 1. Legacy test-system.xml defaults to DefaultPersonSearch
        PersonSearcher initial = Tools.createPersonSearcher(sysDesc.getSystemDescriptionDocument(), Globals.NAMESPACE);
        assertTrue(initial instanceof DefaultPersonSearch);
        assertEquals("legacy", Tools.getPersonSearchLinkageMethod(sysDesc.getSystemDescriptionDocument(), Globals.NAMESPACE));

        // 2. Persist FellegiSunterPersonSearch into XML DOM and reload via Tools.createPersonSearcher
        DatabaseVariablesListElement[] vars = Tools.getVariableListElements(
                sysDesc.getSystemDescriptionDocument(), Globals.NAMESPACE);
        PersonSearchVariable[] psvs = Tools.getPersonSearchVariables(
                sysDesc.getSystemDescriptionDocument(), Globals.NAMESPACE);

        FellegiSunterModel model = new FellegiSunterModel();
        model.setPriorLambda(0.0035);
        model.setLowerThreshold(55.0f);
        model.setUpperThreshold(88.0f);
        model.setVariables(Arrays.asList(
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[0]),
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[1])));
        model.setBlockingRules(Collections.singletonList(
                new BlockingRule("Var0Exact",
                        Collections.singletonList(new KeySpec(0, psvs[0].getName(), KeyTransform.EXACT, 0)), 2500)));

        FellegiSunterPersonSearch fsSearcher = new FellegiSunterPersonSearch(vars, model);
        sysDesc.setPersonSearcher(fsSearcher);

        PersonSearcher reloaded = Tools.createPersonSearcher(sysDesc.getSystemDescriptionDocument(), Globals.NAMESPACE);
        assertTrue("Expected FellegiSunterPersonSearch from XML", reloaded instanceof FellegiSunterPersonSearch);

        FellegiSunterModel reloadedModel = ((FellegiSunterPersonSearch) reloaded).getModel();
        assertEquals(0.0035, reloadedModel.getPriorLambda(), 1e-6);
        assertEquals(55.0f, reloadedModel.getLowerThreshold(), 0.01f);
        assertEquals(88.0f, reloadedModel.getUpperThreshold(), 0.01f);
        assertEquals(1, reloadedModel.getBlockingRules().size());
        assertEquals(2500, reloadedModel.getBlockingRules().get(0).getMaxBucketSize());
        assertEquals("Var0Exact", reloadedModel.getBlockingRules().get(0).getName());

        // 3. Save Fellegi-Sunter XML to file and reload via SystemDescription
        File tempXml = Files.createTempFile("canreg-sys-fs-", ".xml").toFile();
        tempXml.deleteOnExit();
        sysDesc.saveSystemDescriptionXML(tempXml.getAbsolutePath());

        SystemDescription reloadedFsDesc = new SystemDescription(tempXml.getAbsolutePath());
        assertEquals("fellegi_sunter",
                Tools.getPersonSearchLinkageMethod(reloadedFsDesc.getSystemDescriptionDocument(), Globals.NAMESPACE));
        PersonSearcher fileFsSearcher = Tools.createPersonSearcher(
                reloadedFsDesc.getSystemDescriptionDocument(), Globals.NAMESPACE);
        assertTrue(fileFsSearcher instanceof FellegiSunterPersonSearch);

        // 4. Switch back to legacy, persist to XML file, and verify explicit "legacy" linkage_method
        DefaultPersonSearch legacySearcher = new DefaultPersonSearch(vars);
        legacySearcher.setSearchVariables(psvs);
        legacySearcher.setThreshold(65.0f);
        reloadedFsDesc.setPersonSearcher(legacySearcher);
        reloadedFsDesc.saveSystemDescriptionXML(tempXml.getAbsolutePath());

        SystemDescription reloadedLegacyDesc = new SystemDescription(tempXml.getAbsolutePath());
        assertEquals("legacy",
                Tools.getPersonSearchLinkageMethod(reloadedLegacyDesc.getSystemDescriptionDocument(), Globals.NAMESPACE));
        PersonSearcher fileLegacySearcher = Tools.createPersonSearcher(
                reloadedLegacyDesc.getSystemDescriptionDocument(), Globals.NAMESPACE);
        assertTrue(fileLegacySearcher instanceof DefaultPersonSearch);
        assertEquals(65.0f, fileLegacySearcher.getThreshold(), 0.01f);
    }
}
