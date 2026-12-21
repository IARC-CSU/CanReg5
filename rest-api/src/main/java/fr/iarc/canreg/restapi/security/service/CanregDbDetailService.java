package fr.iarc.canreg.restapi.security.service;

import canreg.common.database.User;
import canreg.server.database.CanRegDAO;
import fr.iarc.canreg.restapi.security.user.UserPrincipal;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Custom UserDetailsService: read the user in Canreg database.
 */
@Service
public class CanregDbDetailService implements UserDetailsService {

    @Autowired
    private CanRegDAO canRegDAO;

    /**
     * Role(s) required to connect to CanReg API (comma-separated, e.g. {@code API} or {@code API,SUPERVISOR}).
     */
    @Value("${role:API}")
    private String role;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = canRegDAO.getUserByUsername(username);
        if (user != null && user.getUserRightLevel() != null) {
            Set<String> allowedRoles = Arrays.stream(role.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toSet());
            if (allowedRoles.contains(user.getUserRightLevel().name())) {
                return new UserPrincipal(user);
            }
        }
        throw new UsernameNotFoundException("User not found");
    }
}
