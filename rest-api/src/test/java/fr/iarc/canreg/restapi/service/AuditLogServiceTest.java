package fr.iarc.canreg.restapi.service;

import canreg.common.database.AuditLogEntry;
import canreg.server.database.CanRegDAO;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuditLogServiceTest {

    @Mock
    private CanRegDAO canRegDAO;

    @InjectMocks
    private AuditLogService auditLogService;

    @Test
    void recordApiEventPersistsAuditEntry() throws Exception {
        auditLogService.recordApiEvent("api_bot", "API_CREATE_PATIENT", "PATIENT", 1, "recordId=42");

        ArgumentCaptor<AuditLogEntry> captor = ArgumentCaptor.forClass(AuditLogEntry.class);
        verify(canRegDAO).appendAuditLog(captor.capture());

        AuditLogEntry saved = captor.getValue();
        assertEquals("api_bot", saved.username());
        assertEquals("API", saved.userRightLevel());
        assertEquals("API_CREATE_PATIENT", saved.eventType());
        assertEquals("PATIENT", saved.targetTable());
        assertEquals(1, saved.recordCount());
        assertEquals("recordId=42", saved.details());
        assertNotNull(saved.eventTime());
        assertFalse(saved.pseudonymized());
        assertEquals(0L, auditLogService.getFailedAuditCount());
    }

    @Test
    void recordApiEventSwallowsSqlExceptionAndIncrementsFailureCounter() throws Exception {
        doThrow(new SQLException("disk full")).when(canRegDAO).appendAuditLog(any(AuditLogEntry.class));
        assertDoesNotThrow(() ->
                auditLogService.recordApiEvent("api_bot", "API_CREATE_TUMOUR", "TUMOUR", 1, "recordId=7"));
        assertEquals(1L, auditLogService.getFailedAuditCount());
    }
}
