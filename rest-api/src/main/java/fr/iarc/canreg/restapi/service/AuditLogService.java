package fr.iarc.canreg.restapi.service;

import canreg.common.database.AuditLogEntry;
import canreg.server.database.CanRegDAO;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Records REST API operations in CanReg5's append-only {@code APP.AUDIT_LOG} table.
 * Failures are logged at ERROR level and counted so monitoring can detect audit outages
 * without aborting clinical writes.
 */
@Service
public class AuditLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditLogService.class);

    @Autowired
    private CanRegDAO canRegDAO;

    private final AtomicLong failedAuditCount = new AtomicLong(0);

    public long getFailedAuditCount() {
        return failedAuditCount.get();
    }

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
            long failures = failedAuditCount.incrementAndGet();
            LOGGER.error("Failed to record AUDIT_LOG entry ({} on {}, totalFailures={}): {}",
                    eventType, targetTable, failures, ex.getMessage());
        }
    }
}
