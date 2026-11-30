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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;

import org.junit.Test;

import hiconic.platform.reflex.web_server.processing.ExternalRequestUrlResolver;
import jakarta.servlet.http.HttpServletRequest;

public class ExternalRequestUrlResolverTest {

	@Test
	public void forwardedOriginAndPrefixAreUsedForRedirects() {
		HttpServletRequest request = request(Map.of(
				"X-Forwarded-Proto", "https",
				"X-Forwarded-Host", "claims.example.test",
				"X-Forwarded-Port", "443",
				"X-Forwarded-Prefix", "/services"));
		ExternalRequestUrlResolver resolver = new ExternalRequestUrlResolver(() -> "https://configured.invalid", () -> false);

		assertThat(resolver.resolve(request, "/login?continue=%2Fclaims"))
				.isEqualTo("https://claims.example.test/services/login?continue=%2Fclaims");
	}

	@Test
	public void configuredPublicOriginCanBeAuthoritative() {
		HttpServletRequest request = request(Map.of(
				"X-Forwarded-Proto", "http",
				"X-Forwarded-Host", "untrusted.invalid"));
		ExternalRequestUrlResolver resolver = new ExternalRequestUrlResolver(() -> "https://public.example.test", () -> true);

		assertThat(resolver.resolve(request, "logout"))
				.isEqualTo("https://public.example.test/services/logout");
	}

	@Test
	public void absoluteTargetsRemainUntouchedButProtocolRelativeTargetsAreRejected() {
		ExternalRequestUrlResolver resolver = new ExternalRequestUrlResolver(() -> "https://public.example.test", () -> true);
		HttpServletRequest request = request(Map.of());

		assertThat(resolver.resolve(request, "https://identity.example.test/login"))
				.isEqualTo("https://identity.example.test/login");
		assertThatIllegalArgumentException().isThrownBy(() -> resolver.resolve(request, "//identity.example.test/login"));
	}

	private HttpServletRequest request(Map<String, String> headers) {
		return proxy(HttpServletRequest.class, (method, args) -> switch (method.getName()) {
			case "getHeader" -> headers.get(args[0]);
			case "getScheme" -> "http";
			case "getServerName" -> "internal-node";
			case "getServerPort" -> 8080;
			case "getContextPath" -> "/services";
			default -> defaultValue(method.getReturnType());
		});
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
