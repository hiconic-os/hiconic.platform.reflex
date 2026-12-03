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
package hiconic.rx.web.server.model.config;

import java.util.Map;
import java.util.Set;

import com.braintribe.model.generic.GenericEntity;
import com.braintribe.model.generic.annotation.Initializer;
import com.braintribe.model.generic.annotation.meta.Confidential;
import com.braintribe.model.generic.annotation.meta.Description;
import com.braintribe.model.generic.annotation.meta.Pattern;
import com.braintribe.model.generic.reflection.EntityType;
import com.braintribe.model.generic.reflection.EntityTypes;

public interface WebServerConfiguration extends GenericEntity {

	EntityType<WebServerConfiguration> T = EntityTypes.T(WebServerConfiguration.class);

	String port = "port";
	String sslPort = "sslPort";
	String hostName = "hostName";
	String maxTreads = "maxThreads";
	String coreTreads = "coreThreads";
	String ioTreads = "ioThreads";
	String maxConnections = "maxConnections";
	String byteBufferSizeBytes = "byteBufferSizeBytes";
	String directByteBuffers = "directByteBuffers";
	String maxRequestSizeBytes = "maxRequestSizeBytes";
	String maxMultipartRequestSizeBytes = "maxMultipartRequestSizeBytes";
	String maxTransportRequestSizeBytes = "maxTransportRequestSizeBytes";
	String sslKeyStore = "sslKeyStore";
	String sslKeyStorePassword = "sslKeyStorePassword";
	String defaultEndpointsBasePath = "defaultEndpointsBasePath";
	String exposeHealthEndpointsAtDefaultEndpointsBasePath = "exposeHealthEndpointsAtDefaultEndpointsBasePath";
	String accessLogEnabled = "accessLogEnabled";
	String accessLogFormat = "accessLogFormat";
	String accessLogExcludes = "accessLogExcludes";
	String pushSseEndpointPath = "pushSseEndpointPath";
	String pushSseHeartbeatIntervalMillis = "pushSseHeartbeatIntervalMillis";
	String pushSseReplayCapacity = "pushSseReplayCapacity";
	String pushWebSocketEndpointPath = "pushWebSocketEndpointPath";
	String redirects = "redirects";
	String forwards = "forwards";
	String usePublicUrlAsOrigin = "usePublicUrlAsOrigin";
	String serverHeader = "serverHeader";

    @Description("Optional overrides for negotiated gzip responses. Omitted configuration enables the streaming defaults.")
    HttpResponseCompression getResponseCompression();
    void setResponseCompression(HttpResponseCompression responseCompression);

	@Initializer("'localhost'")
	String getHostName();
	void setHostName(String hostName);

	@Initializer("8080")
	int getPort();
	void setPort(int port);

	Integer getSslPort();
	void setSslPort(Integer sslPort);

	// Self-signed certificate can be generated with JDK's keytool:
	// keytool -genkeypair -alias reflex -keyalg RSA -keysize 2048 -keystore keystore-local.jks -validity 1500
	String getSslKeyStore();
	void setSslKeyStore(String sslKeyStore);

	@Confidential
	String getSslKeyStorePassword();
	void setSslKeyStorePassword(String sslKeyStorePassword);

	@Description("Number of XNIO I/O threads. These threads accept connections and perform non-blocking socket I/O; "
			+ "blocking application work is dispatched to the worker task pool.")
	Integer getIoThreads();
	void setIoThreads(Integer ioThreads);

	@Description("Maximum number of threads in Undertow's worker task pool for blocking application work.")
	Integer getMaxThreads();
	void setMaxThreads(Integer maxThreads);

	@Description("Core number of threads retained in Undertow's worker task pool for blocking application work.")
	Integer getCoreThreads();
	void setCoreThreads(Integer coreThreads);

	@Description("Maximum number of concurrently accepted connections. Once reached, Undertow suspends accepts until "
			+ "the active connection count falls below the limit.")
	Integer getMaxConnections();
	void setMaxConnections(Integer maxConnections);

	@Description("Size in bytes of the buffer pool shared by Undertow HTTP and WebSocket processing. A null or omitted "
			+ "value intentionally selects Undertow's memory-sensitive default: 512 bytes below 64 MiB maximum JVM heap, "
			+ "1024 bytes below 128 MiB, and 16364 bytes otherwise. An explicitly configured value must be greater than zero.")
	Integer getByteBufferSizeBytes();
	void setByteBufferSizeBytes(Integer byteBufferSizeBytes);

	@Description("Whether the buffer pool shared by Undertow HTTP and WebSocket processing uses direct buffers. A null or "
			+ "omitted value intentionally selects Undertow's memory-sensitive default: heap buffers below 64 MiB maximum "
			+ "JVM heap and direct buffers otherwise. This property can be overridden independently of byteBufferSizeBytes.")
	Boolean getDirectByteBuffers();
	void setDirectByteBuffers(Boolean directByteBuffers);

	@Description("Maximum HTTP request entity size in bytes. If omitted, Undertow's default applies. Use -1 for no limit.")
	Long getMaxRequestSizeBytes();
	void setMaxRequestSizeBytes(Long maxRequestSizeBytes);

	@Description("Maximum multipart/form-data request entity size in bytes. If omitted, Undertow's default applies. "
			+ "Use -1 for no multipart-specific limit. Multipart requests remain subject to maxRequestSizeBytes as well.")
	Long getMaxMultipartRequestSizeBytes();
	void setMaxMultipartRequestSizeBytes(Long maxMultipartRequestSizeBytes);

