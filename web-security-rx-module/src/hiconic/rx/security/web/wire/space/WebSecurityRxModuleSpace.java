package hiconic.rx.security.web.wire.space;

import java.util.ArrayList;
import java.util.List;

import com.braintribe.common.attribute.AttributeContextBuilder;
import com.braintribe.gm.model.reason.Maybe;
import com.braintribe.gm.model.reason.Reason;
import com.braintribe.gm.model.reason.Reasons;
import com.braintribe.gm.model.reason.essential.InvalidArgument;
import com.braintribe.gm.model.reason.meta.HttpStatusCode;
import com.braintribe.gm.model.security.reason.AuthenticationFailure;
import com.braintribe.model.security.service.config.OpenUserSessionEntryPoint;
import com.braintribe.model.securityservice.credentials.Credentials;
import com.braintribe.model.securityservice.web.GetWebAuthorization;
import com.braintribe.model.securityservice.web.JwtTokenWebAuthenticate;
import com.braintribe.model.securityservice.web.UserPassWebAuthenticate;
import com.braintribe.model.securityservice.web.WebAuthorizationRequest;
import com.braintribe.utils.StringTools;
import com.braintribe.wire.api.annotation.Import;
import com.braintribe.wire.api.annotation.Managed;

import hiconic.rx.module.api.service.ServiceDomainConfiguration;
import hiconic.rx.module.api.service.ServiceDomainConfigurations;
import hiconic.rx.module.api.wire.RxConfigurationContract;
import hiconic.rx.module.api.wire.RxModuleContract;
import hiconic.rx.module.api.wire.RxPlatformContract;
import hiconic.rx.security.model.configuration.SecurityConfiguration;
import hiconic.rx.security.web.api.AuthFilters;
import hiconic.rx.security.web.api.CookieHandler;
import hiconic.rx.security.web.api.LoginFlow;
import hiconic.rx.security.web.api.LoginFlowExtension;
import hiconic.rx.security.web.api.LoginIntervention;
import hiconic.rx.security.web.api.LoginOption;
import hiconic.rx.security.web.api.WebSecurityConfigurationContract;
import hiconic.rx.security.web.api.WebSecurityConstants;
import hiconic.rx.security.web.api.WebSecurityContract;
import hiconic.rx.security.web.api.WebSecurityExtensionContract;
import hiconic.rx.security.web.api.WebSecurityRequestContextContributor;
import hiconic.rx.security.web.api.WebSecurityServiceDomains;
import hiconic.rx.security.web.model.configuration.WebSecurityConfiguration;
import hiconic.rx.security.web.processing.WebAuthorizationServiceProcessor;
import hiconic.rx.security.web.processing.credentials.extractor.BasicAuthCredentialsProvider;
import hiconic.rx.security.web.processing.credentials.extractor.ExistingSessionFromCookieProvider;
import hiconic.rx.security.web.processing.credentials.extractor.ExistingSessionFromHeaderParameterProvider;
import hiconic.rx.security.web.processing.credentials.extractor.ExistingSessionFromRequestParameterProvider;
import hiconic.rx.security.web.processing.credentials.extractor.JwtCredentialsProvider;
import hiconic.rx.security.web.processing.servlet.AccessDeniedRxServlet;
import hiconic.rx.security.web.processing.servlet.AuthRxFilter;
import hiconic.rx.security.web.processing.servlet.AuthRxServlet;
import hiconic.rx.security.web.processing.servlet.LoginRxServlet;
import hiconic.rx.security.web.processing.servlet.LogoutRxServlet;
import hiconic.rx.security.web.processing.servlet.ReasonedSecurityFailureResponse;
import hiconic.rx.security.web.processing.servlet.SecurityFailureResponse;
import hiconic.rx.security.web.processing.servlet.UiSecurityFailureResponse;
import hiconic.rx.web.server.api.WebServerContract;
import hiconic.rx.webapi.model.meta.HttpRequestMethod;
import hiconic.rx.webapi.model.meta.RequestMapping;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * This module's javadoc is yet to be written.
 */
