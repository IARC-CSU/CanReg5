package canreg.server.database;

import canreg.TestFixtures;
import canreg.common.Globals;
import canreg.common.database.AgeGroupStructure;
import canreg.common.database.Dictionary;
import canreg.common.database.DictionaryEntry;
import canreg.common.database.NameSexRecord;
import canreg.common.database.Patient;
import canreg.common.database.PopulationDataset;
import canreg.common.database.PopulationDatasetsEntry;
import canreg.common.database.Source;
import canreg.common.database.Tumour;
import canreg.common.database.User;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.w3c.dom.Document;
import static org.junit.Assert.*;

/**
 * Hermetic integration tests for {@link CanRegDAO} backed by an in-memory Apache Derby database.
 */
public class CanRegDAOTest {

    private static final AtomicInteger DB_COUNTER = new AtomicInteger(1);

    private String registryCode;
    private Document doc;
    private Connection setupConn;
    private InMemoryCanRegDAO dao;

    private static class InMemoryCanRegDAO extends CanRegDAO {
        InMemoryCanRegDAO(String registryCode, Document doc, Properties databaseProperties) {
            super(registryCode, doc, databaseProperties);
        }

        @Override
        public DataSource initDataSource(Properties databaseProperties) {
            // Keep dbDatasource null so CanRegDAO uses its embedded DbConnectionWrapper
            return null;
        }
    }

    @Before
    public void setUp() throws Exception {
        registryCode = "MEMDB_" + DB_COUNTER.getAndIncrement();
        doc = TestFixtures.loadTestSystemDocument();

        String createUrl = "jdbc:derby:memory:" + registryCode + ";create=true";
        setupConn = DriverManager.getConnection(createUrl);
        createAllTables(setupConn, doc);

        Properties props = new Properties();
        props.setProperty("derby.url", "jdbc:derby:memory:");
        dao = new InMemoryCanRegDAO(registryCode, doc, props);
        assertTrue("In-memory DAO should connect", dao.connect());
    }

    @After
    public void tearDown() {
        if (setupConn != null) {
            try {
                setupConn.close();
            } catch (SQLException ignored) {
            }
        }
        try {
            DriverManager.getConnection("jdbc:derby:memory:" + registryCode + ";drop=true");
        } catch (SQLException ignored) {
            // Derby throws SQLState 08006 on successful drop
        }
    }

    private void createAllTables(Connection conn, Document schemaDoc) throws SQLException {
        Statement stmt = conn.createStatement();
        try {
            stmt.execute(QueryGenerator.strCreateVariableTable(Globals.TUMOUR_TABLE_NAME, schemaDoc));
            stmt.execute(QueryGenerator.strCreateVariableTable(Globals.PATIENT_TABLE_NAME, schemaDoc));
            stmt.execute(QueryGenerator.strCreateVariableTable(Globals.SOURCE_TABLE_NAME, schemaDoc));
            stmt.execute(QueryGenerator.strCreateDictionaryTable(schemaDoc));
            stmt.execute(QueryGenerator.strCreateTablesOfDictionaries(schemaDoc));
            stmt.execute(QueryGenerator.strCreatePopulationDatasetTable());
            stmt.execute(QueryGenerator.strCreatePopulationDatasetsTable());
            stmt.execute(QueryGenerator.strCreateNameSexTable());
            stmt.execute(QueryGenerator.strCreateUsersTable());
            stmt.execute(QueryGenerator.strCreateSystemPropertiesTable());
        } finally {
            stmt.close();
        }
    }

    @Test
    public void testSystemPropertiesRoundTrip() {
        assertNull(dao.getSystemPropery("DATABASE_VERSION"));
        dao.setSystemPropery("DATABASE_VERSION", "5.00.44");
        assertEquals("5.00.44", dao.getSystemPropery("DATABASE_VERSION"));

        // Overwrite existing property
        dao.setSystemPropery("DATABASE_VERSION", "5.00.45");
        assertEquals("5.00.45", dao.getSystemPropery("DATABASE_VERSION"));
    }