	@Description("Absolute Undertow transport limit in bytes. It may be set above the application request limits so oversized "
			+ "requests can receive a modeled response. If omitted, maxRequestSizeBytes is also used as the transport limit.")
	Long getMaxTransportRequestSizeBytes();
	void setMaxTransportRequestSizeBytes(Long maxTransportRequestSizeBytes);

	CorsConfiguration getCorsConfiguration();
	void setCorsConfiguration(CorsConfiguration corsConfiguration);

	@Description("Public URL of the server, should include protocol, hostname and potentially port. Does not include defaultEndpointsBasePath. The value must not end with '/'")
	@Pattern(".*[^\\/]$")
	String getPublicUrl();
	void setPublicUrl(String publicUrl);

	@Description("Value of the HTTP Server response header. If omitted, the application artifact's groupId, artifactId and version are used; embedded applications without an artifact selection use the applicationId.")
	String getServerHeader();
	void setServerHeader(String serverHeader);

	@Description("Whether the configured publicUrl is authoritative when resolving the externally visible origin of an incoming request. "
			+ "If false, the origin is resolved from the live HTTP request, preferring forwarded information where available.")
	boolean getUsePublicUrlAsOrigin();
	void setUsePublicUrlAsOrigin(boolean usePublicUrlAsOrigin);

	@Description("Default path under which configured endpoints (websockets, servlets, filters) appear. "
			+ "If not given those endpoints will appear at root level. The value must not end with '/'")
	@Pattern(".*[^\\/]$")
	String getDefaultEndpointsBasePath();
	void setDefaultEndpointsBasePath(String defaultEndpointsBasePath);

	@Description("Exact HTTP redirects relative to defaultEndpointsBasePath, mapped from source path to target path. Redirects use HTTP 302.")
	Map<String, String> getRedirects();
	void setRedirects(Map<String, String> redirects);

	@Description("Exact internal forwards relative to defaultEndpointsBasePath, mapped from source path to target path. The request method, body and query parameters are preserved.")
	Map<String, String> getForwards();
	void setForwards(Map<String, String> forwards);

	@Description("If true, the canonical /livez and /readyz endpoints are additionally exposed below defaultEndpointsBasePath. "
			+ "The aliases are handled by the application-state gate before endpoint/servlet dispatch and therefore retain the canonical "
			+ "bootstrap and readiness semantics.")
	@Initializer("false")
	boolean getExposeHealthEndpointsAtDefaultEndpointsBasePath();
	void setExposeHealthEndpointsAtDefaultEndpointsBasePath(boolean exposeHealthEndpointsAtDefaultEndpointsBasePath);

	@Description("If true, completed HTTP exchanges are written through the regular logging system using the "
			+ "hiconic.platform.reflex.web_server.processing.ReflexAccessLogReceiver logger. This makes access logs "
			+ "available to the configured appenders and log reflection without introducing a separate log lifecycle.")
	@Initializer("false")
	boolean getAccessLogEnabled();
	void setAccessLogEnabled(boolean accessLogEnabled);

	@Description("Undertow access-log pattern used when accessLogEnabled is true. client is the logical remote address resolved from "
			+ "standard proxy headers and peer is the direct transport peer. The hiconic.accessLogOutcome request attribute contains "
			+ "the sent status, NO_RESPONSE, or a failure marker with an optional traceback ID.")
	@Initializer("'client=%{r,hiconic.remoteClientAddress} peer=%h %l %u \"%r\" %{r,hiconic.accessLogOutcome} %b %Dms'")
	String getAccessLogFormat();
	void setAccessLogFormat(String accessLogFormat);

	@Description("Glob patterns for request paths omitted from the access log after a successful response has started and its status is below 400. "
			+ "'*' matches within one path segment and '**' across path segments. Errors and exchanges without a started response are always logged.")
	Set<String> getAccessLogExcludes();
	void setAccessLogExcludes(Set<String> accessLogExcludes);

	@Description("Path of the SSE transport endpoint for platform push, relative to defaultEndpointsBasePath. The value must not end with '/'.")
	@Pattern(".*[^\\/]$")
	@Initializer("'push/sse'")
	String getPushSseEndpointPath();
	void setPushSseEndpointPath(String pushSseEndpointPath);

	@Description("Interval in milliseconds between SSE heartbeat events. Heartbeats keep otherwise idle connections alive across proxies. "
			+ "A value of zero disables heartbeats.")
	@Initializer("30000L")
	long getPushSseHeartbeatIntervalMillis();
	void setPushSseHeartbeatIntervalMillis(long pushSseHeartbeatIntervalMillis);

	@Description("Maximum number of recent SSE push events retained per application instance for replay after a client reconnects. "
			+ "A value of zero disables replay history.")
	@Initializer("256")
	int getPushSseReplayCapacity();
	void setPushSseReplayCapacity(int pushSseReplayCapacity);

	@Description("Path of the WebSocket transport endpoint for platform push, relative to defaultEndpointsBasePath. The value must not end with '/'.")
	@Pattern(".*[^\\/]$")
	@Initializer("'push/ws'")
	String getPushWebSocketEndpointPath();
	void setPushWebSocketEndpointPath(String pushWebSocketEndpointPath);

	@Description("Determines which of error message and stacktrace are exposed to the client in the server response:\n" + //
			"full: message and stacktrace\n" + //
			"messageOnly: message only\n" + //
			"none: neither")
	@Initializer("full")
	ExceptionExposure getExceptionExposure();
	void setExceptionExposure(ExceptionExposure exceptionExposure);

	@Description("If true, a `tracebackid` is exposed in the server response in the form of a random UUID.. "
			+ "This `tracebackId` is also appended to the error logs, as its only purpose is to associate a concrete problem with the corresponding log data.")
	@Initializer("true")
	boolean getExposeTracebackId();
	void setExposeTracebackId(boolean exposeTracebackId);

}
