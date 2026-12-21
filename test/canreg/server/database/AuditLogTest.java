package canreg.server.database;

import canreg.TestFixtures;
import canreg.common.Globals;
import canreg.common.database.AuditLogEntry;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.w3c.dom.Document;

import static org.junit.Assert.*;

/**
 * Integration tests for append-only {@code APP.AUDIT_LOG} persistence and lazy migration
 * in {@link CanRegDAO}.
 */
public class AuditLogTest {

    private static final AtomicInteger DB_COUNTER = new AtomicInteger(1);

    private String registryCode;
    private Connection setupConn;
    private CanRegDAO dao;

    private static class InMemoryCanRegDAO extends CanRegDAO {
        InMemoryCanRegDAO(String registryCode, Document doc, Properties databaseProperties) {
            super(registryCode, doc, databaseProperties);
        }

        @Override
        public DataSource initDataSource(Properties databaseProperties) {
            return null;
        }
    }

    @Before
    public void setUp() throws Exception {
        registryCode = "AUDITDB_" + DB_COUNTER.getAndIncrement();
        Document doc = TestFixtures.loadTestSystemDocument();
        setupConn = DriverManager.getConnection("jdbc:derby:memory:" + registryCode + ";create=true");
        try (Statement st = setupConn.createStatement()) {
            st.execute(QueryGenerator.strCreateAuditLogTable());
        }
        Properties props = new Properties();
        props.setProperty("derby.url", "jdbc:derby:memory:");
        dao = new InMemoryCanRegDAO(registryCode, doc, props);
        dao.connect();
    }

    @After
    public void tearDown() throws Exception {
        if (dao != null) {
            try {
                dao.disconnect();
            } catch (Exception ignored) {
            }
        }
        if (setupConn != null && !setupConn.isClosed()) {
            setupConn.close();
        }
        try {
            DriverManager.getConnection("jdbc:derby:memory:" + registryCode + ";drop=true");
        } catch (SQLException ignored) {
            // Expected on Derby in-memory drop (SQLState 08006)
        }
    }

    @Test
    public void testAppendAndRetrieveAuditLogsDescendingWithLimit() throws Exception {
        long id1 = dao.appendAuditLog(AuditLogEntry.of(
                "api_bot", "API", "API_CREATE_PATIENT", Globals.PATIENT_TABLE_NAME, 1, "patientRecordId=P1"));

        Instant exportTime = Instant.parse("2026-12-21T15:00:00Z");
        long id2 = dao.appendAuditLog(new AuditLogEntry(
                0L,
                exportTime,
                "supervisor",
                "SUPERVISOR",
                "EXPORT_OMOP",
                Globals.TUMOUR_TABLE_NAME,
                42,
                "OMOP-CDM-v5.4",
                true,
                "PERMIT-2026-009",
                "year>=2020",
                "abc123def456"
        ));

        assertTrue(id1 > 0);
        assertTrue(id2 > id1);

        List<AuditLogEntry> all = dao.getAuditLogs(0);
        assertEquals(2, all.size());

        // Newest-first ordering
        AuditLogEntry first = all.get(0);
        assertEquals(id2, first.logId());
        assertEquals("supervisor", first.username());
        assertEquals("SUPERVISOR", first.userRightLevel());
        assertEquals("EXPORT_OMOP", first.eventType());
        assertEquals(Globals.TUMOUR_TABLE_NAME, first.targetTable());
        assertEquals(42, first.recordCount());
        assertEquals("OMOP-CDM-v5.4", first.exportFormat());
        assertTrue(first.pseudonymized());
        assertEquals("PERMIT-2026-009", first.dataPermitRef());
        assertEquals("year>=2020", first.details());
        assertEquals("abc123def456", first.checksumSha256());

        AuditLogEntry second = all.get(1);
        assertEquals(id1, second.logId());
        assertEquals("api_bot", second.username());
        assertEquals("API", second.userRightLevel());
        assertEquals("API_CREATE_PATIENT", second.eventType());
        assertFalse(second.pseudonymized());

        List<AuditLogEntry> limited = dao.getAuditLogs(1);
        assertEquals(1, limited.size());
        assertEquals(id2, limited.get(0).logId());
    }

    @Test
    public void testLazyMigrationWhenAuditLogTableMissing() throws Exception {
        try (Statement st = setupConn.createStatement()) {
            st.execute("DROP TABLE " + Globals.SCHEMA_NAME + "." + Globals.AUDIT_LOG_TABLE_NAME);
        }

        long id = dao.appendAuditLog(AuditLogEntry.of(
                "api_bot", "API", "API_CREATE_TUMOUR", Globals.TUMOUR_TABLE_NAME, 1, "auto-migrated"));
        assertTrue(id > 0);

        List<AuditLogEntry> logs = dao.getAuditLogs(10);
        assertEquals(1, logs.size());
        assertEquals("auto-migrated", logs.get(0).details());
    }

    @Test
    public void testLongDetailsTruncatedSafely() throws Exception {
        String longDetails = "x".repeat(1500);
        long id = dao.appendAuditLog(AuditLogEntry.of(
                "api_bot", "API", "BULK_IMPORT", Globals.SOURCE_TABLE_NAME, 100, longDetails));
        assertTrue(id > 0);

        List<AuditLogEntry> logs = dao.getAuditLogs(1);
        assertEquals(1024, logs.get(0).details().length());
    }
}
