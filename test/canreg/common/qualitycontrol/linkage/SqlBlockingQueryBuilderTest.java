package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.DefaultPersonSearch;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit tests for {@link SqlBlockingQueryBuilder} and {@link BlockingRule#defaultMultiPassRules}.
 */
public class SqlBlockingQueryBuilderTest {

    private DatabaseVariablesListElement famnVar;
    private DatabaseVariablesListElement firstnVar;
    private DatabaseVariablesListElement birthdVar;
    private DatabaseVariablesListElement sexVar;
    private DatabaseVariablesListElement addrVar;
    private DatabaseVariablesListElement[] dbVars;

    @Before
    public void setUp() {
        famnVar = new DatabaseVariablesListElement("Patient", 1, "FAMN", "Alpha");
        famnVar.setStandardVariableName(Globals.StandardVariableNames.Surname.toString());
        firstnVar = new DatabaseVariablesListElement("Patient", 2, "FIRSTN", "Alpha");
        firstnVar.setStandardVariableName(Globals.StandardVariableNames.FirstName.toString());
        birthdVar = new DatabaseVariablesListElement("Patient", 3, "BIRTHD", "Date");
        birthdVar.setStandardVariableName(Globals.StandardVariableNames.BirthDate.toString());
        birthdVar.setUnknownCode("99999999");
        sexVar = new DatabaseVariablesListElement("Patient", 4, "SEX", "Dict");
        sexVar.setStandardVariableName(Globals.StandardVariableNames.Sex.toString());
        sexVar.setUnknownCode("9");
        addrVar = new DatabaseVariablesListElement("Patient", 5, "ADDR", "Dict");
        addrVar.setStandardVariableName(Globals.StandardVariableNames.AddressCode.toString());
        addrVar.setUnknownCode("999");
        dbVars = new DatabaseVariablesListElement[]{famnVar, firstnVar, birthdVar, sexVar, addrVar};
    }

    @Test
    public void testLegacyConjunctiveClauseEscapesQuotesSkipsPhoneticsAndHandlesMissing() {
        PersonSearchVariable pFamn = new PersonSearchVariable();
        pFamn.setVariable(famnVar);
        pFamn.setAlgorithm(CompareAlgorithms.double_metaphone);
        pFamn.setBlock(true); // Phonetic must be skipped in SQL pushdown

        PersonSearchVariable pBirth = new PersonSearchVariable();
        pBirth.setVariable(birthdVar);
        pBirth.setAlgorithm(CompareAlgorithms.date);
        pBirth.setYearRange(1);
        pBirth.setBlock(true);

        PersonSearchVariable pSex = new PersonSearchVariable();
        pSex.setVariable(sexVar);
        pSex.setAlgorithm(CompareAlgorithms.exact);
        pSex.setBlock(true);

        DefaultPersonSearch legacy = new DefaultPersonSearch(dbVars);
        legacy.setSearchVariables(new PersonSearchVariable[]{pFamn, pBirth, pSex});

        Patient p = new Patient();
        p.setVariable("FAMN", "O'BRIEN");
        p.setVariable("BIRTHD", "19700415");
        p.setVariable("SEX", "1");

        String sql = SqlBlockingQueryBuilder.buildSinglePatientWhereClause(p, legacy);
        assertEquals("BIRTHD > '19681231' AND BIRTHD < '19720101' AND SEX='1'", sql);

        // Missing blocked value returns null (short-circuit to empty match set)
        Patient missingBirth = new Patient();
        missingBirth.setVariable("FAMN", "SMITH");
        missingBirth.setVariable("BIRTHD", "");
        missingBirth.setVariable("SEX", "1");
        assertNull(SqlBlockingQueryBuilder.buildSinglePatientWhereClause(missingBirth, legacy));
    }

    @Test
    public void testMultiPassDisjunctiveOrClauseAndPartialMissingPassFallback() {
        PersonSearchVariable[] psvs = new PersonSearchVariable[5];
        psvs[0] = psv(famnVar, CompareAlgorithms.jaro_winkler, 0);
        psvs[1] = psv(firstnVar, CompareAlgorithms.jaro_winkler, 0);
        psvs[2] = psv(birthdVar, CompareAlgorithms.date, 1);
        psvs[3] = psv(sexVar, CompareAlgorithms.code, 0);
        psvs[4] = psv(addrVar, CompareAlgorithms.code, 0);

        List<BlockingRule> rules = BlockingRule.defaultMultiPassRules(dbVars, psvs);
        assertEquals(4, rules.size());

        FellegiSunterModel model = new FellegiSunterModel();
        model.setVariables(Arrays.asList(
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[0]),
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[1]),
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[2]),
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[3]),
                FellegiSunterVariableConfig.defaultPriorsFor(psvs[4])));
        model.setBlockingRules(rules);

        FellegiSunterPersonSearch fs = new FellegiSunterPersonSearch(dbVars, model);

        Patient full = new Patient();
        full.setVariable("FAMN", "SMITH");
        full.setVariable("FIRSTN", "JANE");
        full.setVariable("BIRTHD", "19700415");
        full.setVariable("SEX", "2");
        full.setVariable("ADDR", "105");

        String clause = SqlBlockingQueryBuilder.buildSinglePatientWhereClause(full, fs);
        assertEquals(
                "(SEX='2' AND BIRTHD > '19681231' AND BIRTHD < '19720101') OR (BIRTHD='19700415') OR (BIRTHD='19700415' AND ADDR='105') OR (SEX='2')",
                clause);

        // Missing ADDR drops Pass 3 while keeping the other passes active
        Patient missingAddr = new Patient();
        missingAddr.setVariable("FAMN", "SMITH");
        missingAddr.setVariable("FIRSTN", "JANE");
        missingAddr.setVariable("BIRTHD", "19700415");
        missingAddr.setVariable("SEX", "2");
        missingAddr.setVariable("ADDR", "999");

        String partialClause = SqlBlockingQueryBuilder.buildSinglePatientWhereClause(missingAddr, fs);
        assertEquals(
                "(SEX='2' AND BIRTHD > '19681231' AND BIRTHD < '19720101') OR (BIRTHD='19700415') OR (SEX='2')",
                partialClause);

        // Purely phonetic pass must fall back to "" (full scan) so no candidates are lost
        FellegiSunterModel phoneticModel = new FellegiSunterModel();
        phoneticModel.setVariables(Collections.singletonList(FellegiSunterVariableConfig.defaultPriorsFor(psvs[0])));
        phoneticModel.setBlockingRules(Collections.singletonList(
                new BlockingRule("PhoneticOnly",
                        Collections.singletonList(new KeySpec(0, "FAMN", KeyTransform.DOUBLE_METAPHONE, 0)))));
        FellegiSunterPersonSearch phoneticSearcher = new FellegiSunterPersonSearch(dbVars, phoneticModel);
        assertEquals("", SqlBlockingQueryBuilder.buildSinglePatientWhereClause(full, phoneticSearcher));
    }

    private static PersonSearchVariable psv(DatabaseVariablesListElement el, CompareAlgorithms alg, int yearRange) {
        PersonSearchVariable psv = new PersonSearchVariable();
        psv.setVariable(el);
        psv.setAlgorithm(alg);
        psv.setYearRange(yearRange);
        return psv;
    }
}
