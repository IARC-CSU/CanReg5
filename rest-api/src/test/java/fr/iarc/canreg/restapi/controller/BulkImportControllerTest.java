package fr.iarc.canreg.restapi.controller;

import fr.iarc.canreg.restapi.model.BulkImportContext;
import fr.iarc.canreg.restapi.service.AuditLogService;
import fr.iarc.canreg.restapi.service.BulkImportService;
import fr.iarc.canreg.restapi.service.BulkImportWorkerService;
import fr.iarc.canreg.restapi.service.FileStorageService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class BulkImportControllerTest {

    @TempDir
    Path tempDir;

    private FileStorageService fileStorageService;
    private BulkImportService bulkImportService;
    private BulkImportWorkerService bulkImportWorkerService;
    private AuditLogService auditLogService;
    private BulkImportController controller;
    private final Principal apiUser = () -> "hospitalA";

    @BeforeEach
    void setUp() {
        fileStorageService = Mockito.mock(FileStorageService.class);
        bulkImportService = Mockito.mock(BulkImportService.class);
        bulkImportWorkerService = Mockito.mock(BulkImportWorkerService.class);
        auditLogService = Mockito.mock(AuditLogService.class);

        controller = new BulkImportController();
        ReflectionTestUtils.setField(controller, "fileStorageService", fileStorageService);
        ReflectionTestUtils.setField(controller, "bulkImportService", bulkImportService);
        ReflectionTestUtils.setField(controller, "bulkImportWorkerService", bulkImportWorkerService);
        ReflectionTestUtils.setField(controller, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(controller, "bulkUploadDeleteAfterImport", true);
    }

    @Test
    void importCsvWithWorkerReturnsUuidPublicIdAndAuditsQueueEvent() throws Exception {
        Path input = tempDir.resolve("in.csv");
        Path report = tempDir.resolve("rep.log");
        Files.writeString(input, "regno\n1\n", StandardCharsets.UTF_8);
        Files.writeString(report, "waiting", StandardCharsets.UTF_8);

        BulkImportContext ctx = new BulkImportContext(input, "in.csv");
        Mockito.when(fileStorageService.storeFile(Mockito.any(), Mockito.eq("hospitalA"))).thenReturn(ctx);
        Mockito.when(fileStorageService.createReportFile(input, "hospitalA")).thenReturn(report);

        MockMultipartFile file = new MockMultipartFile("csvFile", "in.csv", "text/csv", "regno\n1\n".getBytes());
        ResponseEntity<String> response = controller.importCsvWithWorker(
                file, "PATIENT", "UTF-8", "COMMA", "CREATE_ONLY", "WRITE", apiUser);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        String returnedId = response.getBody();
        assertNotNull(returnedId);
        assertDoesNotThrow(() -> UUID.fromString(returnedId));
        Mockito.verify(auditLogService).recordApiEvent(
                "hospitalA",
                "API_BULK_IMPORT_QUEUED",
                "PATIENT",
                0,
                "workerId=" + returnedId + ",mode=WRITE,behaviour=CREATE_ONLY");
    }

    @Test
    void importCsvRejectsConcurrentSyncImportForSameUserAndReleasesLock() throws Exception {
        @SuppressWarnings("unchecked")
        Set<String> active = (Set<String>) ReflectionTestUtils.getField(controller, "activeSyncImports");
        active.add("hospitalA");

        MockMultipartFile file = new MockMultipartFile("csvFile", "in.csv", "text/csv", "regno\n1\n".getBytes());
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                controller.importCsv(file, "PATIENT", "UTF-8", "COMMA", "CREATE_ONLY", "TEST", apiUser));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.getStatusCode());

        // Once released, a subsequent import runs, audits, deletes upload, and releases lock
        active.remove("hospitalA");
        Path input = tempDir.resolve("in2.csv");
        Path report = tempDir.resolve("rep2.log");
        Files.writeString(input, "regno\n1\n", StandardCharsets.UTF_8);
        Files.writeString(report, "1: OK", StandardCharsets.UTF_8);

        BulkImportContext ctx = new BulkImportContext(input, "in2.csv");
        Mockito.when(fileStorageService.storeFile(Mockito.any(), Mockito.eq("hospitalA"))).thenReturn(ctx);
        Mockito.when(fileStorageService.createReportFile(input, "hospitalA")).thenReturn(report);

        ResponseEntity<String> response = controller.importCsv(
                file, "PATIENT", "UTF-8", "COMMA", "CREATE_ONLY", "TEST", apiUser);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertFalse(active.contains("hospitalA"));
        Mockito.verify(fileStorageService).deleteUploadFileQuietly(input);
        Mockito.verify(auditLogService).recordApiEvent(
                Mockito.eq("hospitalA"),
                Mockito.eq("API_BULK_IMPORT"),
                Mockito.eq("PATIENT"),
                Mockito.eq(0),
                Mockito.contains("mode=TEST,behaviour=CREATE_ONLY"));
    }
}
