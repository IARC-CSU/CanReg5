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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Multi-pass disjunctive (OR) blocking engine that builds hash buckets per
 * {@link BlockingRule} and deduplicates candidate pairs across passes.
 */
public class MultiPassBlocker implements Serializable {

    private static final long serialVersionUID = 1L;

    private final List<BlockingRule> rules;
    private int skippedOversizedBuckets;

    public MultiPassBlocker(List<BlockingRule> rules) {
        this.rules = (rules != null)
                ? Collections.unmodifiableList(new ArrayList<>(rules))
                : Collections.emptyList();
    }

    public List<BlockingRule> getRules() {
        return rules;
    }

    /**
     * Number of degenerate oversized buckets skipped in the most recent execution.
     */
    public int getSkippedOversizedBuckets() {
        return skippedOversizedBuckets;
    }

    /**
     * Generates deduplicated candidate pair adjacency lists for global duplicate search.
     * Enforces the CanReg5 global-search ordering convention: for each anchor record {@code idA}
     * in {@code targetIds}, includes {@code idB} iff {@code idB > idA} or {@code idB} is outside
     * {@code targetIds}.
     *
     * @param patientsData map from integer patient record ID to extracted variable array
     * @param targetIds    IDs within the requested scan range (when {@code null}, scans all keys)
     * @param unknownCodes per-column unknown value codes aligned with {@code patientsData} values
     * @return map {@code idA -> list of deduplicated candidate idB}
     */
    public Map<Integer, List<Integer>> buildCandidateAdjacency(
            Map<Integer, Object[]> patientsData,
            Set<Integer> targetIds,
            String[] unknownCodes) {
        skippedOversizedBuckets = 0;
        if (patientsData == null || patientsData.isEmpty() || rules.isEmpty()) {
            return Collections.emptyMap();
        }

        Set<Integer> anchors = (targetIds != null) ? targetIds : patientsData.keySet();
        Map<Integer, List<Integer>> adjacency = new HashMap<>(anchors.size());
        Set<Long> seenPairs = new HashSet<>();

        for (BlockingRule rule : rules) {
            if (rule == null || rule.getKeySpecs().isEmpty()) {
                continue;
            }
            int maxBucketSize = rule.getMaxBucketSize();
            Map<String, List<Integer>> buckets = new HashMap<>();
            Map<Integer, List<String>> anchorKeys = new HashMap<>(anchors.size());

            for (Map.Entry<Integer, Object[]> entry : patientsData.entrySet()) {
                int id = entry.getKey();
                List<String> keys = rule.extractCompositeKeys(entry.getValue(), unknownCodes);
                if (keys.isEmpty()) {
                    continue;
                }
                for (String key : keys) {
                    buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(id);
                }
                if (anchors.contains(id)) {
                    anchorKeys.put(id, keys);
                }
            }

            for (Map.Entry<Integer, List<String>> entry : anchorKeys.entrySet()) {
                int idA = entry.getKey();
                for (String key : entry.getValue()) {
                    List<Integer> bucket = buckets.get(key);
                    if (bucket == null || bucket.size() < 2) {
                        continue;
                    }
                    if (maxBucketSize > 0 && bucket.size() > maxBucketSize) {
                        skippedOversizedBuckets++;
                        continue;
                    }
                    for (int idB : bucket) {
                        if (idB == idA) {
                            continue;
                        }
                        if (idB > idA || (targetIds != null && !targetIds.contains(idB))) {
                            long pairKey = packPair(idA, idB);
                            if (seenPairs.add(pairKey)) {
                                adjacency.computeIfAbsent(idA, k -> new ArrayList<>()).add(idB);
                            }
                        }
                    }
                }
            }
        }
        return adjacency;
    }

    /**
     * Finds deduplicated candidate IDs matching {@code targetRecord} across all blocking rules.
     */
    public Set<Integer> findCandidatesForRecord(
            Object[] targetRecord,
            int targetRecordId,
            Map<Integer, Object[]> patientsData,
            String[] unknownCodes) {
        skippedOversizedBuckets = 0;
        if (targetRecord == null || patientsData == null || patientsData.isEmpty() || rules.isEmpty()) {
            return Collections.emptySet();
        }

        Set<Integer> candidates = new LinkedHashSet<>();
        for (BlockingRule rule : rules) {
            if (rule == null || rule.getKeySpecs().isEmpty()) {
                continue;
            }
            List<String> targetKeys = rule.extractCompositeKeys(targetRecord, unknownCodes);
            if (targetKeys.isEmpty()) {
                continue;
            }
            Set<String> targetKeySet = new HashSet<>(targetKeys);
            List<Integer> ruleMatches = new ArrayList<>();
            int maxBucketSize = rule.getMaxBucketSize();

            for (Map.Entry<Integer, Object[]> entry : patientsData.entrySet()) {
                int candidateId = entry.getKey();
                if (candidateId == targetRecordId) {
                    continue;
                }
                List<String> candidateKeys = rule.extractCompositeKeys(entry.getValue(), unknownCodes);
                for (String ck : candidateKeys) {
                    if (targetKeySet.contains(ck)) {
                        ruleMatches.add(candidateId);
                        break;
                    }
                }
            }

            if (maxBucketSize > 0 && ruleMatches.size() > maxBucketSize) {
                skippedOversizedBuckets++;
                continue;
            }
            candidates.addAll(ruleMatches);
        }
        return candidates;
    }

    private static long packPair(int id1, int id2) {
        int lo = Math.min(id1, id2);
        int hi = Math.max(id1, id2);
        return (((long) lo) << 32) | (hi & 0xffffffffL);
    }
}