    @Test
    public void testUsersCrud() {
        User user = new User();
        user.setUserName("alice");
        user.setPassword("secret123".toCharArray());
        user.setUserRightLevelIndex(1);
        user.setEmail("alice@example.org");
        user.setRealName("Alice Registrar");

        dao.saveUser(user);

        Map<String, User> users = dao.getUsers();
        assertTrue(users.containsKey("alice"));
        User fetched = dao.getUserByUsername("alice");
        assertNotNull(fetched);
        assertEquals("Alice Registrar", fetched.getRealName());
        assertEquals("alice@example.org", fetched.getEmail());

        // Update existing user
        fetched.setEmail("alice.updated@example.org");
        dao.saveUser(fetched);
        User updated = dao.getUserByUsername("alice");
        assertEquals("alice.updated@example.org", updated.getEmail());
    }

    @Test
    public void testDictionariesAndNameSexCrud() {
        Map<Integer, Dictionary> initialDicts = dao.getDictionary();
        assertNotNull(initialDicts);
        assertFalse(initialDicts.isEmpty());

        Integer firstDictId = initialDicts.keySet().iterator().next();
        DictionaryEntry entry = new DictionaryEntry(firstDictId, "01", "Test Entry One");
        int entryId = dao.saveDictionaryEntry(entry);
        assertTrue(entryId > 0);

        Map<Integer, Dictionary> reloaded = dao.getDictionary();
        assertTrue(reloaded.get(firstDictId).getDictionaryEntries().containsKey("01"));

        assertTrue(dao.deleteDictionaryEntries(firstDictId));
        assertTrue(dao.getDictionary().get(firstDictId).getDictionaryEntries().isEmpty());

        // NameSex table
        NameSexRecord nsr = new NameSexRecord();
        nsr.setName("MARIA");
        nsr.setSex(2);
        assertTrue(dao.saveNameSexRecord(nsr, true) > 0);
        Map<String, Integer> nameSexMap = dao.getNameSexTables();
        assertEquals(Integer.valueOf(2), nameSexMap.get("MARIA"));

        assertTrue(dao.clearNameSexTable());
        assertTrue(dao.getNameSexTables().isEmpty());
    }

    @Test
    public void testPopulationDatasetCrud() throws Exception {
        PopulationDataset pds = new PopulationDataset();
        pds.setPopulationDatasetName("Test Registry Pop 2020");
        pds.setFilter("");
        pds.setDate("20200701");
        pds.setSource("National Census");
        pds.setDescription("Unit test population");
        pds.setAgeGroupStructure(new AgeGroupStructure(5, 85));
        pds.setReferencePopulationBool(true);
        pds.addAgeGroup(new PopulationDatasetsEntry(0, 1, 5000));
        pds.addAgeGroup(new PopulationDatasetsEntry(0, 2, 4800));

        int pdsId = dao.saveNewPopulationDataset(pds);
        assertEquals(0, pdsId);

        Map<Integer, PopulationDataset> allPds = dao.getPopulationDatasets();
        assertTrue(allPds.containsKey(pdsId));
        assertEquals("Test Registry Pop 2020", allPds.get(pdsId).getPopulationDatasetName());
        assertEquals(5000, allPds.get(pdsId).getAgeGroupCount(1, 0));

        pds.setDescription("Updated description");
        assertEquals(pdsId, dao.updatePopulationDataset(pds));
        assertEquals("Updated description", dao.getPopulationDatasets().get(pdsId).getDescription());

        assertTrue(dao.deletePopulationDataSet(pdsId));
        assertFalse(dao.getPopulationDatasets().containsKey(pdsId));
    }

