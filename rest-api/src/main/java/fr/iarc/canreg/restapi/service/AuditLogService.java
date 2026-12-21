package fr.iarc.canreg.restapi.service;

import canreg.common.database.AuditLogEntry;
import canreg.server.database.CanRegDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Records REST API operations in CanReg5's append-only {@code APP.AUDIT_LOG} table.
 * Failures are logged as warnings so transient audit issues do not abort clinical writes.
 */
@Service
public class AuditLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditLogService.class);

    @Autowired
    private CanRegDAO canRegDAO;

    public void recordApiEvent(
            String username,
            String eventType,
            String targetTable,
            int recordCount,
            String details) {
        try {
            AuditLogEntry entry = AuditLogEntry.of(
                    username != null ? username : "unknown",
                    "API",
                    eventType,
                    targetTable,
                    recordCount,
                    details
            );
            canRegDAO.appendAuditLog(entry);
        } catch (Exception ex) {
            LOGGER.warn("Failed to record AUDIT_LOG entry ({} on {}): {}", eventType, targetTable, ex.getMessage());
        }
    }
}
