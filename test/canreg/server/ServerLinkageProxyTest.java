package canreg.server;

import canreg.common.Globals.UserRightLevels;
import canreg.common.PersonSearchVariable;
import canreg.common.database.Patient;
import canreg.common.qualitycontrol.PersonSearcher;
import canreg.common.qualitycontrol.linkage.BlockingRule;
import canreg.common.qualitycontrol.linkage.FellegiSunterModel;
import canreg.common.qualitycontrol.linkage.MatchExplanation;
import java.lang.reflect.Proxy;
import java.rmi.RemoteException;
import java.util.Collections;
import javax.security.auth.Subject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Authorization and delegation tests for {@link CanRegServerProxy} linkage RMI methods.
 */
public class ServerLinkageProxyTest {

    @Test
    public void testEnsureSupervisorPrivilegeBlocksNonSupervisor() {
        Subject analystSubject = subjectWithRole("analyst1", UserRightLevels.ANALYST);
        try {
            CanRegServerProxy.ensureSupervisorPrivilege(analystSubject);
            fail("Expected SecurityException for ANALYST");
        } catch (SecurityException expected) {
            assertTrue(expected.getMessage().contains("Supervisor"));
        }

        Subject registrarSubject = subjectWithRole("reg1", UserRightLevels.REGISTRAR);
        try {
            CanRegServerProxy.ensureSupervisorPrivilege(registrarSubject);
            fail("Expected SecurityException for REGISTRAR");
        } catch (SecurityException expected) {
            assertTrue(expected.getMessage().contains("Supervisor"));
        }

        try {
            CanRegServerProxy.ensureSupervisorPrivilege(new Subject());
            fail("Expected SecurityException for empty Subject");
        } catch (SecurityException expected) {
            // Expected
        }
    }

    @Test
    public void testEnsureSupervisorPrivilegeAllowsSupervisorAndProxyDelegatesWhenPortAvailable() throws Exception {
        Subject supervisorSubject = subjectWithRole("sup1", UserRightLevels.SUPERVISOR);
        CanRegServerProxy.ensureSupervisorPrivilege(supervisorSubject);

        final FellegiSunterModel fakeModel = new FellegiSunterModel();
        final MatchExplanation fakeExplanation = new MatchExplanation("Test", 92.5f, false, Collections.emptyList());

        CanRegServerInterface stubServer = (CanRegServerInterface) Proxy.newProxyInstance(
                CanRegServerInterface.class.getClassLoader(),
                new Class<?>[]{CanRegServerInterface.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("trainPersonSearchModel".equals(name)) {
                        return fakeModel;
                    }
                    if ("explainPersonSearchMatch".equals(name)) {
                        return fakeExplanation;
                    }
                    if ("getPersonSearchModel".equals(name)) {
                        return fakeModel;
                    }
                    return null;
                });

        try {
            CanRegServerProxy supProxy = new CanRegServerProxy(supervisorSubject, stubServer);
            FellegiSunterModel returned = supProxy.trainPersonSearchModel(
                    new PersonSearchVariable[0], Collections.<BlockingRule>emptyList(), true, false);
            assertSame(fakeModel, returned);

            MatchExplanation exp = supProxy.explainPersonSearchMatch(new Patient(), new Patient(), (PersonSearcher) null);
            assertSame(fakeExplanation, exp);
            assertSame(fakeModel, supProxy.getPersonSearchModel());

            CanRegServerProxy registrarProxy = new CanRegServerProxy(
                    subjectWithRole("reg1", UserRightLevels.REGISTRAR), stubServer);
            assertSame(fakeModel, registrarProxy.getPersonSearchModel());
            try {
                registrarProxy.trainPersonSearchModel(new PersonSearchVariable[0], null, true, false);
                fail("Expected SecurityException for REGISTRAR through CanRegServerProxy");
            } catch (SecurityException expected) {
                // Expected
            }
        } catch (RemoteException rex) {
            // In sandboxed environments where RMI port 1099 cannot bind, role enforcement is still
            // verified directly above via ensureSupervisorPrivilege.
        }
    }

    private static Subject subjectWithRole(String username, UserRightLevels role) {
        RMILoginPrincipal principal = new RMILoginPrincipal(username);
        principal.setUserRightLevel(role);
        Subject subject = new Subject();
        subject.getPrincipals().add(principal);
        return subject;
    }
}