    @Test
    public void testPatientTumourSourceCrudAndLocking() throws Exception {
        Patient patient = new Patient();
        patient.setVariable("RegNo", "20200001");
        patient.setVariable("PatientRecordID", "2020000101");
        patient.setVariable("FirstN", "JOHN");
        patient.setVariable("FamN", "DOE");
        patient.setVariable("Sex", "1");
        patient.setVariable("BirthD", "19600101");

        int patDbId = dao.savePatient(patient);
        assertTrue("Saved patient DB ID should be positive", patDbId > 0);
        assertEquals(1, dao.countPatientByPatientID("20200001"));
        assertEquals(1, dao.countPatientByPatientRecordID("2020000101"));

        Patient fetchedByRecId = dao.getPatientByPatientRecordID("2020000101");
        assertNotNull(fetchedByRecId);
        assertEquals("JOHN", fetchedByRecId.getVariable("FIRSTN"));

        // Lock patient record via getRecord(..., lock=true)
        Patient lockedPat = (Patient) dao.getRecord(patDbId, Globals.PATIENT_TABLE_NAME, true);
        assertNotNull(lockedPat);

        try {
            dao.getRecord(patDbId, Globals.PATIENT_TABLE_NAME, true);
            fail("Expected RecordLockedException when locking an already locked patient record");
        } catch (RecordLockedException expected) {
            // expected
        }

        // Release lock and edit patient
        dao.releaseRecord(patDbId, Globals.PATIENT_TABLE_NAME);
        lockedPat.setVariable("FIRSTN", "JOHNNY");
        assertTrue(dao.editPatient(lockedPat, false));

        Patient afterEdit = (Patient) dao.getRecord(patDbId, Globals.PATIENT_TABLE_NAME, false);
        assertEquals("JOHNNY", afterEdit.getVariable("FIRSTN"));

        // Save Tumour with a Source record
        Tumour tumour = new Tumour();
        tumour.setVariable("PatientIDtumourtable", "20200001");
        tumour.setVariable("PatientRecordIDtumourtable", "2020000101");
        tumour.setVariable("TumourID", "202000010101");
        tumour.setVariable("IncDate", "20200515");
        tumour.setVariable("Top", "619");
        tumour.setVariable("Mor", "8140");
        tumour.setVariable("Beh", "3");

        Source source = new Source();
        source.setVariable("TumourIDsourcetable", "202000010101");
        source.setVariable("SourceRecordID", "20200001010101");
        Set<Source> sources = new LinkedHashSet<Source>();
        sources.add(source);
        tumour.setSources(sources);

        int tumDbId = dao.saveTumour(tumour);
        assertTrue("Saved tumour DB ID should be positive", tumDbId > 0);
        assertEquals(1, dao.countTumourByTumourID("202000010101"));
        assertEquals(1, dao.countSourceBySourceRecordID("20200001010101"));

        Tumour fetchedTumour = dao.getTumourByTumourID("202000010101");
        assertNotNull(fetchedTumour);
        assertEquals("619", fetchedTumour.getVariable("TOP"));
        assertNotNull(fetchedTumour.getSources());
        assertEquals(1, fetchedTumour.getSources().size());

        // Delete records
        assertTrue(dao.deleteTumourRecord(tumDbId));
        assertTrue(dao.deletePatientRecord(patDbId));
        assertEquals(0, dao.countPatientByPatientID("20200001"));
    }

    @Test
    public void testEditTumourWhenRecordIdIsNullOnRecordInstance() throws Exception {
        Patient patient = new Patient();
        patient.setVariable("RegNo", "20200002");
        patient.setVariable("PatientRecordID", "2020000201");
        int patDbId = dao.savePatient(patient);
        assertTrue(patDbId > 0);

        Tumour tumour = new Tumour();
        tumour.setVariable("PatientIDtumourtable", "20200002");
        tumour.setVariable("PatientRecordIDtumourtable", "2020000201");
        tumour.setVariable("TumourID", "202000020101");
        tumour.setVariable("Top", "619");
        tumour.setVariable("Mor", "8140");
        tumour.setVariable("Beh", "3");
        int tumDbId = dao.saveTumour(tumour);
        assertTrue(tumDbId > 0);

        // Simulate a tumour record where TRID is null (e.g. from holding DB or client deserialization)
        Tumour unkeyedTumour = new Tumour();
        unkeyedTumour.setVariable("TumourID", "202000020101");
        unkeyedTumour.setVariable("PatientIDtumourtable", "20200002");
        unkeyedTumour.setVariable("PatientRecordIDtumourtable", "2020000201");
        unkeyedTumour.setVariable("Top", "620"); // updated topography
        unkeyedTumour.setVariable("Mor", "8140");
        unkeyedTumour.setVariable("Beh", "3");
        assertNull(unkeyedTumour.getVariable(Globals.TUMOUR_TABLE_RECORD_ID_VARIABLE_NAME));

        Source source = new Source();
        source.setVariable("TumourIDsourcetable", "202000020101");
        source.setVariable("SourceRecordID", "20200002010101");
        Set<Source> sources = new LinkedHashSet<Source>();
        sources.add(source);
        unkeyedTumour.setSources(sources);

        // Should not throw NullPointerException on idInt unboxing
        boolean edited = dao.editTumour(unkeyedTumour, false);
        assertTrue("Editing tumour without internal TRID set should succeed via TumourID fallback", edited);

        Tumour fetched = dao.getTumourByTumourID("202000020101");
        assertNotNull(fetched);
        assertEquals("620", fetched.getVariable("TOP"));
        assertNotNull(fetched.getSources());
        assertEquals(1, fetched.getSources().size());
    }

