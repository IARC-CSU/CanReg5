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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Jackson JSON persistence helper for {@link FellegiSunterModel} snapshots
 * (including learned {@code m}/{@code u} probabilities, blocking passes,
 * and term-frequency histograms).
 */
public final class LinkageModelStore {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    private LinkageModelStore() {
    }

    public static void save(FellegiSunterModel model, File targetFile) throws IOException {
        if (targetFile == null) {
            throw new IllegalArgumentException("targetFile must not be null");
        }
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        MAPPER.writeValue(targetFile, model);
    }

    public static void save(FellegiSunterModel model, Path targetPath) throws IOException {
        save(model, targetPath.toFile());
    }

    public static FellegiSunterModel load(File sourceFile) throws IOException {
        if (sourceFile == null) {
            throw new IllegalArgumentException("sourceFile must not be null");
        }
        return MAPPER.readValue(sourceFile, FellegiSunterModel.class);
    }

    public static FellegiSunterModel load(Path sourcePath) throws IOException {
        return load(sourcePath.toFile());
    }

    public static String toJson(FellegiSunterModel model) throws IOException {
        return MAPPER.writeValueAsString(model);
    }

    public static FellegiSunterModel fromJson(String json) throws IOException {
        return MAPPER.readValue(json, FellegiSunterModel.class);
    }
}
