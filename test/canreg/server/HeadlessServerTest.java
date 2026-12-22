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

import canreg.common.Globals;
import canreg.common.ServerLauncher;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class HeadlessServerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void passwordFileSystemPropertyWinsAndStripsNewlines() throws Exception {
        Path propFile = tempFolder.newFile("prop.pw").toPath();
        Files.writeString(propFile, "secret-from-prop\r\nsecond-line\n", StandardCharsets.UTF_8);

        Path envFile = tempFolder.newFile("env.pw").toPath();
        Files.writeString(envFile, "secret-from-env\n", StandardCharsets.UTF_8);

        Map<String, String> props = Map.of(
                HeadlessPasswordProvider.PROP_DB_PASSWORD_FILE, propFile.toString(),
                HeadlessPasswordProvider.PROP_DB_PASSWORD, "direct-prop"
        );
        Map<String, String> env = Map.of(
                HeadlessPasswordProvider.ENV_DB_PASSWORD_FILE, envFile.toString(),
                HeadlessPasswordProvider.ENV_DB_PASSWORD, "direct-env"
        );

        AtomicBoolean guiCalled = new AtomicBoolean(false);
        char[] result = HeadlessPasswordProvider.resolveBootPassword(
                true,
                props::get,
                env::get,
                () -> "console".toCharArray(),
                () -> {
                    guiCalled.set(true);
                    return "gui".toCharArray();
                }
        );

        assertArrayEquals("secret-from-prop".toCharArray(), result);
        assertFalse(guiCalled.get());
    }

    @Test
    public void passwordFileEnvVarWorks() throws Exception {
        Path envFile = tempFolder.newFile("env.pw").toPath();
        Files.writeString(envFile, "env-file-secret\n", StandardCharsets.UTF_8);

        char[] result = HeadlessPasswordProvider.resolveBootPassword(
                true,
                k -> null,
                Map.of(HeadlessPasswordProvider.ENV_DB_PASSWORD_FILE, envFile.toString())::get,
                () -> null,
                () -> failWithGui()
        );

        assertArrayEquals("env-file-secret".toCharArray(), result);
    }

    @Test
    public void directEnvPasswordWorksWhenNoFileSet() {
        char[] result = HeadlessPasswordProvider.resolveBootPassword(
                true,
                k -> null,
                Map.of(HeadlessPasswordProvider.ENV_DB_PASSWORD, "direct-env-secret")::get,
                () -> null,
                () -> failWithGui()
        );

        assertArrayEquals("direct-env-secret".toCharArray(), result);
    }

    @Test(expected = IllegalStateException.class)
    public void missingPasswordFileThrowsWithoutGuiFallback() {
        Path missing = tempFolder.getRoot().toPath().resolve("no-such-password-file");

        HeadlessPasswordProvider.resolveBootPassword(
                false,
                Map.of(HeadlessPasswordProvider.PROP_DB_PASSWORD_FILE, missing.toString())::get,
                k -> null,
                () -> "console".toCharArray(),
                () -> failWithGui()
        );
    }

    @Test(expected = IllegalStateException.class)
    public void headlessWithoutPasswordThrowsWithoutGuiPrompt() {
        HeadlessPasswordProvider.resolveBootPassword(
                true,
                k -> null,
                k -> null,
                () -> null,
                () -> failWithGui()
        );
    }

    @Test
    public void nonHeadlessFallsBackToGuiPrompt() {
        char[] result = HeadlessPasswordProvider.resolveBootPassword(
                false,
                k -> null,
                k -> null,
                () -> null,
                () -> "gui-secret".toCharArray()
        );

        assertArrayEquals("gui-secret".toCharArray(), result);
    }

    @Test
    public void parseArgsSupportsPositionalRegistryWithDefaults() {
        ServerLauncher.ServerOptions opts = ServerLauncher.parseArgs(new String[]{"TRN"});
        assertEquals("TRN", opts.registryCode());
        assertEquals(Globals.DEFAULT_SERVER_ADDRESS, opts.host());
        assertEquals(Globals.DEFAULT_PORT, opts.port());
        assertFalse(opts.startDbServer());
        assertNull(opts.dbPasswordFile());
        assertFalse(opts.helpRequested());
    }

    @Test
    public void parseArgsSupportsAllHeadlessFlags() {
        ServerLauncher.ServerOptions opts = ServerLauncher.parseArgs(new String[]{
                "--registry", "TRN",
                "--host", "0.0.0.0",
                "--port", "1200",
                "--start-db-server",
                "--db-password-file", "/etc/canreg5/TRN.dbpw"
        });
        assertEquals("TRN", opts.registryCode());
        assertEquals("0.0.0.0", opts.host());
        assertEquals(1200, opts.port());
        assertTrue(opts.startDbServer());
        assertEquals("/etc/canreg5/TRN.dbpw", opts.dbPasswordFile());
        assertFalse(opts.helpRequested());
    }

    @Test
    public void parseArgsSupportsHelpFlag() {
        ServerLauncher.ServerOptions opts = ServerLauncher.parseArgs(new String[]{"--help"});
        assertTrue(opts.helpRequested());
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseArgsRejectsPortZero() {
        ServerLauncher.parseArgs(new String[]{"--registry", "TRN", "--port", "0"});
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseArgsRejectsNonNumericPort() {
        ServerLauncher.parseArgs(new String[]{"--registry", "TRN", "--port", "abc"});
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseArgsRejectsUnknownFlag() {
        ServerLauncher.parseArgs(new String[]{"--bogus"});
    }

    private static char[] failWithGui() {
        fail("GUI prompt must not be invoked");
        return null;
    }
}