    @Test
    public void testRetrieveRowsWithZeroFrom() throws Exception {
        Patient patient = new Patient();
        patient.setVariable("RegNo", "20200003");
        patient.setVariable("PatientRecordID", "2020000301");
        dao.savePatient(patient);

        canreg.common.DatabaseFilter filter = new canreg.common.DatabaseFilter();
        canreg.common.cachingtableapi.DistributedTableDescription desc = 
                dao.getDistributedTableDescriptionAndInitiateDatabaseQuery(filter, Globals.PATIENT_TABLE_NAME, dao.generateResultSetID());
        assertNotNull(desc);
        int rowCount = desc.getRowCount();
        assertTrue(rowCount > 0);

        // from == 0 should not throw SQL exception in Derby
        Object[][] rows = dao.retrieveRows(desc.getResultSetID(), 0, rowCount);
        assertNotNull(rows);
        assertEquals(rowCount, rows.length);

        // retrieve 0 rows (0 to 0) should safely return empty array
        Object[][] emptyRows = dao.retrieveRows(desc.getResultSetID(), 0, 0);
        assertNotNull(emptyRows);
        assertEquals(0, emptyRows.length);

        dao.releaseResultSet(desc.getResultSetID());
    }

    @Test
    public void testPreparedStatementCacheAndReuse() throws Exception {
        Connection conn = dao.getDbConnection();
        String testSql = "SELECT COUNT(*) FROM APP.PATIENT";

        java.sql.PreparedStatement stmt1 = dao.getCachedPreparedStatement(conn, testSql, false);
        assertNotNull(stmt1);
        assertFalse(stmt1.isClosed());

        java.sql.PreparedStatement stmt2 = dao.getCachedPreparedStatement(conn, testSql, false);
        assertSame("Cached prepared statement should be reused across calls", stmt1, stmt2);

        // Invalidation should close and remove statement
        dao.invalidatePreparedStatement(testSql, false);
        assertTrue("Invalidated statement should be closed", stmt1.isClosed());

        java.sql.PreparedStatement stmt3 = dao.getCachedPreparedStatement(conn, testSql, false);
        assertNotNull(stmt3);
        assertNotSame("Re-requesting invalidated statement should produce a new instance", stmt1, stmt3);
    }

    @Test
    public void testBatchSequentialGetNextPatientIDAndRollback() throws Exception {
        // First allocation queries DB or initializes year-based sequence
        String firstID = dao.getNextPatientID();
        assertNotNull(firstID);
        assertFalse(firstID.trim().isEmpty());

        // Subsequent allocations should increment sequentially in memory without DB scans
        String secondID = dao.getNextPatientID();
        assertNotNull(secondID);
        assertEquals(canreg.common.Tools.increment(firstID), secondID);

        String thirdID = dao.getNextPatientID();
        assertNotNull(thirdID);
        assertEquals(canreg.common.Tools.increment(secondID), thirdID);

        // On rollback, cached sequence must be invalidated
        dao.openTransaction();
        dao.rollbackTransaction();

        // Fresh fetch after rollback should query database
        String afterRollbackID = dao.getNextPatientID();
        assertNotNull(afterRollbackID);
    }

    @Test
    public void testFormatInitialPatientRecordID() {
        String patientID = "20260001";
        String initialRecordID = dao.formatInitialPatientRecordID(patientID);
        assertNotNull(initialRecordID);
        assertTrue(initialRecordID.startsWith(patientID));
        assertTrue(initialRecordID.endsWith("1"));
        assertEquals(10, initialRecordID.length());
    }

