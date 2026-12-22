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
package canreg.server;

import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Resolves the boot password for encrypted Derby databases in both GUI and headless server modes.
 *
 * Resolution priority:
 * <ol>
 *   <li>{@code canreg.db.password.file} system property or {@code CANREG_DB_PASSWORD_FILE} env var</li>
 *   <li>{@code canreg.db.password} system property or {@code CANREG_DB_PASSWORD} env var</li>
 *   <li>Interactive console password prompt (if a TTY console is attached)</li>
 *   <li>GUI prompt supplier (only when not headless)</li>
 * </ol>
 */
public final class HeadlessPasswordProvider {

    public static final String PROP_DB_PASSWORD_FILE = "canreg.db.password.file";
    public static final String ENV_DB_PASSWORD_FILE = "CANREG_DB_PASSWORD_FILE";
    public static final String PROP_DB_PASSWORD = "canreg.db.password";
    public static final String ENV_DB_PASSWORD = "CANREG_DB_PASSWORD";

    private HeadlessPasswordProvider() {
    }

    /**
     * Resolves the database boot password using the current runtime environment.
     *
     * @param guiPrompt supplier showing a GUI password dialog when not running headless
     * @return the boot password characters, or {@code null} if a GUI prompt was cancelled
     * @throws IllegalStateException if a configured password file is invalid/unreadable or if no
     *         password is available in headless mode
     */
    public static char[] resolveBootPassword(Supplier<char[]> guiPrompt) {
        return resolveBootPassword(
                GraphicsEnvironment.isHeadless(),
                System::getProperty,
                System::getenv,
                () -> {
                    Console console = System.console();
                    if (console == null) {
                        return null;
                    }
                    return console.readPassword("Please enter the CanReg5 database boot password: ");
                },
                guiPrompt
        );
    }

    /**
     * Testable overload allowing injection of headless state, property/env lookups, console reader,
     * and GUI prompt.
     */
    public static char[] resolveBootPassword(
            boolean headless,
            Function<String, String> sysPropLookup,
            Function<String, String> envLookup,
            Supplier<char[]> consoleReader,
            Supplier<char[]> guiPrompt) {

        String filePath = firstNonBlank(
                sysPropLookup != null ? sysPropLookup.apply(PROP_DB_PASSWORD_FILE) : null,
                envLookup != null ? envLookup.apply(ENV_DB_PASSWORD_FILE) : null
        );
        if (filePath != null) {
            return readPasswordFromFile(Paths.get(filePath.trim()));
        }

        String directPassword = firstNonBlank(
                sysPropLookup != null ? sysPropLookup.apply(PROP_DB_PASSWORD) : null,
                envLookup != null ? envLookup.apply(ENV_DB_PASSWORD) : null
        );
        if (directPassword != null) {
            return directPassword.toCharArray();
        }

        if (consoleReader != null) {
            char[] consolePassword = consoleReader.get();
            if (consolePassword != null && consolePassword.length > 0) {
                return consolePassword;
            }
        }

        if (!headless && guiPrompt != null) {
            return guiPrompt.get();
        }

        throw new IllegalStateException(
                "Encrypted CanReg5 database requires a boot password in headless mode. "
                        + "Set -D" + PROP_DB_PASSWORD_FILE + "=<path> or " + ENV_DB_PASSWORD_FILE
                        + " (or " + ENV_DB_PASSWORD + ")."
        );
    }

    private static char[] readPasswordFromFile(Path path) {
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IllegalStateException(
                    "Database boot password file does not exist or is not readable: " + path
            );
        }
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line = reader.readLine();
            if (line == null) {
                throw new IllegalStateException(
                        "Database boot password file is empty: " + path
                );
            }
            // Strip any trailing CR/LF (BufferedReader.readLine already strips line terminators,
            // but guard against trailing CR if malformed).
            while (line.endsWith("\r") || line.endsWith("\n")) {
                line = line.substring(0, line.length() - 1);
            }
            if (line.isEmpty()) {
                throw new IllegalStateException(
                        "Database boot password file is empty: " + path
                );
            }
            return line.toCharArray();
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to read database boot password file: " + path, ex
            );
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return null;
    }
}
