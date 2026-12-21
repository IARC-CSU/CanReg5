package fr.iarc.canreg.restapi.security.listener;

import fr.iarc.canreg.restapi.service.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.stereotype.Component;

/**
 * Records failed authentication attempts in CanReg5's append-only {@code APP.AUDIT_LOG} table
 * without logging credentials.
 */
@Component
public class SecurityAuditEventListener {

    private static final int MAX_USERNAME_LENGTH = 100;

    @Autowired(required = false)
    private AuditLogService auditLogService;

    @EventListener
    public void onAuthenticationFailure(AbstractAuthenticationFailureEvent event) {
        if (auditLogService == null || event == null) {
            return;
        }
        String rawPrincipal = null;
        if (event.getAuthentication() != null && event.getAuthentication().getPrincipal() != null) {
            rawPrincipal = String.valueOf(event.getAuthentication().getPrincipal());
        }
        String safeUsername = sanitizeUsername(rawPrincipal);
        String reason = event.getException() != null
                ? event.getException().getClass().getSimpleName()
                : "UnknownFailure";
        auditLogService.recordApiEvent(safeUsername, "API_AUTH_FAILURE", "USERS", 0, "reason=" + reason);
    }

    private String sanitizeUsername(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        String cleaned = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (cleaned.isEmpty()) {
            return "unknown";
        }
        return cleaned.length() > MAX_USERNAME_LENGTH
                ? cleaned.substring(0, MAX_USERNAME_LENGTH)
                : cleaned;
    }
}
