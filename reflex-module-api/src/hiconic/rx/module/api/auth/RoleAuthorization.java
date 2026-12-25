package hiconic.rx.module.api.auth;

import java.util.Collection;
import java.util.Set;

public interface RoleAuthorization {
    /** Administrative identity catalog, not an access decision. Callers must authorize exposure.
     * Unsupported/disabled security providers fail explicitly rather than claiming an empty catalog. */
    default java.util.List<com.braintribe.model.user.Role> listRoles(){throw new UnsupportedOperationException("Role directory unavailable");}

	boolean securityActive();

	boolean hasRole(String role);
	boolean hasAnyRole(Collection<String> roles);
	boolean hasAllRoles(Collection<String> roles);

	Set<String> adminRoles();
}
