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
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Defines a single blocking pass made of one or more {@link KeySpec} components.
 * All components in a rule are combined conjunctively into composite bucket keys.
 */
public class BlockingRule implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final String KEY_SEPARATOR = "\u001F";

    public enum KeyTransform {
        EXACT,
        YEAR,
        PREFIX_3,
        SOUNDEX,
        DOUBLE_METAPHONE,
        COLOGNE_PHONETIC
    }

    /**
     * Single variable and transformation inside a {@link BlockingRule}.
     */
    public static final class KeySpec implements Serializable {

        private static final long serialVersionUID = 1L;

        private final int columnIndex;
        private final String variableName;
        private final KeyTransform transform;
        private final int yearRange;

        @JsonCreator
        public KeySpec(
                @JsonProperty("columnIndex") int columnIndex,
                @JsonProperty("variableName") String variableName,
                @JsonProperty("transform") KeyTransform transform,
                @JsonProperty("yearRange") int yearRange) {
            this.columnIndex = columnIndex;
            this.variableName = variableName;
            this.transform = (transform != null) ? transform : KeyTransform.EXACT;
            this.yearRange = Math.max(0, yearRange);
        }

        public int getColumnIndex() {
            return columnIndex;
        }

        public String getVariableName() {
            return variableName;
        }

        public KeyTransform getTransform() {
            return transform;
        }

        public int getYearRange() {
            return yearRange;
        }

        List<String> extractKeys(String rawValue) {
            if (rawValue == null) {
                return Collections.emptyList();
            }
            switch (transform) {
                case EXACT:
                    return Collections.singletonList(rawValue);
                case PREFIX_3: {
                    String norm = StringComparators.normalize(rawValue);
                    if (norm.isEmpty()) {
                        return Collections.emptyList();
                    }
                    return Collections.singletonList(norm.length() <= 3 ? norm : norm.substring(0, 3));
                }
                case YEAR: {
                    if (rawValue.length() < 4) {
                        return Collections.emptyList();
                    }
                    try {
                        int year = Integer.parseInt(rawValue.substring(0, 4));
                        if (yearRange == 0) {
                            return Collections.singletonList(Integer.toString(year));
                        }
                        List<String> years = new ArrayList<>(2 * yearRange + 1);
                        for (int y = year - yearRange; y <= year + yearRange; y++) {
                            years.add(Integer.toString(y));
                        }
                        return years;
                    } catch (NumberFormatException ex) {
                        return Collections.emptyList();
                    }
                }
                case SOUNDEX: {
                    String key = StringComparators.soundexKey(rawValue);
                    return key.isEmpty() ? Collections.emptyList() : Collections.singletonList(key);
                }
                case DOUBLE_METAPHONE: {
                    String[] keys = StringComparators.doubleMetaphoneKeys(rawValue);
                    return (keys.length == 0) ? Collections.emptyList() : Arrays.asList(keys);
                }
                case COLOGNE_PHONETIC: {
                    String key = StringComparators.colognePhoneticKey(rawValue);
                    return key.isEmpty() ? Collections.emptyList() : Collections.singletonList(key);
                }
                default:
                    return Collections.singletonList(rawValue);
            }
        }
    }

    private final String name;
    private final List<KeySpec> keySpecs;
    private final int maxBucketSize;

    public BlockingRule(String name, List<KeySpec> keySpecs) {
        this(name, keySpecs, 5000);
    }

    @JsonCreator
    public BlockingRule(
            @JsonProperty("name") String name,
            @JsonProperty("keySpecs") List<KeySpec> keySpecs,
            @JsonProperty("maxBucketSize") int maxBucketSize) {
        this.name = (name != null) ? name : "rule";
        this.keySpecs = (keySpecs != null)
                ? Collections.unmodifiableList(new ArrayList<>(keySpecs))
                : Collections.emptyList();
        this.maxBucketSize = Math.max(0, maxBucketSize);
    }

    public String getName() {
        return name;
    }

    public List<KeySpec> getKeySpecs() {
        return keySpecs;
    }

    /**
     * Maximum allowed bucket size for this rule, or {@code 0} for unlimited.
     */
    public int getMaxBucketSize() {
        return maxBucketSize;
    }

    /**
     * Builds all composite blocking keys for {@code record}.
     * Returns an empty list if any key variable is missing, unknown, or yields no key.
     */
    public List<String> extractCompositeKeys(Object[] record, String[] unknownCodes) {
        if (record == null || keySpecs.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> compositeKeys = Collections.singletonList("");
        for (int s = 0; s < keySpecs.size(); s++) {
            KeySpec spec = keySpecs.get(s);
            int idx = spec.getColumnIndex();
            if (idx < 0 || idx >= record.length) {
                return Collections.emptyList();
            }
            Object rawObj = record[idx];
            String raw = (rawObj != null) ? rawObj.toString().trim() : "";
            String unknown = (unknownCodes != null && idx < unknownCodes.length) ? unknownCodes[idx] : null;
            if (raw.isEmpty() || (unknown != null && raw.equals(unknown))) {
                return Collections.emptyList();
            }
            List<String> partKeys = spec.extractKeys(raw);
            if (partKeys.isEmpty()) {
                return Collections.emptyList();
            }
            List<String> next = new ArrayList<>(compositeKeys.size() * partKeys.size());
            for (String prefix : compositeKeys) {
                for (String part : partKeys) {
                    next.add(s == 0 ? part : (prefix + KEY_SEPARATOR + part));
                }
            }
            compositeKeys = next;
        }
        return compositeKeys;
    }

    /**
     * Converts legacy {@code block=true} settings on {@link PersonSearchVariable}s
     * into an equivalent unlimited ({@code maxBucketSize=0}) conjunctive {@link BlockingRule}.
     * Note that for blocked {@code date} variables with {@code yearRange > 0},
     * the symmetric range check ensures pairs within {@code yearRange} always share at least one key
     * (specifically {@code year_min + yearRange} if emitting range keys on only one side, or sharing
     * an overlapping year integer when both sides emit {@code y - yearRange .. y + yearRange}, which
     * covers up to {@code 2 * yearRange} — pairwise check filters out gaps {@code > yearRange}).
     */
    public static BlockingRule fromLegacyBlockedVariables(PersonSearchVariable[] searchVariables) {
        if (searchVariables == null || searchVariables.length == 0) {
            return null;
        }
        List<KeySpec> specs = new ArrayList<>();
        StringBuilder nameBuilder = new StringBuilder("LegacyBlock");
        for (int i = 0; i < searchVariables.length; i++) {
            PersonSearchVariable psv = searchVariables[i];
            if (psv == null || !psv.isBlock()) {
                continue;
            }
            CompareAlgorithms alg = psv.getCompareAlgorithm();
            KeyTransform transform;
            if (CompareAlgorithms.date.equals(alg)) {
                transform = KeyTransform.YEAR;
            } else if (CompareAlgorithms.soundex.equals(alg)) {
                transform = KeyTransform.SOUNDEX;
            } else if (CompareAlgorithms.double_metaphone.equals(alg)) {
                transform = KeyTransform.DOUBLE_METAPHONE;
            } else if (CompareAlgorithms.cologne_phonetic.equals(alg)) {
                transform = KeyTransform.COLOGNE_PHONETIC;
            } else {
                transform = KeyTransform.EXACT;
            }
            specs.add(new KeySpec(i, psv.getName(), transform, psv.getYearRange()));
            nameBuilder.append('_').append(psv.getName());
        }
        return specs.isEmpty() ? null : new BlockingRule(nameBuilder.toString(), specs, 0);
    }

    /**
     * Constructs default complementary disjunctive blocking passes from standard
     * patient variables present in {@code searchVars}.
     */
    public static List<BlockingRule> defaultMultiPassRules(
            DatabaseVariablesListElement[] dbVars,
            PersonSearchVariable[] searchVars) {
        if (searchVars == null || searchVars.length == 0) {
            return Collections.emptyList();
        }

        int surnameIdx = findVariableIndex(dbVars, searchVars, Globals.StandardVariableNames.Surname, "FAMN", "SURNAME");
        int firstNameIdx = findVariableIndex(dbVars, searchVars, Globals.StandardVariableNames.FirstName, "FIRSTN", "FIRSTNAME");
        int birthDateIdx = findVariableIndex(dbVars, searchVars, Globals.StandardVariableNames.BirthDate, "BIRTHD", "BIRTHDATE");
        int sexIdx = findVariableIndex(dbVars, searchVars, Globals.StandardVariableNames.Sex, "SEX");
        int addrIdx = findVariableIndex(dbVars, searchVars, Globals.StandardVariableNames.AddressCode, "ADDR", "ADDRESS");

        List<BlockingRule> rules = new ArrayList<>();
        if (surnameIdx >= 0 && birthDateIdx >= 0) {
            List<KeySpec> pass1 = new ArrayList<>();
            if (sexIdx >= 0) {
                pass1.add(new KeySpec(sexIdx, searchVars[sexIdx].getName(), KeyTransform.EXACT, 0));
            }
            pass1.add(new KeySpec(birthDateIdx, searchVars[birthDateIdx].getName(), KeyTransform.YEAR, 1));
            pass1.add(new KeySpec(surnameIdx, searchVars[surnameIdx].getName(), KeyTransform.DOUBLE_METAPHONE, 0));
            rules.add(new BlockingRule("Pass1_PhoneticSurname_BirthYear", pass1, 5000));
        }

        if (birthDateIdx >= 0 && firstNameIdx >= 0) {
            rules.add(new BlockingRule("Pass2_ExactBirthDate_FirstPrefix", Arrays.asList(
                    new KeySpec(birthDateIdx, searchVars[birthDateIdx].getName(), KeyTransform.EXACT, 0),
                    new KeySpec(firstNameIdx, searchVars[firstNameIdx].getName(), KeyTransform.PREFIX_3, 0)), 5000));
        }

        if (birthDateIdx >= 0 && addrIdx >= 0) {
            rules.add(new BlockingRule("Pass3_ExactBirthDate_Address", Arrays.asList(
                    new KeySpec(birthDateIdx, searchVars[birthDateIdx].getName(), KeyTransform.EXACT, 0),
                    new KeySpec(addrIdx, searchVars[addrIdx].getName(), KeyTransform.EXACT, 0)), 5000));
        }

        if (surnameIdx >= 0 && firstNameIdx >= 0) {
            // Without the birth date, so a missing or mistyped birth date does not hide a duplicate.
            // In SQL (data-entry check) only the sex key narrows; the rest is checked in memory.
            List<KeySpec> pass = new ArrayList<>();
            if (sexIdx >= 0) {
                pass.add(new KeySpec(sexIdx, searchVars[sexIdx].getName(), KeyTransform.EXACT, 0));
            }
            pass.add(new KeySpec(surnameIdx, searchVars[surnameIdx].getName(), KeyTransform.DOUBLE_METAPHONE, 0));
            pass.add(new KeySpec(firstNameIdx, searchVars[firstNameIdx].getName(), KeyTransform.PREFIX_3, 0));
            rules.add(new BlockingRule("Pass4_PhoneticSurname_FirstPrefix", pass, 5000));
        }

        if (rules.isEmpty()) {
            BlockingRule legacy = fromLegacyBlockedVariables(searchVars);
            if (legacy != null) {
                rules.add(legacy);
            } else {
                rules.add(new BlockingRule("Pass1_DefaultExact_" + searchVars[0].getName(),
                        Collections.singletonList(
                                new KeySpec(0, searchVars[0].getName(), KeyTransform.EXACT, 0)), 5000));
            }
        }
        return rules;
    }

    private static int findVariableIndex(
            DatabaseVariablesListElement[] dbVars,
            PersonSearchVariable[] searchVars,
            Globals.StandardVariableNames standardName,
            String... fallbackNames) {
        if (dbVars != null && standardName != null) {
            String std = standardName.toString();
            for (DatabaseVariablesListElement dbVar : dbVars) {
                if (dbVar != null && std.equalsIgnoreCase(dbVar.getStandardVariableName())) {
                    for (int i = 0; i < searchVars.length; i++) {
                        if (searchVars[i] != null && dbVar.getShortName().equalsIgnoreCase(searchVars[i].getName())) {
                            return i;
                        }
                    }
                }
            }
        }
        for (String fallback : fallbackNames) {
            for (int i = 0; i < searchVars.length; i++) {
                if (searchVars[i] != null && fallback.equalsIgnoreCase(searchVars[i].getName())) {
                    return i;
                }
            }
        }
        return -1;
    }
}
