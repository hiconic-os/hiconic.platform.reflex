// ============================================================================
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
// https://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
// ============================================================================
package hiconic.rx.browser.acceptance.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;
import org.junit.Test;

import hiconic.rx.security.web.api.LoginOption;
import hiconic.rx.security.web.api.WebSecurityConstants;
import hiconic.rx.security.web.processing.servlet.LoginRxServlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class LoginRxServletInterventionTest {

	private static final LoginOption ENTRA = new LoginOption("EntraID", "EntraID", "/auth/entra", "/action/entra", "/entra.png");
	private static final LoginOption OTHER = new LoginOption("Other", "Other", "/auth/other", "/action/other", null);

	@Test
	public void externalInterventionHidesNativeAndAlternativeLoginOptions() {
		VelocityContext context = servlet().context(request(Map.of(
				WebSecurityConstants.REQUEST_PARAM_LOGIN_INTERVENTION_STATE, "ACTION_REQUIRED",
				WebSecurityConstants.REQUEST_PARAM_LOGIN_OPTION, ENTRA.getId(),
				WebSecurityConstants.REQUEST_PARAM_LOGIN_ACTION, "request-device-browser-approval",
				WebSecurityConstants.REQUEST_PARAM_LOGIN_INTERVENTION_ACTION_LABEL, "Request approval")));

		assertThat(context.get("externalIntervention")).isEqualTo(true);
		assertThat(context.get("localLoginEnabled")).isEqualTo(false);
		assertThat((List<?>) context.get("loginOptions")).isEmpty();
		assertThat(context.get("interventionActionUrl"))
				.isEqualTo("/action/entra?loginAction=request-device-browser-approval");
	}

	@Test
	public void nativeInterventionKeepsNativeAndExternalLoginOptions() {
		VelocityContext context = servlet().context(request(Map.of(
				WebSecurityConstants.REQUEST_PARAM_LOGIN_INTERVENTION_STATE, "ACTION_REQUIRED",
				WebSecurityConstants.REQUEST_PARAM_LOGIN_ACTION, "request-device-browser-approval")));

		assertThat(context.get("externalIntervention")).isEqualTo(false);
		assertThat(context.get("localLoginEnabled")).isEqualTo(true);
		assertThat((List<?>) context.get("loginOptions")).hasSize(2);
		assertThat(context.get("interventionActionUrl")).isNull();
	}

	@Test
	public void pendingExternalInterventionRemainsIsolatedWithoutAnAction() {
		VelocityContext context = servlet().context(request(Map.of(
				WebSecurityConstants.REQUEST_PARAM_LOGIN_INTERVENTION_STATE, "PENDING",
				WebSecurityConstants.REQUEST_PARAM_LOGIN_OPTION, ENTRA.getId())));

		assertThat(context.get("externalIntervention")).isEqualTo(true);
		assertThat(context.get("localLoginEnabled")).isEqualTo(false);
		assertThat((List<?>) context.get("loginOptions")).isEmpty();
	}

	@Test
	public void unknownExternalOptionCanNeverFallBackToNativeCredentials() {
		VelocityContext context = servlet().context(request(Map.of(
				WebSecurityConstants.REQUEST_PARAM_LOGIN_INTERVENTION_STATE, "ACTION_REQUIRED",
				WebSecurityConstants.REQUEST_PARAM_LOGIN_OPTION, "unregistered-external-login",
				WebSecurityConstants.REQUEST_PARAM_LOGIN_ACTION, "request-device-browser-approval")));

		assertThat(context.get("externalIntervention")).isEqualTo(true);
		assertThat(context.get("localLoginEnabled")).isEqualTo(false);
		assertThat((List<?>) context.get("loginOptions")).isEmpty();
		assertThat(context.get("interventionAction")).isNull();
		assertThat(context.get("interventionActionUrl")).isNull();
	}

	@Test
	public void loginTemplateParses() throws Exception {
		String resource = "/hiconic/rx/security/web/processing/servlet/templates/login.html.vm";
		try (InputStream in = LoginRxServlet.class.getResourceAsStream(resource)) {
			assertThat(in).as("login template resource").isNotNull();
			String template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			assertThat(new VelocityEngine().evaluate(new VelocityContext(), new StringWriter(), resource, template)).isTrue();
		}
	}

	@Test
	public void automaticExternalLoginUsesResolvedPublicUrl() throws Exception {
		TestLoginRxServlet servlet = new TestLoginRxServlet();
		servlet.setLocalLoginEnabled(false);
		servlet.setLoginOptions(List.of(ENTRA));
		servlet.setExternalUrlResolver((request, path) -> "https://claims.example.test/services/" + stripLeadingSlash(path));
		Map<String, Object> calls = new HashMap<>();

		servlet.invokeService(request(Map.of(WebSecurityConstants.REQUEST_PARAM_CONTINUE, "https://claims.example.test/app")),
				response(calls));

		assertThat(calls.get("redirect")).isEqualTo(
				"https://claims.example.test/services/auth/entra?continue=https%3A%2F%2Fclaims.example.test%2Fapp");
	}

	private TestLoginRxServlet servlet() {
		TestLoginRxServlet servlet = new TestLoginRxServlet();
		servlet.setLocalLoginEnabled(true);
		servlet.setLoginOptions(List.of(ENTRA, OTHER));
		return servlet;
	}

	private HttpServletRequest request(Map<String, String> parameters) {
		return proxy(HttpServletRequest.class, (method, args) -> {
			if (method.getName().equals("getParameter"))
				return parameters.get(args[0]);
			return defaultValue(method.getReturnType());
		});
	}

	private HttpServletResponse response(Map<String, Object> calls) {
		return proxy(HttpServletResponse.class, (method, args) -> {
			if (method.getName().equals("sendRedirect"))
				calls.put("redirect", args[0]);
			return defaultValue(method.getReturnType());
		});
	}

	private static String stripLeadingSlash(String value) {
		return value.startsWith("/") ? value.substring(1) : value;
	}

	private static class TestLoginRxServlet extends LoginRxServlet {
		private static final long serialVersionUID = 1L;

		VelocityContext context(HttpServletRequest request) {
			return createContext(request, null);
		}

		void invokeService(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
			service(request, response);
		}
	}

	private interface Invocation {
		Object invoke(Method method, Object[] arguments) throws Throwable;
	}

	@SuppressWarnings("unchecked")
	private <T> T proxy(Class<T> type, Invocation invocation) {
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
				(proxy, method, args) -> invocation.invoke(method, args));
	}

	private Object defaultValue(Class<?> type) {
		if (!type.isPrimitive())
			return null;
		if (type == boolean.class)
			return false;
		if (type == char.class)
			return '\0';
		return 0;
	}
}
