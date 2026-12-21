package fr.iarc.canreg.restapi.controller;

import canreg.common.Globals;
import canreg.common.database.User;
import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.model.BulkImportBehaviour;
import fr.iarc.canreg.restapi.model.BulkImportWorker;
import fr.iarc.canreg.restapi.security.config.WebSecurityConfig;
import fr.iarc.canreg.restapi.security.service.CanregDbDetailService;
import fr.iarc.canreg.restapi.service.AuditLogService;
import fr.iarc.canreg.restapi.service.BulkImportService;
import fr.iarc.canreg.restapi.service.BulkImportWorkerService;
import fr.iarc.canreg.restapi.service.FileStorageService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {BulkImportWorkerController.class, CanregDbDetailService.class, WebSecurityConfig.class})
@AutoConfigureMockMvc
@WebMvcTest(properties = {"server.error.include-message=always", "role=API"})
class BulkImportWorkerControllerTest {

    @TempDir
    Path tempDir;

    @MockitoBean
    private CanRegDAO canRegDAO;

    @MockitoBean
    private FileStorageService fileStorageService;

    @MockitoBean
    private BulkImportService bulkImportService;

    @MockitoBean
    private BulkImportWorkerService bulkImportWorkerService;

    @MockitoBean
    private AuditLogService auditLogService;

    @Autowired
    private MockMvc mockMvc;

    private BulkImportWorker worker;

    @BeforeEach
    void setUp() throws Exception {
        User owner = new User();
        owner.setUserName("hospitalA");
        owner.setUserRightLevel(Globals.UserRightLevels.API);
        Mockito.when(canRegDAO.getUserByUsername("hospitalA")).thenReturn(owner);

        Path inputFile = tempDir.resolve("input.csv");
        Path reportFile = tempDir.resolve("report.log");
        Files.writeString(inputFile, "regno\n1\n");
        Files.writeString(reportFile, "1: OK");

        worker = new BulkImportWorker();
        worker.setId(7L);
        worker.setStatus(BulkImportWorker.FINISHED);
        worker.setUserName("hospitalA");
        worker.setInputFilePath(inputFile.toString());
        worker.setReportFilePath(reportFile.toString());
        worker.setOriginalFileName("input.csv");
        worker.setDataType("PATIENT");
        worker.setDelimiter(",");
        worker.setEncoding("UTF-8");
        worker.setImportBehaviour(BulkImportBehaviour.CREATE_ONLY);
        worker.setVariableNames("regno");

        Mockito.when(bulkImportWorkerService.getWorkerByPublicId(worker.getPublicId())).thenReturn(Optional.of(worker));
    }

    @Test
    @WithMockUser(value = "hospitalA", roles = "API")
    void ownerCanReadStatusAndReport() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/status/" + worker.getPublicId()))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.content().string("FINISHED"));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/report/" + worker.getPublicId()))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.content().string("1: OK"));

        Mockito.verify(auditLogService).recordApiEvent(
                "hospitalA",
                "API_WORKER_REPORT_READ",
                "PATIENT",
                0,
                "workerId=" + worker.getPublicId());
    }

    @Test
    @WithMockUser(value = "hospitalB", roles = "API")
    void otherUserCannotReadStatusOrReport() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/status/" + worker.getPublicId()))
                .andExpect(MockMvcResultMatchers.status().isNotFound());

        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/report/" + worker.getPublicId()))
                .andExpect(MockMvcResultMatchers.status().isNotFound());

        Mockito.verify(auditLogService, Mockito.never()).recordApiEvent(
                Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt(), Mockito.any());
    }

    @Test
    void workerRoundTripsWriteModeAndCommaSeparatedVariableNames() {
        fr.iarc.canreg.restapi.model.BulkImportContext ctx = new fr.iarc.canreg.restapi.model.BulkImportContext(
                tempDir.resolve("in.csv"), "in.csv");
        ctx.setReportFilePath(tempDir.resolve("rep.log"));
        ctx.setDataType("PATIENT");
        ctx.setDelimiter(",");
        ctx.setEncoding(java.nio.charset.StandardCharsets.UTF_8);
        ctx.setImportBehaviour(BulkImportBehaviour.CREATE_ONLY);
        ctx.setWrite(true);
        ctx.setUserName("hospitalA");
        ctx.setVariableNames(java.util.List.of("regno", "famn", "birthd"));

        BulkImportWorker w = new BulkImportWorker();
        w.setBulkImportContextProperties(ctx);

        fr.iarc.canreg.restapi.model.BulkImportContext restored = w.createBulkImportContextFromWorker();
        org.junit.jupiter.api.Assertions.assertTrue(restored.isWrite());
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of("regno", "famn", "birthd"), restored.getVariableNames());
    }

    @Test
    void scheduledFileImportPersistsErrorStatusAndDeletesUploadOnFailure() {
        BulkImportWorkerController controller = new BulkImportWorkerController();
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "fileStorageService", fileStorageService);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "bulkImportService", bulkImportService);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "bulkImportWorkerService", bulkImportWorkerService);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "bulkUploadDeleteAfterImport", true);

        worker.setStatus(BulkImportWorker.WAITING);
        Mockito.when(bulkImportWorkerService.getOldestWorkerWaiting()).thenReturn(Optional.of(worker));
        Mockito.doThrow(new fr.iarc.canreg.restapi.exception.ServerException("boom"))
                .when(bulkImportService).importFile(Mockito.any());

        controller.scheduledFileImport();

        org.junit.jupiter.api.Assertions.assertEquals(BulkImportWorker.ERROR, worker.getStatus());
        org.junit.jupiter.api.Assertions.assertEquals("boom", worker.getMessage());
        Mockito.verify(bulkImportWorkerService, Mockito.times(2)).createOrUpdate(worker);
        Mockito.verify(fileStorageService).deleteUploadFileQuietly(Mockito.any(Path.class));
    }
}
