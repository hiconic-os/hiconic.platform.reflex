// SPDX-License-Identifier: Apache-2.0
package hiconic.rx.security.test;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import com.braintribe.model.user.*;
import hiconic.rx.security.processor.StaticUserService;
import hiconic.rx.security.processor.DelegatingUserService;
public class RoleDirectoryTest {
 private Role role(String name){var role=Role.T.create();role.setName(name);return role;}
 @Test public void staticCatalogIncludesUnassignedAndGroupRolesAndReturnsDetachedIdentities(){
  var source=new StaticUserService();var reader=role("reader");var group=Group.T.create();group.setName("ops");group.getRoles().add(role("operator"));var user=User.T.create();user.setName("alice");user.getRoles().add(reader);user.getGroups().add(group);source.setUsers(List.of(user));source.setDeclaredRoles(List.of(role("future"),role("reader")));source.setDeclaredGroups(List.of(group));var roles=source.listRoles();assertEquals(List.of("$group-ops","future","operator","reader"),roles.stream().map(Role::getName).toList());roles.get(3).setName("tampered");assertEquals("reader",reader.getName());assertTrue(source.listRoles().stream().anyMatch(value->"reader".equals(value.getName())));
 }
 @Test public void delegationUsesOnlyTheActiveProviderAndPreservesUnsupportedStatus(){
  var fallback=new StaticUserService();fallback.setDeclaredRoles(List.of(role("fallback")));var active=new StaticUserService(){@Override public String userServiceId(){return "active";}};active.setDeclaredRoles(List.of(role("live")));var directory=new DelegatingUserService();directory.registerUserService(fallback);directory.registerUserService(active);directory.setDelegateUserServiceId("active");assertEquals("live",directory.listRoles().get(0).getName());var unsupported=new StaticUserService(){@Override public String userServiceId(){return "unsupported";}@Override public List<Role> listRoles(){throw new UnsupportedOperationException();}};var other=new DelegatingUserService();other.registerUserService(unsupported);other.setDelegateUserServiceId("unsupported");try{other.listRoles();fail("No fake empty catalog");}catch(UnsupportedOperationException expected){}
 }
 @Test public void platformCatalogBridgeDoesNotGrantMembership(){var authorization=new hiconic.rx.security.processing.SecurityRoleAuthorization(Set.of("admin"));try{authorization.listRoles();fail("No provider must remain explicit");}catch(UnsupportedOperationException expected){}authorization.setRoleDirectory(()->List.of(role("listed-only")));assertEquals("listed-only",authorization.listRoles().get(0).getName());assertFalse(authorization.hasRole("listed-only"));}

}
