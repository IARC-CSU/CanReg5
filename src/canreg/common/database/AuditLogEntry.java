package canreg.common.database;

import java.io.Serializable;
import java.time.Instant;

/**
 * Immutable entry stored in the append-only {@code APP.AUDIT_LOG} table
 * for traceability of data modifications, exports, and API operations.
 */
public record AuditLogEntry(
        long logId,
        Instant eventTime,
        String username,
        String userRightLevel,
        String eventType,
        String targetTable,
        int recordCount,
        String exportFormat,
        boolean pseudonymized,
        String dataPermitRef,
        String details,
        String checksumSha256
) implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a new unsaved audit log entry stamped with the current UTC instant.
     */
    public static AuditLogEntry of(
            String username,
            String userRightLevel,
            String eventType,
            String targetTable,
            int recordCount,
            String details) {
        return new AuditLogEntry(
                0L,
                Instant.now(),
                username,
                userRightLevel,
                eventType,
                targetTable,
                recordCount,
                null,
                false,
                null,
                details,
                null
        );
    }
}
