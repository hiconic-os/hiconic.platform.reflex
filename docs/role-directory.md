# Active-provider role directory

`UserService.listRoles()` returns detached role identity projections (ID/name), including known
synthetic group role names. Static configuration includes declared, unassigned roles and groups
as well as roles assigned to users. The access-backed provider queries only ID/name projections;
no user, credential or group-member graphs are loaded or exposed.

`RoleAuthorization.listRoles()` is the optional platform-auth facade. The security module forwards
it lazily to the active UserService. Older/custom providers and a platform without a security module
report UnsupportedOperation explicitly. Listing roles does not grant role membership, create roles,
or replace authorization checks; a remote catalog endpoint must authorize its caller separately.

Both additions are default methods so existing providers remain source/binary compatible. The
optional facade avoids forcing the security module into applications that run without security.
Administrators can use a catalog for validation while applications that support deliberate manual
bindings can keep that fallback explicit instead of treating an unavailable catalog as authoritative.
