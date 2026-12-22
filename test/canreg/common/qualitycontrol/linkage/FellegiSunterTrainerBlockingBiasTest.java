package canreg.common.qualitycontrol.linkage;

import canreg.common.DatabaseVariablesListElement;
import canreg.common.Globals;
import canreg.common.PersonSearchVariable;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Regression test for blocking bias in EM training.
 *
 * <p>With the default blocking passes, every pair of pass 1 agrees on sex and surname by
 * construction. When that agreement was counted as evidence in the E-step, EM ended up calling
 * nearly every candidate pair a match, and first name lost its weight (m(EXACT) close to u).
 * Birth date, a key in every default pass, was never estimated. EM now runs with a global
 * lambda and estimates every variable.</p>
 */
public class FellegiSunterTrainerBlockingBiasTest {

    private static final String[] SURNAMES = {
        "SILVA", "SANTOS", "OLIVEIRA", "SOUZA", "PEREIRA", "COSTA", "FERREIRA", "ALVES", "RIBEIRO", "GOMES",
        "MARTINS", "CARVALHO", "ROCHA", "LIMA", "ARAUJO", "BARBOSA", "MENDES", "CARDOSO", "NUNES", "MOREIRA",
        "PINTO", "TEIXEIRA", "CORREIA", "LOPES", "MONTEIRO", "MOURA", "FREITAS", "CAMPOS", "DIAS", "RAMOS",
        "VIEIRA", "CASTRO", "MACHADO", "REIS", "FONSECA", "BATISTA", "XAVIER", "MOTA", "CABRAL", "NOGUEIRA"
    };

    private static final String[] FIRST_NAMES = {
        "MARIA", "ANA", "JOAO", "JOSE", "PAULO", "LUCIA", "PEDRO", "CARLOS", "MARTA", "RITA",
        "RAFAEL", "TIAGO", "SOFIA", "INES", "BRUNO", "DIOGO", "HELENA", "CLARA", "MIGUEL", "NUNO",
        "LAURA", "BEATRIZ", "RUI", "VASCO", "TERESA", "SARA", "ANDRE", "FILIPE", "LUIS", "JOANA",
        "CATARINA", "GONCALO", "MARIANA", "RICARDO", "VERA", "SUSANA", "FABIO", "IRENE", "OLGA", "HUGO",
        "AMELIA", "BERNARDO", "CECILIA", "DANIEL", "EVA", "FLAVIO", "GUSTAVO", "ISABEL", "JULIO", "LEONOR"
    };