    @Test
    public void testBatchSavePatientAndTumourStatementReuse() throws Exception {
        dao.openTransaction();
        for (int i = 0; i < 5; i++) {
            Patient p = new Patient();
            p.setVariable("FirstN", "BATCH_FIRST_" + i);
            p.setVariable("FamN", "BATCH_FAM_" + i);
            p.setVariable("Sex", "1");
            int pid = dao.savePatient(p);
            assertTrue(pid > 0);

            Tumour t = new Tumour();
            t.setVariable("PatientRecordIDtumourtable", p.getVariable("PATIENTRECORDID"));
            t.setVariable("IncDate", "20260101");
            t.setVariable("Top", "C50");
            t.setVariable("Mor", "8000");
            t.setVariable("Beh", "3");
            int tid = dao.saveTumour(t);
            assertTrue(tid > 0);
        }
        dao.commitTransaction();
    }

    @Test
    public void testAdHocDatabaseIsolationFromMainDatabaseFolder() throws Exception {
        String originalMainFolder = Globals.CANREG_SERVER_DATABASE_FOLDER;
        String originalAdHocFolder = Globals.CANREG_SERVER_ADHOC_DATABASE_FOLDER;
        java.io.File tempRoot = java.nio.file.Files.createTempDirectory("canreg_adhoc_test").toFile();
        java.io.File mainDbDir = new java.io.File(tempRoot, "Database");
        java.io.File adHocDbDir = new java.io.File(tempRoot, "AdHocDatabase");
        CanRegDAO adHocDao = null;
        try {
            Globals.CANREG_SERVER_DATABASE_FOLDER = mainDbDir.getAbsolutePath();
            Globals.CANREG_SERVER_ADHOC_DATABASE_FOLDER = adHocDbDir.getAbsolutePath();

            String code = "TEST_ADHOC_ISO";
            adHocDao = new CanRegDAO(code, doc, false, true);
            assertTrue("Ad-Hoc DAO should connect", adHocDao.connect());

            java.io.File expectedAdHocLocation = new java.io.File(adHocDbDir, code);
            java.io.File unexpectedMainLocation = new java.io.File(mainDbDir, code);

            assertEquals(expectedAdHocLocation.getAbsolutePath(), new java.io.File(adHocDao.getDatabaseLocation()).getAbsolutePath());
            assertTrue("Ad-Hoc database must be created inside AdHocDatabase folder", expectedAdHocLocation.exists());
            assertFalse("Ad-Hoc database must not be created inside main Database folder", unexpectedMainLocation.exists());
            assertTrue("Ad-Hoc JDBC URL should reference AdHocDatabase folder",
                    adHocDao.getDatabaseUrl().contains("AdHocDatabase/" + code));
        } finally {
            if (adHocDao != null) {
                try {
                    adHocDao.disconnect();
                } catch (SQLException ignored) {
                }
            }
            Globals.CANREG_SERVER_DATABASE_FOLDER = originalMainFolder;
            Globals.CANREG_SERVER_ADHOC_DATABASE_FOLDER = originalAdHocFolder;
            canreg.common.Tools.deleteFolderRecursively(tempRoot);
        }
    }

    @Test
    public void testGetDatabaseStatsMaxSourcesPerTumour() throws Exception {
        assertEquals("Empty SOURCE table should report 0 max sources per tumour",
                0, dao.getDatabaseStats().getMaxNumberOfSourcesPerTumourRecord());

        Patient patient = new Patient();
        patient.setVariable("RegNo", "20200010");
        patient.setVariable("PatientRecordID", "2020001001");
        assertTrue(dao.savePatient(patient) > 0);

        Tumour t1 = new Tumour();
        t1.setVariable("PatientIDtumourtable", "20200010");
        t1.setVariable("PatientRecordIDtumourtable", "2020001001");
        t1.setVariable("TumourID", "202000100101");
        t1.setVariable("Top", "619");
        t1.setVariable("Mor", "8140");
        t1.setVariable("Beh", "3");
        Source s1 = new Source();
        s1.setVariable("TumourIDsourcetable", "202000100101");
        s1.setVariable("SourceRecordID", "20200010010101");
        Set<Source> sources1 = new LinkedHashSet<Source>();
        sources1.add(s1);
        t1.setSources(sources1);
        assertTrue(dao.saveTumour(t1) > 0);

        assertEquals(1, dao.getDatabaseStats().getMaxNumberOfSourcesPerTumourRecord());

        Tumour t2 = new Tumour();
        t2.setVariable("PatientIDtumourtable", "20200010");
        t2.setVariable("PatientRecordIDtumourtable", "2020001001");
        t2.setVariable("TumourID", "202000100102");
        t2.setVariable("Top", "509");
        t2.setVariable("Mor", "8500");
        t2.setVariable("Beh", "3");
        Set<Source> sources3 = new LinkedHashSet<Source>();
        for (int i = 1; i <= 3; i++) {
            Source s = new Source();
            s.setVariable("TumourIDsourcetable", "202000100102");
            s.setVariable("SourceRecordID", "2020001001020" + i);
            sources3.add(s);
        }
        t2.setSources(sources3);
        assertTrue(dao.saveTumour(t2) > 0);

        assertEquals("Max sources per tumour should match tumour with 3 sources",
                3, dao.getDatabaseStats().getMaxNumberOfSourcesPerTumourRecord());
    }