@Managed
public class WebSecurityRxModuleSpace
		implements RxModuleContract, WebSecurityContract, WebSecurityConfigurationContract, WebSecurityExtensionContract {
	// @formatter:off
	@Import private RxPlatformContract platform;
	@Import private WebServerContract webServer;
	@Import private HttpRxSpace http;
	// @formatter:on

	@Override
	public void setDefaultLoginPath(String path) {
		configurationManager().setDefaultLoginPath(path);
	}

	@Override
	public void configureServiceDomains(ServiceDomainConfigurations configurations) {
		ServiceDomainConfiguration webAuth = configurations.byId(WebSecurityServiceDomains.webAuth);
		webAuth.setDisplayName("Web authentication");
		webAuth.bindRequest(WebAuthorizationRequest.T, this::webAuthorizationServiceProcessor);
		//@formatter:off
		webAuth.configureModel(editor -> {
			editor.onEntityType(UserPassWebAuthenticate.T)
					.addMetaData(webAuthMapping("user-pass-authenticate", HttpRequestMethod.POST));
			editor.onEntityType(JwtTokenWebAuthenticate.T)
					.addMetaData(webAuthMapping("jwt-authenticate", HttpRequestMethod.POST));
			editor.onEntityType(GetWebAuthorization.T)
					.addMetaData(webAuthMapping("authorization", HttpRequestMethod.GET))
					.addMetaData(webAuthMapping("authorization", HttpRequestMethod.POST));
			editor.onEntityType(AuthenticationFailure.T)
					.addMetaData(httpStatus(401));
		});
		//@formatter:on
	}

	private HttpStatusCode httpStatus(int code) {
		HttpStatusCode metadata = HttpStatusCode.T.create();
		metadata.setCode(code);
		return metadata;
	}

	@Override
	public void onDeploy() {
		webServer.addFilter(AuthFilters.strictAuthFilter, authFilterStrict());
		webServer.addFilter(AuthFilters.strictUiAuthFilter, authFilterUiStrict());
		webServer.addFilter(AuthFilters.lenientAuthFilter, authFilterLenient());
		webServer.addFilter(AuthFilters.strictAdminAuthFilter, authFilterAdminStrict());
		webServer.addFilter(AuthFilters.strictAdminUiAuthFilter, authFilterAdminUiStrict());
		webServer.bindAuthenticationContextDelegate(authFilterLenient());
		webServer.addServlet("access-denied-servlet", WebSecurityConstants.ACCESS_DENIED_PATH, accessDeniedServlet());

		if (configurationManager().loginServletEnabled()) {
			webServer.addServlet("login-servlet", "login", loginServlet());
		}
		// The authentication transport is shared by custom login UIs as well as the standard login page. In particular, an external
		// identity provider may be the configured login page while still needing the generic intervention flow after authentication.
		webServer.addServlet("login-auth-servlet", "login/auth", loginAuthServlet());

		webServer.addServlet("logout-servlet", "logout", logoutServlet());
		// TODO explain why lenient filter?
		webServer.addFilterMapping(AuthFilters.lenientAuthFilter, "/logout/*", DispatcherType.REQUEST);
	}

	@Managed
	private AccessDeniedRxServlet accessDeniedServlet() {
		return new AccessDeniedRxServlet();
	}

	private RequestMapping webAuthMapping(String path, HttpRequestMethod method) {
		RequestMapping mapping = RequestMapping.T.create();
		mapping.setPath(path);
		mapping.setMethod(method);
		mapping.setResponseMimeType("application/json");
		return mapping;
	}

	@Managed
	private LoginRxServlet loginServlet() {
		LoginRxServlet bean = new LoginRxServlet();
		bean.setLocalLoginEnabled(configurationManager().localLoginEnabled());
		bean.setLoginOptions(loginOptions());
		bean.setExternalUrlResolver(webServer::externalRequestUrl);
		return bean;
	}

	@Managed
	private LogoutRxServlet logoutServlet() {
		LogoutRxServlet bean = new LogoutRxServlet();
		bean.setRequestEvaluator(platform.serviceProcessing().evaluator());
		bean.setExternalUrlResolver(webServer::externalRequestUrl);

		String loginPath = defaultLoginPath();
		if (!StringTools.isBlank(loginPath))
			bean.setRelativeLoginPath(loginPath);

		return bean;
	}

	@Managed
	private AuthRxServlet loginAuthServlet() {
		AuthRxServlet bean = new AuthRxServlet();
		bean.setCookieHandler(http.cookieHandler());
		bean.setRemoteAddressResolver(webServer.remoteAddressResolver());
		bean.setMarshallerRegistry(platform.marshalling().marshallers());
		bean.setRequestEvaluator(platform.serviceProcessing().systemEvaluator());
		bean.setEntryPointProvider(http.openUserSessionConfigurationProvider()::findEntryPointName);
		bean.setRequestContextContributors(requestContextContributors());
		bean.setLoginFlow(loginFlow());

		return bean;
	}

	@Managed
	private WebAuthorizationServiceProcessor webAuthorizationServiceProcessor() {
		return new WebAuthorizationServiceProcessor(http.cookieHandler());
	}

	// Auth filters

	@Managed
	private AuthRxFilter authFilterStrict() {
		AuthRxFilter bean = new AuthRxFilter();
		bean.setStrict(true);
		bean.setSecurityFailureResponse(reasonedSecurityFailureResponse());
		configureAuthFilter(bean);
		return bean;
	}

	@Managed
	private AuthRxFilter authFilterUiStrict() {
		AuthRxFilter bean = new AuthRxFilter();
		bean.setStrict(true);
		bean.setSecurityFailureResponse(uiSecurityFailureResponse());
		configureAuthFilter(bean);
		return bean;
	}

	@Managed
	private AuthRxFilter authFilterAdminStrict() {
		// TODO move to security contract
		SecurityConfiguration securityConfig = platform.configuration().readConfig(SecurityConfiguration.T).get();

		AuthRxFilter bean = new AuthRxFilter();
		bean.setStrict(true);
		bean.setGrantedRoles(securityConfig.getAdminRoles());
		bean.setSecurityFailureResponse(reasonedSecurityFailureResponse());
		configureAuthFilter(bean);
		return bean;
	}

	@Managed
	private AuthRxFilter authFilterAdminUiStrict() {
		SecurityConfiguration securityConfig = platform.configuration().readConfig(SecurityConfiguration.T).get();

		AuthRxFilter bean = new AuthRxFilter();
		bean.setStrict(true);
		bean.setGrantedRoles(securityConfig.getAdminRoles());
		bean.setSecurityFailureResponse(uiSecurityFailureResponse());
		configureAuthFilter(bean);
		return bean;
	}

	@Managed
	private AuthRxFilter authFilterLenient() {
		AuthRxFilter bean = new AuthRxFilter();
		bean.setStrict(false);
		configureAuthFilter(bean);
		return bean;
	}

	private void configureAuthFilter(AuthRxFilter authFilter) {
		authFilter.setRequestEvaluator(platform.serviceProcessing().systemEvaluator());
		// TODO threadRenamer
		// if (logger.isDebugEnabled()) {
		// authFilter.setThreadRenamer(runtime.threadRenamer());
		// }
		authFilter.setEntryPointProvider(http.openUserSessionConfigurationProvider()::findEntryPoint);
		authFilter.setRequestContextContributors(requestContextContributors());

		authFilter.addWebCredentialProvider("cookie", existingSessionFromCookieProvider());
		authFilter.addWebCredentialProvider("request-parameter", existingSessionFromRequestParameterProvider());
		authFilter.addWebCredentialProvider("basic", basicAuthCredentialsProvider());
		authFilter.addWebCredentialProvider("jwt", jwtCredentialsProvider());
		authFilter.addWebCredentialProvider("header-parameter", existingSessionFromHeaderParameterProvider());

	}

	@Managed
	private ReasonedSecurityFailureResponse reasonedSecurityFailureResponse() {
		return new ReasonedSecurityFailureResponse();
	}

	@Managed
	private SecurityFailureResponse uiSecurityFailureResponse() {
		String loginPath = defaultLoginPath();
		if (StringTools.isBlank(loginPath))
			return reasonedSecurityFailureResponse();

		return new UiSecurityFailureResponse(loginPath, WebSecurityConstants.ACCESS_DENIED_PATH, webServer::externalRequestUrl);
	}

	@Override
	public void registerRequestContextContributor(WebSecurityRequestContextContributor contributor) {
		requestContextContributors().add(contributor);
	}

	@Override
	public void registerLoginFlowExtension(LoginFlowExtension extension) {
		loginFlowExtensions().add(extension);
	}

	@Override
	public void registerLoginOption(LoginOption option) {
		for (LoginOption registeredOption : loginOptions()) {
			if (registeredOption.getId().equals(option.getId()))
				throw new IllegalStateException("A login option with id '" + option.getId() + "' is already registered");
		}

		loginOptions().add(option);
	}

	@Managed
	private List<WebSecurityRequestContextContributor> requestContextContributors() {
		return new ArrayList<>();
	}

	@Override
	public void contributeRequestContext(HttpServletRequest request, HttpServletResponse response, AttributeContextBuilder contextBuilder) {
		requestContextContributors().forEach(contributor -> contributor.contribute(request, response, contextBuilder));
	}

	@Managed
	private List<LoginFlowExtension> loginFlowExtensions() {
		return new ArrayList<>();
	}

	@Override
	@Managed
	public LoginFlow loginFlow() {
		return new LoginFlow() {
			@Override
			public LoginIntervention describe(Reason reason) {
				return loginFlowExtensions().stream().map(e -> e.describe(reason)).filter(i -> i != null).findFirst().orElse(null);
			}

			@Override
			public Maybe<LoginIntervention> performAction(String actionId, Credentials credentials, String entryPoint) {
				LoginFlowExtension extension = loginFlowExtensions().stream().filter(e -> e.supportsAction(actionId)).findFirst().orElse(null);
				if (extension == null)
					return Reasons.build(InvalidArgument.T).text("Unsupported login action: " + actionId).toMaybe();

				return extension.performAction(actionId, credentials, entryPoint);
			}
		};
	}

	@Managed
	private List<LoginOption> loginOptions() {
		return new ArrayList<>();
	}

	@Managed
	private ExistingSessionFromCookieProvider existingSessionFromCookieProvider() {
		ExistingSessionFromCookieProvider bean = new ExistingSessionFromCookieProvider();
		bean.setSessionCookieNameProvider(http.sessionCookieNameSupplier());
		return bean;
	}

	@Managed
	private ExistingSessionFromHeaderParameterProvider existingSessionFromHeaderParameterProvider() {
		return new ExistingSessionFromHeaderParameterProvider();
	}

	@Managed
	private ExistingSessionFromRequestParameterProvider existingSessionFromRequestParameterProvider() {
		return new ExistingSessionFromRequestParameterProvider();
	}

	@Managed
	private BasicAuthCredentialsProvider basicAuthCredentialsProvider() {
		return new BasicAuthCredentialsProvider();
	}

	@Managed
	private JwtCredentialsProvider jwtCredentialsProvider() {
		return new JwtCredentialsProvider();
	}

	@Override
	public String defaultLoginPath() {
		return configurationManager().getDefaultLoginPath();
	}

	@Override
	public CookieHandler cookieHandler() {
		return http.cookieHandler();
	}

	@Override
	public String openUserSessionEntryPointName(HttpServletRequest request) {
		return http.openUserSessionConfigurationProvider().findEntryPointName(request);
	}

	@Override
	public OpenUserSessionEntryPoint openUserSessionEntryPoint(HttpServletRequest request) {
		return http.openUserSessionConfigurationProvider().findEntryPoint(request);
	}

	@Managed
	private WebSecurityConfigurationManager configurationManager() {
		WebSecurityConfigurationManager bean = new WebSecurityConfigurationManager();
		bean.setConfigurationConract(platform.configuration());
		return bean;
	}

}

class WebSecurityConfigurationManager {

	public WebSecurityConfiguration wsConfig;
	private String defaultLoginPathSetProgrammatically;

	public void setConfigurationConract(RxConfigurationContract configuration) {
		this.wsConfig = configuration.readConfig(WebSecurityConfiguration.T).get();
	}

	public void setDefaultLoginPath(String defaultLoginPath) {
		this.defaultLoginPathSetProgrammatically = defaultLoginPath;
	}

	public boolean loginServletEnabled() {
		Boolean standardLoginEnabled = wsConfig.getStandardLoginEnabled();
		if (standardLoginEnabled != null)
			return standardLoginEnabled;

		return defaultLoginPathSetProgrammatically == null;
	}

	public boolean localLoginEnabled() {
		return wsConfig.getLocalLoginEnabled();
	}

	public String getDefaultLoginPath() {
		if (!StringTools.isBlank(defaultLoginPathSetProgrammatically))
			return defaultLoginPathSetProgrammatically;
		else
			return wsConfig.getLoginPath();
	}
}
