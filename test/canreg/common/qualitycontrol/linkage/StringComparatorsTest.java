package canreg.common.qualitycontrol.linkage;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Unit tests for {@link StringComparators}.
 */
public class StringComparatorsTest {

    @Test
    public void testNormalizeStripsAccentsAndUppercases() {
        assertEquals("", StringComparators.normalize(null));
        assertEquals("", StringComparators.normalize("   "));
        assertEquals("JOSE", StringComparators.normalize("  José  "));
        assertEquals("MULLER", StringComparators.normalize("Müller"));
        assertEquals("O'BRIEN", StringComparators.normalize("o'brien"));
    }

    @Test
    public void testJaroWinklerSimilarityAndPercent() {
        assertEquals(1.0, StringComparators.jaroWinklerSimilarity("Smith", "SMITH"), 0.0001);
        assertEquals(100, StringComparators.jaroWinklerPercent("José", "JOSE"));
        double martha = StringComparators.jaroWinklerSimilarity("MARTHA", "MARHTA");
        assertTrue("Expected high Jaro-Winkler for MARTHA/MARHTA, got " + martha, martha > 0.94);
        assertEquals(0, StringComparators.jaroWinklerPercent("", "SMITH"));
        assertTrue(StringComparators.jaroWinklerSimilarity("SMITH", "GONZALEZ") < 0.6);
    }

    @Test
    public void testDamerauLevenshteinDistanceAndPercent() {
        assertEquals(0, StringComparators.damerauLevenshteinDistance("Smith", "SMITH"));
        assertEquals(1, StringComparators.damerauLevenshteinDistance("CA", "AC"));
        assertEquals(1, StringComparators.damerauLevenshteinDistance("SMTIH", "SMITH"));
        assertEquals(3, StringComparators.damerauLevenshteinDistance("KITTEN", "SITTING"));
        assertEquals(80, StringComparators.damerauLevenshteinPercent("SMITH", "SMTIH"));
        assertEquals(0, StringComparators.damerauLevenshteinPercent("", "SMITH"));
    }

    @Test
    public void testDoubleMetaphoneHandlesVariantsAndNonLatinSafely() {
        assertTrue(StringComparators.doubleMetaphoneMatches("SMITH", "SCHMIDT"));
        assertTrue(StringComparators.doubleMetaphoneMatches("ROBERT", "RUPERT"));
        assertTrue(StringComparators.doubleMetaphoneMatches("KUCINSKI", "KUSINSKI"));
        assertFalse(StringComparators.doubleMetaphoneMatches("SMITH", "GONZALEZ"));

        // Non-Latin / non-alphabetic values must not throw NPE
        assertFalse(StringComparators.doubleMetaphoneMatches("محمد", "محمد"));
        assertFalse(StringComparators.doubleMetaphoneMatches("", "SMITH"));
        assertEquals(0, StringComparators.doubleMetaphoneKeys("12345").length);
    }

    @Test
    public void testColognePhoneticHandlesEuropeanVariantsAndNonLatinSafely() {
        assertTrue(StringComparators.colognePhoneticMatches("MÜLLER", "MUELLER"));
        assertTrue(StringComparators.colognePhoneticMatches("MAYER", "MEIER"));
        assertFalse(StringComparators.colognePhoneticMatches("MÜLLER", "SCHMIDT"));
        assertFalse(StringComparators.colognePhoneticMatches("ИВАНОВ", "ИВАНОВ"));
        assertEquals("", StringComparators.colognePhoneticKey(null));
    }

    @Test
    public void testSoundexNullSafeForNonLatinAndAccents() {
        assertTrue(StringComparators.soundexMatches("José", "JOSE"));
        assertTrue(StringComparators.soundexMatches("Robert", "Rupert"));
        assertFalse(StringComparators.soundexMatches("محمد", "محمد"));
        assertFalse(StringComparators.soundexMatches("ИВАНОВ", "ИВАНОВ"));
        assertEquals("", StringComparators.soundexKey("---"));
    }
}