    @Test
    public void testFirstNameKeepsItsWeightWithDefaultBlockingPasses() {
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
        List<BlockingRule> rules = BlockingRule.defaultMultiPassRules(dbVars, searchVars);

        Random rng = new Random(2026L);
        Map<Integer, Object[]> records = new LinkedHashMap<>();
        int n = 3000;
        for (int i = 1; i <= n; i++) {
            String bd = String.format("%04d%02d%02d", 1925 + rng.nextInt(70), 1 + rng.nextInt(12), 1 + rng.nextInt(28));
            records.put(i, new Object[]{
                SURNAMES[rng.nextInt(SURNAMES.length)], FIRST_NAMES[rng.nextInt(FIRST_NAMES.length)],
                bd, rng.nextBoolean() ? "1" : "2", "P" + i});
        }
        // 150 duplicates: exact copies, surname typos and missing birth dates
        Set<Long> truePairs = new HashSet<>();
        int missingBirthDate = -1;
        for (int d = 0; d < 150; d++) {
            int baseId = 1 + d * 20;
            Object[] base = records.get(baseId);
            Object[] dup = base.clone();
            if (d % 3 == 1) {
                char[] ch = dup[0].toString().toCharArray();
                char tmp = ch[1];
                ch[1] = ch[2];
                ch[2] = tmp;
                dup[0] = new String(ch);
            } else if (d % 3 == 2) {
                dup[2] = "99999999";
            }
            int dupId = n + 1 + d;
            dup[4] = "DUP" + d;
            records.put(dupId, dup);
            truePairs.add(pack(baseId, dupId));
            if (d % 3 == 2 && missingBirthDate < 0) {
                missingBirthDate = dupId;
            }
        }

        FellegiSunterModel model = new FellegiSunterTrainer().train(dbVars, searchVars, rules, records, true);
        assertFalse(model.getDiagnostics().isUsedColdStartPriors());

        FellegiSunterVariableConfig first = model.getVariables().get(1);
        assertTrue("First name must keep its weight, m(EXACT)=" + first.getMProbability(ComparisonLevel.EXACT),
                first.getMProbability(ComparisonLevel.EXACT) > 0.5);
        assertTrue(first.getMProbability(ComparisonLevel.EXACT) > first.getMProbability(ComparisonLevel.DISAGREE));
        FellegiSunterVariableConfig birth = model.getVariables().get(2);
        assertNotEquals("Birth date must be estimated, not left at its prior",
                0.92, birth.getMProbability(ComparisonLevel.EXACT), 1e-6);
        assertTrue("Birth date m(EXACT)=" + birth.getMProbability(ComparisonLevel.EXACT),
                birth.getMProbability(ComparisonLevel.EXACT) > 0.8);
        FellegiSunterVariableConfig sur = model.getVariables().get(0);
        assertTrue("Surname must agree more often than disagree among matches",
                sur.getMProbability(ComparisonLevel.EXACT) > sur.getMProbability(ComparisonLevel.DISAGREE));

        // 150 matches among n(n-1)/2 pairs; EM no longer counts nearly every candidate pair as a match
        double total = (double) records.size() * (records.size() - 1) / 2.0;
        double trueLambda = truePairs.size() / total;
        assertTrue("lambda " + model.getPriorLambda() + " vs true " + trueLambda,
                model.getPriorLambda() > trueLambda / 5 && model.getPriorLambda() < trueLambda * 5);

        // The name-only default pass finds duplicates whose birth date is missing
        FellegiSunterPersonSearch searcher = new FellegiSunterPersonSearch(dbVars, model);
        Map<Integer, List<Integer>> adjacency = new MultiPassBlocker(searcher.getBlockingRules())
                .buildCandidateAdjacency(records, null, searcher.getUnknownCodes());
        int baseOfMissing = 1 + (missingBirthDate - n - 1) * 20;
        boolean found = adjacency.getOrDefault(baseOfMissing, List.of()).contains(missingBirthDate)
                || adjacency.getOrDefault(missingBirthDate, List.of()).contains(baseOfMissing);
        assertTrue("Duplicate with a missing birth date must be a candidate pair", found);
    }

    @Test
    public void testDefaultPassesIncludeOneWithoutBirthDate() {
        DatabaseVariablesListElement famn = var("FAMN", "Alpha", Globals.StandardVariableNames.Surname, null);
        DatabaseVariablesListElement firstn = var("FIRSTN", "Alpha", Globals.StandardVariableNames.FirstName, null);
        DatabaseVariablesListElement birthd = var("BIRTHD", "Date", Globals.StandardVariableNames.BirthDate, "99999999");
        DatabaseVariablesListElement[] dbVars = {famn, firstn, birthd};
        PersonSearchVariable[] searchVars = {
            psv(famn, CompareAlgorithms.jaro_winkler, 0),
            psv(firstn, CompareAlgorithms.jaro_winkler, 0),
            psv(birthd, CompareAlgorithms.date, 1)
        };
        List<BlockingRule> rules = BlockingRule.defaultMultiPassRules(dbVars, searchVars);
        boolean withoutBirthDate = false;
        for (BlockingRule rule : rules) {
            boolean usesBirthDate = false;
            for (BlockingRule.KeySpec spec : rule.getKeySpecs()) {
                usesBirthDate |= "BIRTHD".equals(spec.getVariableName());
            }
            withoutBirthDate |= !usesBirthDate;
        }
        assertTrue(withoutBirthDate);
    }

    private static DatabaseVariablesListElement var(
            String name, String type, Globals.StandardVariableNames std, String unknown) {
        DatabaseVariablesListElement el = new DatabaseVariablesListElement("Patient", 1, name, type);
        el.setStandardVariableName(std.toString());
        if (unknown != null) {
            el.setUnknownCode(unknown);
        }
        return el;
    }

    private static PersonSearchVariable psv(DatabaseVariablesListElement el, CompareAlgorithms alg, int yearRange) {
        PersonSearchVariable psv = new PersonSearchVariable();
        psv.setVariable(el);
        psv.setAlgorithm(alg);
        psv.setYearRange(yearRange);
        return psv;
    }

    private static long pack(int a, int b) {
        return (((long) Math.min(a, b)) << 32) | (Math.max(a, b) & 0xffffffffL);
    }
}
