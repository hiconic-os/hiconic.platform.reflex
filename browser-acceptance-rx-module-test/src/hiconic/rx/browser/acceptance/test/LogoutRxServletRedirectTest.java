// ============================================================================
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
package hiconic.rx.browser.acceptance.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

import hiconic.rx.security.web.processing.servlet.LogoutRxServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class LogoutRxServletRedirectTest {

	@Test
	public void logoutRedirectUsesResolvedPublicUrl() throws Exception {
		TestLogoutRxServlet servlet = new TestLogoutRxServlet();
		servlet.setRelativeLoginPath("/login");
		servlet.setExternalUrlResolver((request, path) -> "https://claims.example.test/services/" + stripLeadingSlash(path));
		Map<String, Object> calls = new HashMap<>();

		servlet.serve(request(), response(calls));

		assertThat(calls.get("redirect").toString()).startsWith("https://claims.example.test/services/login?");
		assertThat(calls.get("redirect").toString()).contains("messageStatus=OK");
	}

	private HttpServletRequest request() {
		return proxy(HttpServletRequest.class, (method, args) -> {
			if (method.getName().equals("getParameter"))
				return null;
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

	private static class TestLogoutRxServlet extends LogoutRxServlet {
		private static final long serialVersionUID = 1L;

		void serve(HttpServletRequest request, HttpServletResponse response) throws Exception {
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
