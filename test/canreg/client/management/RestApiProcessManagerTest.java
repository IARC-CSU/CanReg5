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
package canreg.client.management;

import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class RestApiProcessManagerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void findRestApiJarPrefersExplicitPath() throws Exception {
        Path dir = tempFolder.newFolder("jars").toPath();
        Files.createFile(dir.resolve("CanReg5-RestAPI-5.00.47ALPHA2.jar"));
        Path explicit = tempFolder.newFile("custom-api.jar").toPath();

        Optional<Path> found = RestApiProcessManager.findRestApiJar(List.of(dir), explicit.toString());
        assertTrue(found.isPresent());
        assertEquals(explicit.toAbsolutePath().normalize(), found.get());
    }

    @Test
    public void findRestApiJarIgnoresAuxiliaryJarsAndPicksNewest() throws Exception {
        Path dir = tempFolder.newFolder("target").toPath();
        Files.createFile(dir.resolve("CanReg5-RestAPI-5.00.47ALPHA1.jar"));
        Path newest = Files.createFile(dir.resolve("CanReg5-RestAPI-5.00.47ALPHA2.jar"));
        Files.createFile(dir.resolve("CanReg5-RestAPI-5.00.47ALPHA9-sources.jar"));
        Files.createFile(dir.resolve("CanReg5-RestAPI-5.00.47ALPHA9-javadoc.jar"));
        Files.createFile(dir.resolve("CanReg5-RestAPI-5.00.47ALPHA9-plain.jar"));
        Files.createFile(dir.resolve("canreg-api-9.9.9.jar.original"));

        Optional<Path> found = RestApiProcessManager.findRestApiJar(List.of(dir), null);
        assertTrue(found.isPresent());
        assertEquals(newest.toAbsolutePath().normalize(), found.get());
    }

    @Test
    public void findRestApiJarMatchesCanregApiPrefix() throws Exception {
        Path dir = tempFolder.newFolder("maven-target").toPath();
        Path apiJar = Files.createFile(dir.resolve("canreg-api-0.0.1-SNAPSHOT.jar"));

        Optional<Path> found = RestApiProcessManager.findRestApiJar(List.of(dir), null);
        assertTrue(found.isPresent());
        assertEquals(apiJar.toAbsolutePath().normalize(), found.get());
    }

    @Test
    public void findRestApiJarReturnsEmptyWhenMissing() throws Exception {
        Path dir = tempFolder.newFolder("empty").toPath();
        Files.createFile(dir.resolve("some-other-tool.jar"));

        Optional<Path> found = RestApiProcessManager.findRestApiJar(List.of(dir), null);
        assertFalse(found.isPresent());
    }

    @Test
    public void createTempDbConfigFileWritesRequiredPoolKeysAndRestrictivePermissions() throws Exception {
        Properties baseProps = new Properties();
        baseProps.setProperty("user", "testuser");
        baseProps.setProperty("password", "testpass");

        Path configFile = RestApiProcessManager.createTempDbConfigFile(1528, baseProps);
        try {
            assertTrue(Files.isRegularFile(configFile));

            Properties loaded = new Properties();
            try (InputStream in = Files.newInputStream(configFile)) {
                loaded.load(in);
            }

            assertEquals("org.apache.derby.jdbc.ClientDriver", loaded.getProperty("dataSourceClassName"));
            assertEquals("jdbc:derby://localhost:1528/", loaded.getProperty("derby.url"));
            assertEquals("testuser", loaded.getProperty("user"));
            assertEquals("testpass", loaded.getProperty("password"));
            assertEquals("0", loaded.getProperty("initialPoolSize"));
            assertEquals("20", loaded.getProperty("maximumPoolSize"));
            assertEquals("5", loaded.getProperty("maxIdleConnection"));
            assertEquals("10000", loaded.getProperty("connectionTimeout"));
            assertEquals("1800000", loaded.getProperty("maxLifetime"));
            assertEquals("APP", loaded.getProperty("schema"));
            assertEquals("PATIENT", loaded.getProperty("table"));

            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                Set<PosixFilePermission> perms = Files.getPosixFilePermissions(configFile);
                assertEquals(
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                        perms
                );
            }
        } finally {
            Files.deleteIfExists(configFile);
        }
    }

    @Test
    public void buildCommandBindsLocalhostWithSecureFlagsAndOptionalSettings() throws Exception {
        Path javaExe = Path.of("/usr/bin/java");
        Path apiJar = tempFolder.newFile("CanReg5-RestAPI-5.00.47ALPHA2.jar").toPath();
        Path registryFolder = tempFolder.newFolder("System").toPath();
        Path dbConfig = tempFolder.newFile("db.properties").toPath();
        Path existingSettings = tempFolder.newFile("settings.xml").toPath();
        Path missingSettings = tempFolder.getRoot().toPath().resolve("does-not-exist.xml");
        Path uploadDir = tempFolder.newFolder("upload").toPath();
        Path reportDir = tempFolder.newFolder("report").toPath();

        List<String> withSettings = RestApiProcessManager.buildCommand(
                javaExe, apiJar, "TRN", registryFolder, dbConfig, existingSettings, uploadDir, reportDir, 8080);

        assertTrue(withSettings.contains("-Djava.awt.headless=true"));
        assertTrue(withSettings.contains("--server.address=127.0.0.1"));
        assertTrue(withSettings.contains("--server.port=8080"));
        assertTrue(withSettings.contains("--registryCode=TRN"));
        assertTrue(withSettings.contains("--springdoc.swagger-ui.enabled=true"));
        assertTrue(withSettings.contains("--springdoc.api-docs.enabled=true"));
        assertTrue(withSettings.contains("--spring.h2.console.enabled=false"));
        assertTrue(withSettings.contains("--populationWriteEnabled=false"));
        assertTrue(withSettings.contains("--role=API"));
        assertTrue(withSettings.contains("--settingsFilePath=" + existingSettings.toAbsolutePath().normalize()));

        List<String> withoutSettings = RestApiProcessManager.buildCommand(
                javaExe, apiJar, "TRN", registryFolder, dbConfig, missingSettings, uploadDir, reportDir, 8081);

        assertTrue(withoutSettings.contains("--server.port=8081"));
        assertTrue(withoutSettings.stream().noneMatch(arg -> arg.startsWith("--settingsFilePath=")));
    }
}
