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

import canreg.common.PersonSearchVariable;
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.PersonSearcher;
import canreg.common.qualitycontrol.PersonSearcher.CompareAlgorithms;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeySpec;
import canreg.common.qualitycontrol.linkage.BlockingRule.KeyTransform;
import java.util.ArrayList;
import java.util.List;

/**
 * Translates single-patient blocking criteria (both legacy conjunctive blocks and
 * Fellegi–Sunter multi-pass disjunctive rules) into Derby SQL {@code WHERE} clauses.
 */
public final class SqlBlockingQueryBuilder {

    private SqlBlockingQueryBuilder() {
    }

    /**
     * Builds the SQL {@code WHERE} filter string (without the {@code WHERE} keyword) for querying
     * candidate rows in {@code APP.PATIENT}.
     *
     * @return {@code ""} when a full-table scan is required (unblocked or purely phonetic pass),
     *         {@code null} when required blocked fields on {@code patient} are missing/malformed
     *         (meaning zero matches are possible), or a SQL predicate otherwise.
     */
    public static String buildSinglePatientWhereClause(Patient patient, PersonSearcher searcher) {
        if (patient == null || searcher == null) {
            return "";
        }
        if (searcher instanceof FellegiSunterPersonSearch
                && searcher.getBlockingRules() != null
                && !searcher.getBlockingRules().isEmpty()) {
            return buildMultiPassClause(patient, searcher);
        }
        return buildLegacyClause(patient, searcher.getSearchVariables());
    }

    private static String buildMultiPassClause(Patient patient, PersonSearcher searcher) {
        PersonSearchVariable[] psv = searcher.getSearchVariables();
        String[] unknownCodes = searcher.getUnknownCodes();
        List<String> orClauses = new ArrayList<>();

        for (BlockingRule rule : searcher.getBlockingRules()) {
            if (rule == null || rule.getKeySpecs().isEmpty()) {
                continue;
            }
            boolean passValid = true;
            List<String> andClauses = new ArrayList<>();

            for (KeySpec spec : rule.getKeySpecs()) {
                String varName = spec.getVariableName();
                Object varObj = patient.getVariable(varName);
                String val = (varObj != null) ? varObj.toString().trim() : "";
                int colIdx = spec.getColumnIndex();
                String unknown = (unknownCodes != null && colIdx >= 0 && colIdx < unknownCodes.length)
                        ? unknownCodes[colIdx]
                        : null;

                if (val.isEmpty() || (unknown != null && val.equals(unknown))) {
                    passValid = false;
                    break;
                }

                KeyTransform transform = spec.getTransform();
                if (transform == KeyTransform.YEAR) {
                    String dateClause = buildDateYearClause(varName, val, spec.getYearRange());
                    if (dateClause == null) {
                        passValid = false;
                        break;
                    }
                    andClauses.add(dateClause);
                } else if (transform == KeyTransform.EXACT) {
                    CompareAlgorithms alg = (psv != null && colIdx >= 0 && colIdx < psv.length && psv[colIdx] != null)
                            ? psv[colIdx].getCompareAlgorithm()
                            : null;
                    if (CompareAlgorithms.number.equals(alg)) {
                        if (!isNumeric(val)) {
                            passValid = false;
                            break;
                        }
                        andClauses.add(varName + "=" + val);
                    } else {
                        andClauses.add(varName + "='" + escapeSql(val) + "'");
                    }
                }
                // Phonetic and prefix transforms are verified in memory to avoid false negatives from accents/truncation.
            }

            if (passValid) {
                if (andClauses.isEmpty()) {
                    return ""; // Purely phonetic/prefix pass: cannot narrow safely in SQL, fall back to full scan
                }
                orClauses.add("(" + String.join(" AND ", andClauses) + ")");
            }
        }

        if (orClauses.isEmpty()) {
            return null;
        }
        return String.join(" OR ", orClauses);
    }

    private static String buildLegacyClause(Patient patient, PersonSearchVariable[] psv) {
        if (psv == null || psv.length == 0) {
            return "";
        }
        List<String> andClauses = new ArrayList<>();
        for (PersonSearchVariable var : psv) {
            if (var == null || !var.isBlock()) {
                continue;
            }
            CompareAlgorithms alg = var.getCompareAlgorithm();
            if (alg != null && alg.isPhonetic()) {
                continue;
            }
            String attr = var.getName();
            Object varObj = patient.getVariable(attr);
            String val = (varObj != null) ? varObj.toString().trim() : "";
            if (CompareAlgorithms.date.equals(alg)) {
                String dateClause = buildDateYearClause(attr, val, var.getYearRange());
                if (dateClause == null) {
                    return null;
                }
                andClauses.add(dateClause);
            } else if (CompareAlgorithms.number.equals(alg)) {
                if (val.isEmpty() || !isNumeric(val)) {
                    return null;
                }
                andClauses.add(attr + "=" + val);
            } else {
                if (val.isEmpty()) {
                    return null;
                }
                andClauses.add(attr + "='" + escapeSql(val) + "'");
            }
        }
        return String.join(" AND ", andClauses);
    }

    private static String buildDateYearClause(String columnName, String value, int yearRange) {
        if (value == null || value.length() < 4) {
            return null;
        }
        try {
            int year = Integer.parseInt(value.substring(0, 4));
            int margin = Math.max(0, yearRange) + 1;
            int startRange = year - margin;
            int endRange = year + margin;
            return columnName + " > '" + startRange + "1231' AND " + columnName + " < '" + endRange + "0101'";
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean isNumeric(String val) {
        try {
            Long.parseLong(val);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static String escapeSql(String val) {
        return val.replace("'", "''");
    }
}
