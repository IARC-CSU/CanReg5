package fr.iarc.canreg.restapi.controller;

import canreg.common.Globals;
import canreg.common.database.User;
import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.model.BulkImportBehaviour;
import fr.iarc.canreg.restapi.model.BulkImportWorker;
import fr.iarc.canreg.restapi.security.config.WebSecurityConfig;
import fr.iarc.canreg.restapi.security.service.CanregDbDetailService;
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
import org.springframework.boot.test.mock.mockito.MockBean;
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

    @MockBean
    private CanRegDAO canRegDAO;

    @MockBean
    private FileStorageService fileStorageService;

    @MockBean
    private BulkImportService bulkImportService;

    @MockBean
    private BulkImportWorkerService bulkImportWorkerService;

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

        Mockito.when(bulkImportWorkerService.getWorkerById(7L)).thenReturn(Optional.of(worker));
    }

    @Test
    @WithMockUser(value = "hospitalA", roles = "API")
    void ownerCanReadStatusAndReport() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/status/7"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.content().string("FINISHED"));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/report/7"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.content().string("1: OK"));
    }

    @Test
    @WithMockUser(value = "hospitalB", roles = "API")
    void otherUserCannotReadStatusOrReport() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/status/7"))
                .andExpect(MockMvcResultMatchers.status().isNotFound());

        mockMvc.perform(MockMvcRequestBuilders.get("/api/worker/report/7"))
                .andExpect(MockMvcResultMatchers.status().isNotFound());
    }
}
