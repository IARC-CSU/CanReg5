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

import java.io.Serializable;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Empirical term-frequency histograms per variable used to weight exact
 * agreements according to value rarity.
 */
public class TermFrequencyTable implements Serializable {

    private static final long serialVersionUID = 1L;
    private static final double MIN_FREQ = 1e-6;
    private static final double MAX_FREQ = 0.999;

    private Map<String, Integer> totalCounts = new LinkedHashMap<>();
    private Map<String, Map<String, Integer>> valueCounts = new LinkedHashMap<>();

    public TermFrequencyTable() {
    }

    /**
     * Scans {@code records} once and builds normalized value frequencies per variable.
     */
    public static TermFrequencyTable build(
            String[] variableNames,
            String[] unknownCodes,
            Collection<Object[]> records) {
        TermFrequencyTable table = new TermFrequencyTable();
        if (variableNames == null || records == null) {
            return table;
        }
        int numVars = variableNames.length;
        for (int i = 0; i < numVars; i++) {
            table.totalCounts.put(variableNames[i], 0);
            table.valueCounts.put(variableNames[i], new LinkedHashMap<>());
        }

        for (Object[] record : records) {
            if (record == null) {
                continue;
            }
            for (int i = 0; i < numVars && i < record.length; i++) {
                Object obj = record[i];
                String raw = (obj != null) ? obj.toString().trim() : "";
                String unknown = (unknownCodes != null && i < unknownCodes.length) ? unknownCodes[i] : null;
                if (raw.isEmpty() || (unknown != null && raw.equals(unknown))) {
                    continue;
                }
                String norm = StringComparators.normalize(raw);
                if (norm.isEmpty()) {
                    continue;
                }
                String varName = variableNames[i];
                table.totalCounts.put(varName, table.totalCounts.getOrDefault(varName, 0) + 1);
                Map<String, Integer> counts = table.valueCounts.computeIfAbsent(varName, k -> new LinkedHashMap<>());
                counts.put(norm, counts.getOrDefault(norm, 0) + 1);
            }
        }
        return table;
    }

    public boolean hasVariable(String variableName) {
        return variableName != null && totalCounts.getOrDefault(variableName, 0) > 0;
    }

    /**
     * Returns smoothed empirical frequency {@code count(v) / total} in {@code [1e-6, 0.999]},
     * or {@link Double#NaN} if no observations exist for {@code variableName}.
     */
    public double getFrequency(String variableName, String value) {
        if (!hasVariable(variableName)) {
            return Double.NaN;
        }
        int total = totalCounts.get(variableName);
        String norm = StringComparators.normalize(value);
        Map<String, Integer> counts = valueCounts.get(variableName);
        int count = (counts != null) ? counts.getOrDefault(norm, 0) : 0;
        double freq = Math.max(1.0, count) / (double) total;
        return Math.max(MIN_FREQ, Math.min(MAX_FREQ, freq));
    }

    public Map<String, Integer> getTotalCounts() {
        return totalCounts;
    }

    public void setTotalCounts(Map<String, Integer> totalCounts) {
        this.totalCounts = (totalCounts != null) ? new LinkedHashMap<>(totalCounts) : new LinkedHashMap<>();
    }

    public Map<String, Map<String, Integer>> getValueCounts() {
        return valueCounts;
    }

    public void setValueCounts(Map<String, Map<String, Integer>> valueCounts) {
        this.valueCounts = (valueCounts != null) ? new LinkedHashMap<>(valueCounts) : new LinkedHashMap<>();
    }
}
