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
package hiconic.platform.reflex.web_server.processing;

import java.net.URI;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import dev.hiconic.servlet.impl.util.ServletTools;
import jakarta.servlet.http.HttpServletRequest;

/** Resolves application-relative redirect targets against the externally visible servlet context. */
public class ExternalRequestUrlResolver {

	private final Supplier<String> publicUrlSupplier;
	private final BooleanSupplier usePublicUrlAsOrigin;

	public ExternalRequestUrlResolver(Supplier<String> publicUrlSupplier, BooleanSupplier usePublicUrlAsOrigin) {
		this.publicUrlSupplier = publicUrlSupplier;
		this.usePublicUrlAsOrigin = usePublicUrlAsOrigin;
	}

	public String resolve(HttpServletRequest request, String applicationRelativePath) {
		if (request == null)
			throw new IllegalArgumentException("Request must not be null when resolving an external request URL");
		if (applicationRelativePath == null || applicationRelativePath.isBlank())
			throw new IllegalArgumentException("Application-relative path must not be blank");

		URI target = URI.create(applicationRelativePath);
		if (target.isAbsolute())
			return applicationRelativePath;
		if (applicationRelativePath.startsWith("//"))
			throw new IllegalArgumentException("Protocol-relative redirect targets are not supported: " + applicationRelativePath);

		String contextUrl = usePublicUrlAsOrigin.getAsBoolean()
				? publicUrlSupplier.get() + request.getContextPath()
				: ServletTools.getServletContextUrlProxyAware(request);
		String path = applicationRelativePath.startsWith("/") ? applicationRelativePath.substring(1) : applicationRelativePath;
		return contextUrl.endsWith("/") ? contextUrl + path : contextUrl + "/" + path;
	}
}
