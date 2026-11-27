package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.DefaultPersonSearch;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit tests for {@link MatchExplanationFormatter}.
 */
public class MatchExplanationFormatterTest {

    @Test
    public void testFormatFellegiSunterExplanationIncludesZoneAndWeights() {
        DatabaseVariablesListElement famn = new DatabaseVariablesListElement("Patient", 1, "FAMN", "Alpha");
        famn.setStandardVariableName(Globals.StandardVariableNames.Surname.toString());
        DatabaseVariablesListElement birthd = new DatabaseVariablesListElement("Patient", 2, "BIRTHD", "Date");
        birthd.setUnknownCode("99999999");
        DatabaseVariablesListElement sex = new DatabaseVariablesListElement("Patient", 3, "SEX", "Dict");
        sex.setUnknownCode("9");
        DatabaseVariablesListElement[] dbVars = {famn, birthd, sex};

        PersonSearchVariable p1 = new PersonSearchVariable();
        p1.setVariable(famn);
        p1.setAlgorithm(CompareAlgorithms.jaro_winkler);
        PersonSearchVariable p2 = new PersonSearchVariable();
        p2.setVariable(birthd);
        p2.setAlgorithm(CompareAlgorithms.date);
        PersonSearchVariable p3 = new PersonSearchVariable();
        p3.setVariable(sex);
        p3.setAlgorithm(CompareAlgorithms.code);

        FellegiSunterModel model = new FellegiSunterModel();
        model.setPriorLambda(0.002);
        model.setLowerThreshold(50.0f);
        model.setUpperThreshold(85.0f);
        model.setVariables(Arrays.asList(
                FellegiSunterVariableConfig.defaultPriorsFor(p1),
                FellegiSunterVariableConfig.defaultPriorsFor(p2),
                FellegiSunterVariableConfig.defaultPriorsFor(p3)));
        FellegiSunterPersonSearch fs = new FellegiSunterPersonSearch(dbVars, model);

        Patient a = new Patient();
        a.setVariable("FAMN", "ZABKOWSKI");
        a.setVariable("BIRTHD", "19700415");
        a.setVariable("SEX", "1");

        Patient b = new Patient();
        b.setVariable("FAMN", "ZABKOWSKI");
        b.setVariable("BIRTHD", "19700415");
        b.setVariable("SEX", "9");

        MatchExplanation exp = fs.explain(a, b);
        String formatted = MatchExplanationFormatter.format(exp, fs);

        assertTrue(formatted.contains("PROBABLE MATCH"));
        assertTrue(formatted.contains("Weight (bits)"));
        assertTrue(formatted.contains("FAMN"));
        assertTrue(formatted.contains("EXACT"));
        assertTrue(formatted.contains("MISSING"));
    }

    @Test
    public void testFormatLegacyBlockedExplanation() {
        DatabaseVariablesListElement sex = new DatabaseVariablesListElement("Patient", 1, "SEX", "Dict");
        PersonSearchVariable pSex = new PersonSearchVariable();
        pSex.setVariable(sex);
        pSex.setWeight(100f);
        pSex.setAlgorithm(CompareAlgorithms.exact);
        pSex.setBlock(true);

        DefaultPersonSearch legacy = new DefaultPersonSearch(new DatabaseVariablesListElement[]{sex});
        legacy.setSearchVariables(new PersonSearchVariable[]{pSex});

        Patient a = new Patient();
        a.setVariable("SEX", "1");
        Patient b = new Patient();
        b.setVariable("SEX", "2");

        MatchExplanation exp = legacy.explain(a, b);
        String formatted = MatchExplanationFormatter.format(exp, null);

        assertTrue(formatted.contains("Status: BLOCKED"));
        assertTrue(formatted.contains("BLOCK_FAIL"));
    }
}