    @Test
    public void testScrollableResultSetSurvivesInterleavedQueriesAndRelease() throws Exception {
        for (int i = 1; i <= 15; i++) {
            String patRegNo = String.format("2025%04d", i);
            String patRecId = patRegNo + "01";
            String tumId = patRecId + "01";

            Patient p = new Patient();
            p.setVariable("RegNo", patRegNo);
            p.setVariable("PatientRecordID", patRecId);
            assertTrue(dao.savePatient(p) > 0);

            Tumour t = new Tumour();
            t.setVariable("PatientIDtumourtable", patRegNo);
            t.setVariable("PatientRecordIDtumourtable", patRecId);
            t.setVariable("TumourID", tumId);
            t.setVariable("Top", "619");
            t.setVariable("Mor", "8140");
            t.setVariable("Beh", "3");
            Set<Source> srcs = new LinkedHashSet<Source>();
            int numSrc = (i % 2) + 1;
            for (int sIdx = 1; sIdx <= numSrc; sIdx++) {
                Source s = new Source();
                s.setVariable("TumourIDsourcetable", tumId);
                s.setVariable("SourceRecordID", tumId + "0" + sIdx);
                srcs.add(s);
            }
            t.setSources(srcs);
            assertTrue(dao.saveTumour(t) > 0);
        }

        canreg.common.DatabaseFilter filter = new canreg.common.DatabaseFilter();
        String mainRsId = dao.generateResultSetID();
        canreg.common.cachingtableapi.DistributedTableDescription mainDesc =
                dao.getDistributedTableDescriptionAndInitiateDatabaseQuery(
                        filter, Globals.TUMOUR_AND_PATIENT_JOIN_TABLE_NAME, mainRsId);
        assertEquals(15, mainDesc.getRowCount());

        int tumIdCol = -1;
        String[] cols = mainDesc.getColumnNames();
        for (int c = 0; c < cols.length; c++) {
            if ("TUMOURID".equalsIgnoreCase(cols[c])) {
                tumIdCol = c;
                break;
            }
        }
        assertTrue(tumIdCol >= 0);

        int totalRead = 0;
        for (int offset = 0; offset < 15; offset += 3) {
            Object[][] chunk = dao.retrieveRows(mainRsId, offset, Math.min(offset + 3, 15));
            assertNotNull(chunk);
            totalRead += chunk.length;
            for (Object[] row : chunk) {
                String tid = row[tumIdCol].toString();
                Tumour fetched = dao.getTumourByTumourID(tid);
                assertNotNull(fetched);
                assertTrue(fetched.getSources().size() >= 1);

                String secId = dao.generateResultSetID();
                canreg.common.DatabaseFilter secFilter = new canreg.common.DatabaseFilter();
                secFilter.setFilterString("TUMOURIDSOURCETABLE = '" + tid + "'");
                canreg.common.cachingtableapi.DistributedTableDescription secDesc =
                        dao.getDistributedTableDescriptionAndInitiateDatabaseQuery(
                                secFilter, Globals.SOURCE_TABLE_NAME, secId);
                Object[][] secRows = dao.retrieveRows(secId, 0, secDesc.getRowCount());
                assertEquals(fetched.getSources().size(), secRows.length);
                dao.releaseResultSet(secId);
            }
        }
        assertEquals(15, totalRead);
        dao.releaseResultSet(mainRsId);
    }
}