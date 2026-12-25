// SPDX-License-Identifier: Apache-2.0
package hiconic.rx.auth.access.test;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
import com.braintribe.model.processing.query.fluent.SelectQueryBuilder;
import com.braintribe.model.record.ListRecord;
import com.braintribe.model.user.Group;
import com.braintribe.model.user.Role;
import hiconic.rx.access.module.api.AccessContract;
import hiconic.rx.auth.access.processing.AccessBasedUserService;
import hiconic.rx.test.common.AbstractRxTest;

public class AccessRoleDirectoryTest extends AbstractRxTest {
    @Test public void hibernateRoleDirectoryUsesDetachedProjectionRecords() { verify("auth"); }
    @Test public void smoodRoleDirectoryUsesDetachedProjectionRecords() { verify("smood-auth"); }
    private void verify(String accessId) {
        var sessions = resolveExportContract(AccessContract.class).systemSessionFactory();
        var session = sessions.newSession(accessId);
        String suffix = UUID.randomUUID().toString();
        String roleName = "reader-" + suffix, groupName = "ops-" + suffix;
        var role = session.create(Role.T); role.setName(roleName);
        var group = session.create(Group.T); group.setName(groupName); group.getRoles().add(role);
        session.commit();
        Object roleId = role.getId(), groupId = group.getId();
        var rows = sessions.newSession(accessId).queryDetached().select(new SelectQueryBuilder()
                .from(Role.T, "r").select("r", "id").select("r", "name").done()).list();
        assertFalse(rows.isEmpty());
        assertTrue("Multi-column access projections return modeled records", rows.get(0) instanceof ListRecord);
        var service = new AccessBasedUserService();
        service.setAuthAccessId(accessId); service.setSystemSessionFactory(sessions);
        var catalog = service.listRoles();
        if ("auth".equals(accessId))
            assertTrue("The platform facade must use the active persisted directory", platformContract.auth().roleAuthorization()
                    .listRoles().stream().anyMatch(r -> roleName.equals(r.getName())));
        var foundRole = catalog.stream().filter(r -> roleName.equals(r.getName())).findFirst().orElseThrow();
        var foundGroup = catalog.stream().filter(r -> ("$group-" + groupName).equals(r.getName())).findFirst().orElseThrow();
        assertEquals(String.valueOf(roleId), foundRole.getId());
        assertEquals("group:" + groupId, foundGroup.getId());
        assertTrue("Directory projections must not retain persistence sessions", foundRole.session() == null);
        foundRole.setName("changed locally");
        assertEquals(roleName, sessions.newSession(accessId).query().entity(Role.T, roleId).require().getName());
        assertTrue(service.listRoles().stream().anyMatch(r -> roleName.equals(r.getName())));
    }
}
