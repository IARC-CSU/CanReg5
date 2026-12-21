package fr.iarc.canreg.restapi.service;

import canreg.common.Globals;
import canreg.common.checks.CheckRecordService;
import canreg.common.database.Patient;
import canreg.common.database.Source;
import canreg.common.database.Tumour;
import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.exception.DuplicateRecordException;
import fr.iarc.canreg.restapi.model.BulkImportBehaviour;
import fr.iarc.canreg.restapi.model.BulkImportContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class BulkImportServiceTest {

    @TempDir
    Path tempDir;

    private CanRegDAO holdingDao;
    private HoldingDbHandler holdingDbHandler;
    private CheckRecordService checkRecordService;
    private DataService dataService;
    private BulkImportService bulkImportService;

    @BeforeEach
    void setUp() {
        holdingDao = Mockito.mock(CanRegDAO.class);
        holdingDbHandler = Mockito.mock(HoldingDbHandler.class);
        checkRecordService = Mockito.mock(CheckRecordService.class);
        Mockito.when(holdingDbHandler.getDaoForApiUser("api_bot")).thenReturn(holdingDao);
        Mockito.when(checkRecordService.checkPatient(Mockito.any())).thenReturn(List.of());
        Mockito.when(checkRecordService.checkTumour(Mockito.any())).thenReturn(List.of());
        Mockito.when(checkRecordService.checkSource(Mockito.any())).thenReturn(List.of());

        dataService = new DataService();
        ReflectionTestUtils.setField(dataService, "holdingDbHandler", holdingDbHandler);
        ReflectionTestUtils.setField(dataService, "checkRecordService", checkRecordService);

        bulkImportService = new BulkImportService();
        ReflectionTestUtils.setField(bulkImportService, "dataService", dataService);
    }

    private BulkImportContext createContext(String csvContent, String dataType, BulkImportBehaviour behaviour, boolean write)
            throws Exception {
        Path input = tempDir.resolve("input.csv");
        Path report = tempDir.resolve("report.log");
        Files.writeString(input, csvContent, StandardCharsets.UTF_8);

        BulkImportContext ctx = new BulkImportContext(input, "input.csv");
        ctx.setReportFilePath(report);
        ctx.setDataType(dataType);
        ctx.setDelimiter(",");
        ctx.setEncoding(StandardCharsets.UTF_8);
        ctx.setImportBehaviour(behaviour);
        ctx.setWrite(write);
        ctx.setUserName("api_bot");
        return ctx;
    }

    @Test
    void createOnlyAndRejectSkipExistingRecords() throws Exception {
        Mockito.when(holdingDao.countPatientByPatientID(Mockito.any(Patient.class))).thenReturn(1);
        Mockito.when(holdingDao.getPatientIDVariableName()).thenReturn("regno");

        BulkImportContext rejectCtx = createContext(
                "patientrecordid,regno,famn\nP1,R1,Smith\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.REJECT, true);
        bulkImportService.importFile(rejectCtx);

        assertEquals(0, rejectCtx.getProcessedLinesOK());
        assertEquals(1, rejectCtx.getProcessedLinesKO());
        String report = Files.readString(rejectCtx.getReportFilePath(), StandardCharsets.UTF_8);
        assertTrue(report.contains("1: KO: Patient already exists"));
        Mockito.verify(holdingDao, Mockito.never()).editPatient(Mockito.any(), Mockito.anyBoolean());

        BulkImportContext createOnlyCtx = createContext(
                "patientrecordid,regno,famn\nP1,R1,Smith\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.CREATE_ONLY, true);
        bulkImportService.importFile(createOnlyCtx);
        assertEquals(0, createOnlyCtx.getProcessedLinesOK());
        assertEquals(1, createOnlyCtx.getProcessedLinesKO());
    }

    @Test
    void updateCreatesWhenPatientDoesNotExist() throws Exception {
        Mockito.when(holdingDao.countPatientByPatientRecordID(Mockito.any(Patient.class))).thenReturn(0);
        Mockito.when(holdingDao.savePatient(Mockito.any(Patient.class))).thenReturn(10);
        Patient savedDb = new Patient();
        savedDb.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, 10);
        savedDb.setVariable("patientrecordid", "P1");
        Mockito.when(holdingDao.getRecord(10, Globals.PATIENT_TABLE_NAME, false)).thenReturn(savedDb);

        BulkImportContext ctx = createContext(
                "patientrecordid,famn,sex\nP1,Smith,1\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.UPDATE, true);
        bulkImportService.importFile(ctx);

        assertEquals(1, ctx.getProcessedLinesOK());
        assertEquals(0, ctx.getProcessedLinesKO());
        Mockito.verify(holdingDao).savePatient(Mockito.any(Patient.class));
        Mockito.verify(holdingDao, Mockito.never()).editPatient(Mockito.any(), Mockito.anyBoolean());
    }

    @Test
    void updateMergesOnlyNonEmptyFieldsAndPreservesInternalId() throws Exception {
        Patient existing = new Patient();
        existing.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, 77);
        existing.setVariable("patientrecordid", "P1");
        existing.setVariable("famn", "OldName");
        existing.setVariable("sex", "2");

        Mockito.when(holdingDao.countPatientByPatientRecordID(Mockito.any(Patient.class))).thenReturn(1);
        Mockito.when(holdingDao.getPatientRecordIDVariableName()).thenReturn("patientrecordid");
        Mockito.when(holdingDao.getPatientByPatientRecordID("P1")).thenReturn(existing);
        Mockito.when(holdingDao.editPatient(Mockito.any(Patient.class), Mockito.eq(false))).thenReturn(true);

        BulkImportContext ctx = createContext(
                "patientrecordid,famn,sex\nP1,NewName,\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.UPDATE, true);
        bulkImportService.importFile(ctx);

        assertEquals(1, ctx.getProcessedLinesOK());
        ArgumentCaptor<Patient> captor = ArgumentCaptor.forClass(Patient.class);
        Mockito.verify(holdingDao).editPatient(captor.capture(), Mockito.eq(false));
        Patient updated = captor.getValue();
        assertEquals(77, updated.getVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME));
        assertEquals("NewName", updated.getVariable("famn"));
        assertEquals("2", updated.getVariable("sex"));
    }

    @Test
    void updateInTestModeValidatesWithoutWriting() throws Exception {
        Patient existing = new Patient();
        existing.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, 77);
        existing.setVariable("patientrecordid", "P1");
        existing.setVariable("famn", "OldName");

        Mockito.when(holdingDao.countPatientByPatientRecordID(Mockito.any(Patient.class))).thenReturn(1);
        Mockito.when(holdingDao.getPatientRecordIDVariableName()).thenReturn("patientrecordid");
        Mockito.when(holdingDao.getPatientByPatientRecordID("P1")).thenReturn(existing);

        BulkImportContext ctx = createContext(
                "patientrecordid,famn\nP1,NewName\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.UPDATE, false);
        bulkImportService.importFile(ctx);

        assertEquals(1, ctx.getProcessedLinesOK());
        Mockito.verify(holdingDao, Mockito.never()).editPatient(Mockito.any(), Mockito.anyBoolean());
        String report = Files.readString(ctx.getReportFilePath(), StandardCharsets.UTF_8);
        assertTrue(report.contains("1: TEST OK"));
    }

    @Test
    void overwriteReplacesFieldsIncludingEmptyValuesWhilePreservingInternalId() throws Exception {
        Patient existing = new Patient();
        existing.setVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME, 88);
        existing.setVariable("patientrecordid", "P2");
        existing.setVariable("famn", "OldName");
        existing.setVariable("sex", "1");
        existing.setVariable("extra", "keep-not");

        Mockito.when(holdingDao.countPatientByPatientRecordID(Mockito.any(Patient.class))).thenReturn(1);
        Mockito.when(holdingDao.getPatientRecordIDVariableName()).thenReturn("patientrecordid");
        Mockito.when(holdingDao.getPatientByPatientRecordID("P2")).thenReturn(existing);
        Mockito.when(holdingDao.editPatient(Mockito.any(Patient.class), Mockito.eq(false))).thenReturn(true);

        BulkImportContext ctx = createContext(
                "patientrecordid,famn,sex\nP2,NewName,\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.OVERWRITE, true);
        bulkImportService.importFile(ctx);

        assertEquals(1, ctx.getProcessedLinesOK());
        ArgumentCaptor<Patient> captor = ArgumentCaptor.forClass(Patient.class);
        Mockito.verify(holdingDao).editPatient(captor.capture(), Mockito.eq(false));
        Patient overwritten = captor.getValue();
        assertEquals(88, overwritten.getVariable(Globals.PATIENT_TABLE_RECORD_ID_VARIABLE_NAME));
        assertEquals("NewName", overwritten.getVariable("famn"));
        assertEquals("", overwritten.getVariable("sex"));
        assertNull(overwritten.getVariable("extra"));
    }

    @Test
    void updateSupportsTumourAndSourceRecords() throws Exception {
        Tumour existingTumour = new Tumour();
        existingTumour.setVariable(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME, 12);
        existingTumour.setVariable("tumourid", "T1");
        existingTumour.setVariable("extent", "LC");
        existingTumour.setVariable("age", "55");
        Mockito.when(holdingDao.countTumourByTumourID(Mockito.any(Tumour.class))).thenReturn(1);
        Mockito.when(holdingDao.getTumourIDVariableName()).thenReturn("tumourid");
        Mockito.when(holdingDao.getTumourByTumourID("T1")).thenReturn(existingTumour);
        Mockito.when(holdingDao.editTumour(Mockito.any(Tumour.class), Mockito.eq(false))).thenReturn(true);

        BulkImportContext tumourCtx = createContext(
                "tumourid,extent,age\nT1,RE,\n",
                BulkImportContext.DATA_TUMOUR, BulkImportBehaviour.UPDATE, true);
        bulkImportService.importFile(tumourCtx);
        assertEquals(1, tumourCtx.getProcessedLinesOK());
        assertEquals("RE", existingTumour.getVariable("extent"));
        assertEquals("55", existingTumour.getVariable("age"));

        Source existingSource = new Source();
        existingSource.setVariable(Globals.SOURCE_TABLE_RECORD_ID_VARIABLE_NAME, 34);
        existingSource.setVariable("sourcerecordid", "S1");
        existingSource.setVariable("source", "01");
        existingSource.setVariable("date", "20250101");
        Mockito.when(holdingDao.countSourceBySourceRecordID(Mockito.any(Source.class))).thenReturn(1);
        Mockito.when(holdingDao.getSourceRecordIDVariableName()).thenReturn("sourcerecordid");
        Mockito.when(holdingDao.getSourceBySourceID("S1")).thenReturn(existingSource);
        Mockito.when(holdingDao.editSource(Mockito.any(Source.class), Mockito.eq(false))).thenReturn(true);

        BulkImportContext sourceCtx = createContext(
                "sourcerecordid,source,date\nS1,02,\n",
                BulkImportContext.DATA_SOURCE, BulkImportBehaviour.UPDATE, true);
        bulkImportService.importFile(sourceCtx);
        assertEquals(1, sourceCtx.getProcessedLinesOK());
        assertEquals("02", existingSource.getVariable("source"));
        assertEquals("20250101", existingSource.getVariable("date"));
    }

    @Test
    void bulkImportBehaviourEnumExposesAllFourModes() {
        assertEquals(List.of(
                BulkImportBehaviour.CREATE_ONLY,
                BulkImportBehaviour.REJECT,
                BulkImportBehaviour.UPDATE,
                BulkImportBehaviour.OVERWRITE),
                List.of(BulkImportBehaviour.values()));
    }

    @Test
    void rejectsFileExceedingMaxRowsLimit() throws Exception {
        ReflectionTestUtils.setField(bulkImportService, "bulkImportMaxRows", 2);
        BulkImportContext ctx = createContext(
                "patientrecordid,famn\nP1,A\nP2,B\nP3,C\n",
                BulkImportContext.DATA_PATIENT, BulkImportBehaviour.CREATE_ONLY, true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> bulkImportService.importFile(ctx));
        assertTrue(ex.getMessage().contains("maximum allowed rows (2)"));
    }
}
