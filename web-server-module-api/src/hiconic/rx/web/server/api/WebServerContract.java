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
package hiconic.rx.web.server.api;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import dev.hiconic.servlet.api.remote.RemoteClientAddressResolver;
import hiconic.rx.module.api.wire.RxExportContract;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.websocket.Endpoint;

public interface WebServerContract extends RxExportContract {

	RemoteClientAddressResolver remoteAddressResolver();

	int getEffectiveServerPort();

	void addEndpoint(String path, Endpoint endpoint);

	/** Configured WebSocket transport path for platform push, relative to the default endpoint base path. */
	String pushWebSocketEndpointPath();

	// TODO document!!!
	void addServlet(String name, String path, HttpServlet servlet);
	void addServlet(String basePath, String name, String path, HttpServlet servlet);

	Supplier<ServletContext> servletContextSupplier();
	Supplier<ServletContext> servletContextSupplier(String basePath);

	void addStaticFileResource(String path, String rootDir, String... welcomeFiles);

	/** Registers an exact server-relative redirect without claiming the surrounding path subtree. */
	void addRedirect(String path, String targetPath);

	/**
	 * Registers an exact server-relative internal forward without claiming the surrounding path subtree. The request method, body and query
	 * parameters are preserved while the target is dispatched through the regular web-server routing and filters.
	 */
	void addForward(String path, String targetPath);

	/**
	 * Exposes deployment-specific client configuration at
	 * {@code <webAppPath>/runtime-config.json} in the root web context. Every configuration contains the canonical
	 * {@code servicesUrl}; further platform knowledge should normally be obtained through modeled services.
	 */
	default void addWebAppRuntimeConfiguration(String webAppPath) {
		addWebAppRuntimeConfiguration(webAppPath, Map::of);
	}

	/** Adds compatibility/application-specific values to the canonical runtime configuration. */
	void addWebAppRuntimeConfiguration(String webAppPath, Supplier<? extends Map<String, ?>> propertiesSupplier);

	/**
	 * Returns whether a web application registered its runtime endpoint. This provides optional consumers, such as a landing page, with a
	 * dependency-free capability check.
	 */
	boolean isWebAppRegistered(String webAppPath);

	/** Registers a discoverable landing-page entry for a web application. */
	void addWebAppNavigation(WebAppNavigationEntry entry);

	/**
	 * Returns a stable snapshot of navigation entries whose web applications are currently registered.
	 */
	List<WebAppNavigationEntry> webAppNavigation();

	/**
	 * Maps a subtree of the indexed packaged resources below the default endpoint base path.
	 * <p>
	 * {@code resourcePathPrefix} is a full indexed resource path, so a module names the folder it owns. Everything below it is served
	 * unauthenticated, under {@code path}.
	 */
	void addPackagedWebResources(String name, String path, String resourcePathPrefix);

	/**
	 * The same, below an explicit base path rather than the default endpoint base path. Use it when the URL is fixed from outside, for instance
	 * because configuration data or a client already names it.
	 */
	void addPackagedWebResources(String basePath, String name, String path, String resourcePathPrefix);

	/**
	 * URL with which the server can be reached from the outside. It is called public as it can be the URL of the proxy that propagates the request to
	 * the server behind it.
	 * <p>
	 * Includes the protocol, either {@code http} or {@code https}, {@code  hostname} and {@code  port}.
	 * <p>
	 * Configured via {@code WebServerConfiguration}, either directly, or based on the {@code  hostname} and {@code  port}, in which case the HTTPS
	 * URL is used if SSL is enabled.
	 * <p>
	 * The value DOES NOT END WITH '/'!!!
	 */
	String publicUrl();

	/**
	 * Resolves the externally visible scheme for the given request. Depending on the web-server configuration, this is either taken from the
	 * configured {@link #publicUrl()} or from the live request and its forwarding headers.
	 */
	String externalRequestScheme(HttpServletRequest request);

	/**
	 * Resolves an application-relative path against the externally visible servlet context of the given request.
	 * <p>
	 * Depending on the web-server configuration, the external origin is either taken from {@link #publicUrl()} or from the live request and its
	 * forwarding headers. This method must be used for server-side redirects: servlet containers otherwise turn relative locations into absolute
	 * URLs using their internal connection, which may use a different scheme or host behind a reverse proxy.
	 */
	String externalRequestUrl(HttpServletRequest request, String applicationRelativePath);

	/**
	 * {@link #publicUrl()}, possibly with the default endpoint path
	 * <p>
	 * The value DOES NOT END WITH '/'!!!
	 */
	String defaultEndpointUrl();

	boolean isSslEnabled();

	/**
	 * Resolves given path relative to the default endpoint path.<br>
	 * default endpoint path: services<br>
	 * path: x/y<br>
	 * result: services/x/y
	 */
	String resolveDefaultEndpointPath(String path);

	// TODO why is this here?
	String callerInfoFilterName();

	/**
	 * Binds the optional implementation used by {@link WebServerFilters#authenticationContext}. Exactly one implementation may be bound.
	 * Authentication and security models remain concerns of the contributing module; this is merely request-context enrichment.
	 */
	void bindAuthenticationContextDelegate(Filter delegate);

	void addFilter(FilterSymbol name, Filter filter);
	void addFilter(String basePath, FilterSymbol name, Filter filter);

	void addFilterServletNameMapping(String filterName, String mapping, DispatcherType dispatcherType);
	void addFilterServletNameMapping(String basePath, String filterName, String mapping, DispatcherType dispatcherType);
	void addFilterMapping(String filterName, String mapping, DispatcherType dispatcherType);
	void addFilterMapping(String basePath, String filterName, String mapping, DispatcherType dispatcherType);

	// @formatter:off
	default void addFilterServletNameMapping(FilterSymbol name, String mapping, DispatcherType dispatcherType) { addFilterServletNameMapping(name.name(), mapping, dispatcherType); }
	default void addFilterServletNameMapping(String basePath, FilterSymbol name, String mapping, DispatcherType dispatcherType) { addFilterServletNameMapping(basePath, name.name(), mapping, dispatcherType); }
	default void addFilterMapping(FilterSymbol name, String mapping, DispatcherType dispatcherType) { addFilterMapping(name.name(), mapping, dispatcherType); }
	default void addFilterMapping(String basePath, FilterSymbol name, String mapping, DispatcherType dispatcherType) { addFilterMapping(basePath, name.name(), mapping, dispatcherType); }
	// @formatter:on

}
