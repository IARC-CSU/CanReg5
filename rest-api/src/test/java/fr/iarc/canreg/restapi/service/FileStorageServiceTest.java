package fr.iarc.canreg.restapi.service;

import fr.iarc.canreg.restapi.AppProperties;
import fr.iarc.canreg.restapi.model.BulkImportContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

class FileStorageServiceTest {

    @TempDir
    Path tempDir;

    private Path uploadDir;
    private Path reportDir;
    private FileStorageService service;

    @BeforeEach
    void setUp() {
        uploadDir = tempDir.resolve("upload");
        reportDir = tempDir.resolve("report");
        AppProperties props = new AppProperties();
        props.setBulkUploadDir(uploadDir.toString());
        props.setBulkReportDir(reportDir.toString());
        props.setBulkUploadDirDeleteOnStartup(false);
        service = new FileStorageService(props);
    }

    @Test
    void storesFileUsingUuidNameInsideUserDirectory() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "csvFile", "patients.csv", "text/csv", "regno\n1\n".getBytes(StandardCharsets.UTF_8));

        BulkImportContext ctx = service.storeFile(file, "hospitalA");
        Path stored = ctx.getInputFilePath().toAbsolutePath().normalize();

        assertTrue(stored.startsWith(uploadDir.resolve("hospitalA").toAbsolutePath().normalize()));
        assertTrue(stored.getFileName().toString().endsWith(".upload"));
        assertFalse(stored.getFileName().toString().contains("patients.csv"));
        assertEquals("patients.csv", ctx.getOriginalFileName());
        assertTrue(Files.exists(stored));
    }

    @Test
    void rejectsTraversalFilename() {
        MockMultipartFile file = new MockMultipartFile(
                "csvFile", "../evil.csv", "text/csv", "x".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> service.storeFile(file, "hospitalA"));
    }

    @Test
    void stripsDirectoryPrefixesAndControlCharacters() {
        MockMultipartFile file = new MockMultipartFile(
                "csvFile", "dir\\sub/line1\r\nline2.csv", "text/csv", "x".getBytes(StandardCharsets.UTF_8));

        BulkImportContext ctx = service.storeFile(file, "hospitalA");
        assertEquals("line1  line2.csv", ctx.getOriginalFileName());
        assertFalse(ctx.getOriginalFileName().contains("\n"));
        assertFalse(ctx.getOriginalFileName().contains("/"));
        assertFalse(ctx.getOriginalFileName().contains("\\"));
    }

    @Test
    void createsReportFileSafelyForShortInputName() {
        Path input = uploadDir.resolve("hospitalA").resolve("a");
        Path report = service.createReportFile(input, "hospitalA");

        assertTrue(report.toAbsolutePath().normalize()
                .startsWith(reportDir.resolve("hospitalA").toAbsolutePath().normalize()));
        assertEquals("report-a.log", report.getFileName().toString());
        assertTrue(Files.exists(report));
    }

    @Test
    void deletesUploadFileOnlyInsideUploadDirectory() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "csvFile", "patients.csv", "text/csv", "regno\n1\n".getBytes(StandardCharsets.UTF_8));
        BulkImportContext ctx = service.storeFile(file, "hospitalA");
        Path stored = ctx.getInputFilePath();
        assertTrue(Files.exists(stored));

        service.deleteUploadFileQuietly(stored);
        assertFalse(Files.exists(stored));

        Path outside = tempDir.resolve("keep-me.txt");
        Files.writeString(outside, "do not delete");
        service.deleteUploadFileQuietly(outside);
        assertTrue(Files.exists(outside));
    }

    @Test
    void appliesOwnerOnlyPermissionsOnPosixFilesystems() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "csvFile", "patients.csv", "text/csv", "regno\n1\n".getBytes(StandardCharsets.UTF_8));
        BulkImportContext ctx = service.storeFile(file, "hospitalA");
        try {
            var perms = Files.getPosixFilePermissions(ctx.getInputFilePath());
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(perms));
        } catch (UnsupportedOperationException ignored) {
            // Non-POSIX filesystem
        }
    }
}
