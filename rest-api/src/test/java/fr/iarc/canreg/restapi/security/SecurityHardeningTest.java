package fr.iarc.canreg.restapi.security;

import canreg.common.Globals;
import canreg.common.database.User;
import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.security.filter.RateLimitingFilter;
import fr.iarc.canreg.restapi.security.service.CanregDbDetailService;
import fr.iarc.canreg.restapi.security.user.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class SecurityHardeningTest {

    @Test
    void userPrincipalMapsRoleAuthority() {
        User apiUser = new User();
        apiUser.setUserName("bot");
        apiUser.setUserRightLevel(Globals.UserRightLevels.API);
        UserPrincipal apiPrincipal = new UserPrincipal(apiUser);
        assertTrue(apiPrincipal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_API".equals(a.getAuthority())));

        User supervisor = new User();
        supervisor.setUserName("admin");
        supervisor.setUserRightLevel(Globals.UserRightLevels.SUPERVISOR);
        UserPrincipal supPrincipal = new UserPrincipal(supervisor);
        assertTrue(supPrincipal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPERVISOR".equals(a.getAuthority())));
    }

    @Test
    void detailServiceSupportsCommaSeparatedRoles() {
        CanRegDAO dao = Mockito.mock(CanRegDAO.class);
        CanregDbDetailService service = new CanregDbDetailService();
        ReflectionTestUtils.setField(service, "canRegDAO", dao);
        ReflectionTestUtils.setField(service, "role", "API, SUPERVISOR");

        User apiUser = new User();
        apiUser.setUserName("api_bot");
        apiUser.setUserRightLevel(Globals.UserRightLevels.API);
        Mockito.when(dao.getUserByUsername("api_bot")).thenReturn(apiUser);

        User supUser = new User();
        supUser.setUserName("sup");
        supUser.setUserRightLevel(Globals.UserRightLevels.SUPERVISOR);
        Mockito.when(dao.getUserByUsername("sup")).thenReturn(supUser);

        User regUser = new User();
        regUser.setUserName("reg");
        regUser.setUserRightLevel(Globals.UserRightLevels.REGISTRAR);
        Mockito.when(dao.getUserByUsername("reg")).thenReturn(regUser);

        UserDetails d1 = service.loadUserByUsername("api_bot");
        assertEquals("api_bot", d1.getUsername());
        UserDetails d2 = service.loadUserByUsername("sup");
        assertEquals("sup", d2.getUsername());
        assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername("reg"));
    }

    @Test
    void rateLimitingFilterBlocksAfterLimitExceeded() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(2);

        MockHttpServletRequest req1 = new MockHttpServletRequest("GET", "/api/populations");
        req1.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(req1, res1, new MockFilterChain());
        assertEquals(200, res1.getStatus());

        MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/api/populations");
        req2.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(req2, res2, new MockFilterChain());
        assertEquals(200, res2.getStatus());

        MockHttpServletRequest req3 = new MockHttpServletRequest("GET", "/api/populations");
        req3.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse res3 = new MockHttpServletResponse();
        filter.doFilter(req3, res3, new MockFilterChain());
        assertEquals(429, res3.getStatus());
        assertEquals("60", res3.getHeader("Retry-After"));
    }

    @Test
    void customPasswordEncoderAcceptsSha256AndRejectsSha1AndPlaintextEncode() throws Exception {
        var encoder = new fr.iarc.canreg.restapi.security.password.CustomPasswordEncoder();
        String encoded = encoder.encode("SecretPass123!");
        assertNotEquals("SecretPass123!", encoded);
        assertTrue(encoder.matches("SecretPass123!", encoded));
        assertFalse(encoder.matches("WrongPass", encoded));

        String legacySha1 = canreg.common.PasswordService.getInstance().encrypt("SecretPass123!", "SHA");
        assertFalse(encoder.matches("SecretPass123!", legacySha1));
    }

    @Test
    void apiExceptionHandlerSanitizesServerException() {
        var handler = new fr.iarc.canreg.restapi.controller.ApiExceptionHandler();
        var response = handler.handleServerException(
                new fr.iarc.canreg.restapi.exception.ServerException("Derby table APP.USERS internal error"));

        assertEquals(500, response.getStatusCode().value());
        String msg = String.valueOf(response.getBody().get("message"));
        assertTrue(msg.contains("ref: "));
        assertFalse(msg.contains("APP.USERS"));
    }

    @Test
    void securityAuditEventListenerRecordsAuthFailureWithSanitizedUsername() {
        var auditLogService = Mockito.mock(fr.iarc.canreg.restapi.service.AuditLogService.class);
        var listener = new fr.iarc.canreg.restapi.security.listener.SecurityAuditEventListener();
        ReflectionTestUtils.setField(listener, "auditLogService", auditLogService);

        var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "bad\r\nuser", "super-secret-password");
        var event = new org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent(
                auth, new org.springframework.security.authentication.BadCredentialsException("bad"));

        listener.onAuthenticationFailure(event);

        Mockito.verify(auditLogService).recordApiEvent(
                "bad  user",
                "API_AUTH_FAILURE",
                "USERS",
                0,
                "reason=BadCredentialsException");
    }
}
