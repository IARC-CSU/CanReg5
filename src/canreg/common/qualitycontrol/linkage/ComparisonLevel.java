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

/**
 * Discrete comparison outcome levels used by Fellegi–Sunter probabilistic record linkage.
 */
public enum ComparisonLevel implements Serializable {
    EXACT(100.0f),
    HIGH_PARTIAL(75.0f),
    LOW_PARTIAL(40.0f),
    DISAGREE(0.0f),
    MISSING(0.0f);

    private static final ComparisonLevel[] ACTIVE_LEVELS = {
        EXACT, HIGH_PARTIAL, LOW_PARTIAL, DISAGREE
    };

    private final float displaySimilarity;

    ComparisonLevel(float displaySimilarity) {
        this.displaySimilarity = displaySimilarity;
    }

    /**
     * Non-missing discrete comparison levels modeled by m/u probability distributions.
     */
    public static ComparisonLevel[] activeLevels() {
        return ACTIVE_LEVELS.clone();
    }

    /**
     * Human-friendly 0–100 display similarity percentage for UI explanation views.
     */
    public float toDisplaySimilarity() {
        return displaySimilarity;
    }
}
