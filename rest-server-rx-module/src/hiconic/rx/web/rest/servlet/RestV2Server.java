// ============================================================================
// Copyright BRAINTRIBE TECHNOLOGY GMBH, Austria, 2002-2022
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
// ============================================================================
package hiconic.rx.web.rest.servlet;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.braintribe.cfg.Required;
import com.braintribe.gm.model.reason.Maybe;
import com.braintribe.gm.model.reason.Reasons;
import com.braintribe.gm.model.reason.essential.NotFound;
import com.braintribe.gm.model.reason.essential.UnsupportedOperation;
import com.braintribe.logging.Logger;
import com.braintribe.model.generic.GenericEntity;
import com.braintribe.model.generic.reflection.EntityType;
import com.braintribe.model.generic.reflection.EnumType;
import com.braintribe.model.generic.reflection.Property;
import com.braintribe.model.generic.reflection.ScalarType;
import com.braintribe.model.processing.meta.cmd.CmdResolver;

import dev.hiconic.servlet.decoder.api.HttpExceptions;
import dev.hiconic.servlet.decoder.api.UrlPathCodec;
import dev.hiconic.servlet.decoder.impl.HttpRequestEntityDecoderUtils;
import hiconic.rx.access.module.api.AccessDomain;
import hiconic.rx.access.module.api.AccessDomains;
import hiconic.rx.module.api.service.ConfiguredModel;
import hiconic.rx.web.rest.servlet.handlers.PathErrorHandler;
import hiconic.rx.web.rest.servlet.handlers.RestV2Handler;
import hiconic.rx.web.rest.servlet.handlers.RestV2RootHandler;
import hiconic.rx.webapi.endpoints.v2.DdraUrlPathParameters;
import hiconic.rx.webapi.endpoints.v2.RestV2Endpoint;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class RestV2Server extends AbstractDdraRestServlet<RestV2EndpointContext<RestV2Endpoint>> {

	private static final long serialVersionUID = 1L;

	private static final Logger logger = Logger.getLogger(RestV2Server.class);

	private static final String PROPERTIES_BASE_PATH = "properties";
	private static final String ENTITIES_BASE_PATH = "entities";
	private static final String SWAGGER_BASE_PATH = "swaggerentities";
	private static final String EXPORT_SWAGGER_BASE_PATH = "exportswaggerentities";
	private static final String SWAGGER_PROPERTIES_BASE_PATH = "swaggerproperties";
	private static final String EXPORT_SWAGGER_PROPERTIES_BASE_PATH = "exportswaggerproperties";

	public static final UrlPathCodec<GenericEntity> ENTITIES_URL_CODEC = UrlPathCodec.create() //
			.constantSegment(ENTITIES_BASE_PATH) //
			.mappedSegment("accessId") //
			.mappedSegment("typeSignature") //
			.mappedSegment("entityIdStringValue") //
			.mappedSegment("entityPartition");

	public static final UrlPathCodec<GenericEntity> PROPERTIES_URL_CODEC = UrlPathCodec.create() //
			.constantSegment(PROPERTIES_BASE_PATH) //
			.mappedSegment("accessId") //
			.mappedSegment("typeSignature") //
			.mappedSegment("entityIdStringValue") //
			.mappedSegment("entityPartition", true) //
			.mappedSegment("property");

	public static final UrlPathCodec<GenericEntity> SWAGGER_URL_CODEC = UrlPathCodec.create() //
			.constantSegment(SWAGGER_BASE_PATH) //
			.mappedSegment("accessId");

	public static final UrlPathCodec<GenericEntity> EXPORT_SWAGGER_URL_CODEC = UrlPathCodec.create() //
			.constantSegment(EXPORT_SWAGGER_BASE_PATH) //
			.mappedSegment("accessId");

	public static final UrlPathCodec<GenericEntity> SWAGGER_PROP_URL_CODEC = UrlPathCodec.create() //
			.constantSegment(SWAGGER_PROPERTIES_BASE_PATH) //
			.mappedSegment("accessId");

	public static final UrlPathCodec<GenericEntity> EXPORT_SWAGGER_PROP_URL_CODEC = UrlPathCodec.create() //
			.constantSegment(EXPORT_SWAGGER_PROPERTIES_BASE_PATH) //
			.mappedSegment("accessId");

	public static String getUrlFor(HttpServletRequest request, DdraUrlPathParameters parameters) {
		String encoded = parameters.getProperty() != null ? PROPERTIES_URL_CODEC.encode(parameters) : ENTITIES_URL_CODEC.encode(parameters);

		StringBuffer url = request.getRequestURL();
		int length = url.length();
		// +1 for the additional "/"
		url.replace(length - request.getPathInfo().length() + 1, length, encoded);

		return url.toString();
	}

	private Map<RestHandlerKey, RestV2Handler<?>> handlers;

	private AccessDomains accessDomains;

	// @formatter:off
	@Required public void setAccessDomains(AccessDomains accessDomains) { this.accessDomains = accessDomains; }
	@Required public void setHandlers(Map<RestHandlerKey, RestV2Handler<?>> handlers) { this.handlers = handlers; }
	// @formatter:on

	@Override
	protected void handle(RestV2EndpointContext<RestV2Endpoint> context) throws IOException {
		RestV2Handler<RestV2Endpoint> handler = context.getHandler();
		handler.handle(context);
	}

	private RestV2Handler<? extends RestV2Endpoint> getHandler(String url, String method) {
		RestV2Handler<? extends RestV2Endpoint> handler = handlers.get(new RestHandlerKey(method, url));

		if (handler != null)
			return handler;

		List<String> allowedMethods = handlers.keySet().stream() //
				.filter(key -> key.path().equals(url)) //
				.map(RestHandlerKey::method) //
				.sorted() //
				.collect(Collectors.toList());

		return new PathErrorHandler(marshallerRegistry,
				Reasons.build(UnsupportedOperation.T).text("HTTP method '" + method + "' is not supported for /rest/v2/" + url).toMaybe(),
				HttpServletResponse.SC_METHOD_NOT_ALLOWED, allowedMethods);
	}

	private RestV2Handler<? extends RestV2Endpoint> getRootHandler(String method) {
		if ("GET".equals(method) || "HEAD".equals(method))
			return new RestV2RootHandler();

		return new PathErrorHandler(marshallerRegistry,
				Reasons.build(UnsupportedOperation.T).text("HTTP method '" + method + "' is not supported for /rest/v2").toMaybe(),
				HttpServletResponse.SC_METHOD_NOT_ALLOWED, List.of("GET", "HEAD"));
	}

	@Override
	protected RestV2EndpointContext<RestV2Endpoint> createContext(HttpServletRequest request, HttpServletResponse response) {
		final RestV2Handler<? extends RestV2Endpoint> handler;
		final CrudRequestTarget target;
		String path = getPathInfo(request);

		if (path == null || path.isBlank()) {
			handler = getRootHandler(request.getMethod());
			target = null;
		} else {
			Maybe<CrudRequestTarget> maybeTarget = getRequestTarget(request);
			if (maybeTarget.isUnsatisfied()) {
				handler = new PathErrorHandler(marshallerRegistry, maybeTarget, HttpServletResponse.SC_NOT_FOUND);
				target = null;
			} else {
				target = maybeTarget.get();
				handler = getHandler(target.getUrl(), request.getMethod());
			}
		}

		RestV2EndpointContext<RestV2Endpoint> context = (RestV2EndpointContext<RestV2Endpoint>) handler.createContext(request, response);
		context.setEvaluator(evaluator);
		context.setTarget(target);
		context.setHandler((RestV2Handler<RestV2Endpoint>) handler);
		return context;
	}

	@Override
	protected boolean fillContext(RestV2EndpointContext<RestV2Endpoint> context) {
		if (PathErrorHandler.class.isInstance(context.getHandler()) || RestV2RootHandler.class.isInstance(context.getHandler()))
			return true;

		validatePath(context);
		computeUrlParameters(context);

		checkAccess(context);
		computeEntityType(context);

		computeEntityIdIfNecessary(context);
		computePropertyIfNecessary(context);

		return true;
	}

	private void validatePath(RestV2EndpointContext<RestV2Endpoint> context) {
		String path = getPathInfo(context.getRequest());
		int segmentCount = path == null || path.isBlank() ? 0 : path.split("/").length;

		switch (context.getTarget()) {
			case ENTITY:
				if (segmentCount < 3 || segmentCount > 5)
					HttpExceptions.badRequest(
							"Expected /rest/v2/entities/{accessId}/{entityType}[/{entityId}[/{partition}]], but got /rest/v2/%s", path);
				break;
			case PROPERTY:
				if (segmentCount < 5 || segmentCount > 6)
					HttpExceptions.badRequest(
							"Expected /rest/v2/properties/{accessId}/{entityType}/{entityId}[/{partition}]/{property}, but got /rest/v2/%s",
							path);
				break;
			default:
				HttpExceptions.notFound("Unsupported REST resource path /rest/v2/%s", path);
		}
	}

	private void computeUrlParameters(RestV2EndpointContext<RestV2Endpoint> context) {
		DdraUrlPathParameters parameters = DdraUrlPathParameters.T.create();
		context.setParameters(parameters);
		String pathInfo = getPathInfo(context.getRequest());
		if (pathInfo == null) {
			return;
		}

		CrudRequestTarget target = context.getTarget();

		if (target == null)
			return;

		switch (target) {
			case ENTITY:
				ENTITIES_URL_CODEC.decode(() -> parameters, pathInfo);
				break;
			case PROPERTY:
				PROPERTIES_URL_CODEC.decode(() -> parameters, pathInfo);
				break;
			case SWAGGER:
				SWAGGER_URL_CODEC.decode(() -> parameters, pathInfo);
				break;
			case EXPORT_SWAGGER:
				EXPORT_SWAGGER_URL_CODEC.decode(() -> parameters, pathInfo);
				break;
			case SWAGGER_PROPERTIES:
				SWAGGER_PROP_URL_CODEC.decode(() -> parameters, pathInfo);
				break;
			case EXPORT_SWAGGER_PROPERTIES:
				EXPORT_SWAGGER_PROP_URL_CODEC.decode(() -> parameters, pathInfo);
				break;
		}
	}

	private void checkAccess(RestV2EndpointContext<RestV2Endpoint> context) {
		DdraUrlPathParameters parameters = context.getParameters();
		if (parameters.getAccessId() == null)
			HttpExceptions.badRequest("Missing accessId in REST resource path");

		if (!accessDomains.hasDomain(parameters.getAccessId()))
			HttpExceptions.notFound("No access with accessId '%s' is deployed", parameters.getAccessId());
	}

	private void computeEntityType(RestV2EndpointContext<RestV2Endpoint> context) {
		DdraUrlPathParameters parameters = context.getParameters();
		String typeSignature = parameters.getTypeSignature();

		if (typeSignature == null)
			HttpExceptions.badRequest("Missing entity type in REST resource path");

		context.setEntityType(getEntityType(parameters));
	}

	private EntityType<?> getEntityType(DdraUrlPathParameters parameters) {
		AccessDomain accessDomain = accessDomains.byId(parameters.getAccessId());

		ConfiguredModel dataModel = accessDomain.configuredDataModel();
		CmdResolver cmdResolver = dataModel.contextCmdResolver();

		String requestedType = parameters.getTypeSignature();
		boolean qualified = requestedType.contains(".");
		String suffix = "." + requestedType;
		List<EntityType<?>> types = cmdResolver.getModelOracle().getTypes().onlyEntities()
				.filter(type -> qualified ? type.getTypeSignature().equals(requestedType) : type.getTypeSignature().endsWith(suffix))
				.<EntityType<?>> asTypes().collect(Collectors.toList());

		if (types.isEmpty()) {
			HttpExceptions.notFound("Cannot find entity type '%s' in the data model of access '%s'", requestedType,
					parameters.getAccessId());
		}
		if (types.size() > 1) {
			HttpExceptions.badRequest("Found multiple (at least 2) entities with simple name %s in access %s: %s and %s",
					requestedType, parameters.getAccessId(), types.get(0).getTypeSignature(), types.get(1).getTypeSignature());
		}

		return types.get(0);
	}

	private void computeEntityIdIfNecessary(RestV2EndpointContext<RestV2Endpoint> context) {
		DdraUrlPathParameters parameters = context.getParameters();

		if (context.getTarget() == CrudRequestTarget.PROPERTY && parameters.getEntityIdStringValue() == null) {
			HttpExceptions.badRequest(
					"Expected URL of the form /properties/accessId/entity.TypeSignature/id(/partition)/propertyName but the id was not specified.");
		}

		if (parameters.getEntityIdStringValue() != null) {
			ScalarType idType = getIdType(context);
			parameters.setEntityId(parse(idType, parameters.getEntityIdStringValue()));
		}
	}

	private ScalarType getIdType(RestV2EndpointContext<RestV2Endpoint> context) {
		CmdResolver cmdResolver = accessDomains.byId(context.getParameters().getAccessId()).configuredDataModel().contextCmdResolver();
		ScalarType idType = cmdResolver.getIdType(context.getEntityType().getTypeSignature());
		if (idType == null)
			HttpExceptions.internalServerError("No identifier type is configured for entity type %s",
					context.getEntityType().getTypeSignature());
		return idType;
	}

	private void computePropertyIfNecessary(RestV2EndpointContext<RestV2Endpoint> context) {
		CrudRequestTarget target = context.getTarget();

		if (target == null)
			return;

		if (target == CrudRequestTarget.ENTITY) {
			return;
		}

		DdraUrlPathParameters parameters = context.getParameters();
		if (parameters.getProperty() == null) {
			HttpExceptions.badRequest(
					"Expected URL of the form /properties/accessId/entity.TypeSignature/id(/partition)/propertyName but the propertyName was not specified.");
		}

		Property property = context.getEntityType().findProperty(parameters.getProperty());
		if (property == null) {
			HttpExceptions.notFound("No property with name %s found in entityType %s.", parameters.getProperty(),
					context.getEntityType().getTypeSignature());
		}

		context.setProperty(property);
	}

	private Maybe<CrudRequestTarget> getRequestTarget(HttpServletRequest request) {
		String path = getPathInfo(request);

		if (path == null || path.isBlank())
			return Reasons.build(NotFound.T).text("Expected a REST resource path below /rest/v2 (entities or properties)").toMaybe();

		int index = path.indexOf('/');

		if (index == -1)
			index = path.length();

		String selector = path.substring(0, index);

		final CrudRequestTarget target;

		switch (selector) {
			case ENTITIES_BASE_PATH:
				target = CrudRequestTarget.ENTITY;
				break;
			case PROPERTIES_BASE_PATH:
				target = CrudRequestTarget.PROPERTY;
				break;
			default:
				target = null;
		}

		if (target != null)
			return Maybe.complete(target);

		return Reasons.build(NotFound.T) //
				.text("No REST resource exists at /rest/v2/" + path) //
				.toMaybe();
	}

	private String getPathInfo(HttpServletRequest request) {
		String pathInfo = request.getPathInfo();
		if (pathInfo == null) {
			return null;
		}
		return pathInfo.startsWith("/") ? pathInfo.substring(1) : pathInfo;
	}

	private Object parse(ScalarType type, String encodedValue) {
		try {
			switch (type.getTypeCode()) {
				case booleanType:
					if (!"true".equalsIgnoreCase(encodedValue) && !"false".equalsIgnoreCase(encodedValue))
						HttpExceptions.badRequest("Invalid boolean entity id '%s'", encodedValue);
					return Boolean.valueOf(encodedValue);
				case dateType:
					return HttpRequestEntityDecoderUtils.parseDate(encodedValue);
				case decimalType:
					return new BigDecimal(encodedValue);
				case doubleType:
					return Double.valueOf(encodedValue);
				case stringType:
					return encodedValue;
				case floatType:
					return Float.valueOf(encodedValue);
				case integerType:
					return Integer.valueOf(encodedValue);
				case longType:
					return Long.valueOf(encodedValue);
				case enumType:
					Object enumValue = ((EnumType<?>) type).findEnumValue(encodedValue);
					if (enumValue == null)
						HttpExceptions.badRequest("Invalid %s entity id '%s'", type.getTypeName(), encodedValue);
					return enumValue;
				default:
					HttpExceptions.badRequest("Unsupported ID type %s", type.getTypeName());
					return null;
			}
		} catch (NumberFormatException e) {
			HttpExceptions.badRequest("Invalid %s entity id '%s'", type.getTypeName(), encodedValue);
			return null;
		}
	}

	@Override
	protected Logger getLogger() {
		return logger;
	}

}
