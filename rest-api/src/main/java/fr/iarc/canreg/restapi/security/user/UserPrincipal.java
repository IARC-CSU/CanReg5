package fr.iarc.canreg.restapi.security.user;

import canreg.common.database.User;
import java.util.Collection;
import java.util.Collections;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Bean user for Spring Security.
 */
public class UserPrincipal implements UserDetails {

    /**
     * The CanReg user that was read in the database.
     */
    private final User user;

    public UserPrincipal(User user) {
        this.user = user;
    }

    @Override
    public String getUsername() {
        return user.getUserName();
    }

    @Override
    public String getPassword() {
        return String.valueOf(user.getPassword());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        if (user.getUserRightLevel() == null) {
            return Collections.emptyList();
        }
        return Collections.<GrantedAuthority>singletonList(
                new SimpleGrantedAuthority("ROLE_" + user.getUserRightLevel().name()));
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

}