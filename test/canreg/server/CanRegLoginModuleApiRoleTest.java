package canreg.server;

import canreg.common.Globals;
import canreg.common.PasswordService;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.Properties;
import javax.security.auth.Subject;
import javax.security.auth.login.LoginException;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

/**
 * Unit tests verifying that API-only users cannot authenticate to the
 * CanReg5 desktop client through {@link CanRegLoginModule}.
 */
public class CanRegLoginModuleApiRoleTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File passwordsFile;
    private File levelsFile;

    @Before
    public void setUp() throws Exception {
        passwordsFile = tempFolder.newFile("passwords.properties");
        levelsFile = tempFolder.newFile("levels.properties");

        PasswordService ps = PasswordService.getInstance();
        Properties passwords = new Properties();
        passwords.setProperty("api_bot", ps.encrypt("secretApiPass", "SHA-256"));
        passwords.setProperty("reg_user", ps.encrypt("secretRegPass", "SHA-256"));
        passwords.setProperty("sup_user", ps.encrypt("secretSupPass", "SHA-256"));
        try (FileOutputStream out = new FileOutputStream(passwordsFile)) {
            passwords.storeToXML(out, "test passwords");
        }

        Properties levels = new Properties();
        levels.setProperty("api_bot", Globals.UserRightLevels.API.name());
        levels.setProperty("reg_user", Globals.UserRightLevels.REGISTRAR.name());
        levels.setProperty("sup_user", Globals.UserRightLevels.SUPERVISOR.name());
        try (FileOutputStream out = new FileOutputStream(levelsFile)) {
            levels.storeToXML(out, "test levels");
        }
    }

    private CanRegLoginModule createModule(Subject subject, String username, String password) {
        CanRegLoginModule module = new CanRegLoginModule(
                passwordsFile.getAbsolutePath(),
                levelsFile.getAbsolutePath()
        );
        module.initialize(
                subject,
                new RemoteCallbackHandler(username, password.toCharArray()),
                Collections.emptyMap(),
                Collections.emptyMap()
        );
        return module;
    }

    @Test
    public void testApiUserRejectedFromClientLogin() throws Exception {
        Subject subject = new Subject();
        CanRegLoginModule module = createModule(subject, "api_bot", "secretApiPass");

        try {
            module.login();
            fail("Expected LoginException when API-only user attempts client login");
        } catch (LoginException ex) {
            assertTrue(ex.getMessage().toLowerCase().contains("api"));
        }

        assertFalse("commit() must return false after rejected API login", module.commit());
        assertTrue("Subject principals must remain empty", subject.getPrincipals().isEmpty());
    }

    @Test
    public void testNonApiUsersCanAuthenticateAndCommit() throws Exception {
        Subject regSubject = new Subject();
        CanRegLoginModule regModule = createModule(regSubject, "reg_user", "secretRegPass");
        assertTrue(regModule.login());
        assertTrue(regModule.commit());
        RMILoginPrincipal regPrincipal = regSubject.getPrincipals(RMILoginPrincipal.class).iterator().next();
        assertEquals("reg_user", regPrincipal.getName());
        assertEquals(Globals.UserRightLevels.REGISTRAR, regPrincipal.getUserRightLevel());

        Subject supSubject = new Subject();
        CanRegLoginModule supModule = createModule(supSubject, "sup_user", "secretSupPass");
        assertTrue(supModule.login());
        assertTrue(supModule.commit());
        RMILoginPrincipal supPrincipal = supSubject.getPrincipals(RMILoginPrincipal.class).iterator().next();
        assertEquals("sup_user", supPrincipal.getName());
        assertEquals(Globals.UserRightLevels.SUPERVISOR, supPrincipal.getUserRightLevel());
    }

    @Test
    public void testInvalidPasswordRejected() throws Exception {
        Subject subject = new Subject();
        CanRegLoginModule module = createModule(subject, "reg_user", "wrongPassword");
        assertFalse(module.login());
        assertFalse(module.commit());
        assertTrue(subject.getPrincipals().isEmpty());
    }
}
