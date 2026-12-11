package hiconic.rx.security.model.test;

import com.braintribe.model.generic.reflection.EntityType;
import com.braintribe.model.generic.reflection.EntityTypes;
import com.braintribe.model.service.api.AuthorizableRequest;

public interface RunOptionallySecured extends AuthorizableRequest, SecurityTestRequest {
	EntityType<RunOptionallySecured> T = EntityTypes.T(RunOptionallySecured.class);
}
