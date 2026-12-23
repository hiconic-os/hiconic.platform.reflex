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
package hiconic.rx.webapi.client.processing;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.io.input.TeeInputStream;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.StatusLine;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.Credentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.methods.RequestBuilder;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.entity.AbstractHttpEntity;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.message.BasicLineFormatter;
import org.apache.http.util.EntityUtils;

import com.braintribe.cfg.Configurable;
import com.braintribe.codec.marshaller.api.CharacterMarshaller;
import com.braintribe.codec.marshaller.api.CmdResolverOption;
import com.braintribe.codec.marshaller.api.DateDefaultZoneOption;
import com.braintribe.codec.marshaller.api.DateFormatOption;
import com.braintribe.codec.marshaller.api.DateLocaleOption;
import com.braintribe.codec.marshaller.api.DecodingLenience;
import com.braintribe.codec.marshaller.api.EntityRecurrenceDepth;
import com.braintribe.codec.marshaller.api.GmDeserializationOptions;
import com.braintribe.codec.marshaller.api.GmSerializationOptions;
import com.braintribe.codec.marshaller.api.IdentityManagementMode;
import com.braintribe.codec.marshaller.api.IdentityManagementModeOption;
import com.braintribe.codec.marshaller.api.Marshaller;
import com.braintribe.codec.marshaller.api.MarshallerRegistry;
import com.braintribe.codec.marshaller.api.OutputPrettiness;
import com.braintribe.codec.marshaller.api.PropertyDeserializationTranslation;
import com.braintribe.codec.marshaller.api.PropertySerializationTranslation;
import com.braintribe.codec.marshaller.api.PropertyTypeInferenceOverride;
import com.braintribe.codec.marshaller.api.TypeExplicitness;
import com.braintribe.codec.marshaller.api.TypeExplicitnessOption;
import com.braintribe.codec.marshaller.common.BasicConfigurableMarshallerRegistry;
import com.braintribe.codec.marshaller.json.JsonStreamMarshaller;
import com.braintribe.codec.marshaller.url.UrlEncodingMarshaller;
import com.braintribe.exception.HttpException;
import com.braintribe.logging.Logger;
import com.braintribe.logging.Logger.LogLevel;
import com.braintribe.model.generic.GenericEntity;
import com.braintribe.model.generic.annotation.meta.Mandatory;
import com.braintribe.model.generic.eval.Evaluator;
import com.braintribe.model.generic.reflection.BaseType;
import com.braintribe.model.generic.reflection.EntityType;
import com.braintribe.model.generic.reflection.GenericModelType;
import com.braintribe.model.generic.reflection.Property;
import com.braintribe.gm.model.reason.Maybe;
import com.braintribe.gm.model.reason.Reason;
import com.braintribe.gm.model.reason.essential.ParseError;
import com.braintribe.model.processing.meta.cmd.CmdResolver;
import com.braintribe.model.processing.service.api.aspect.DomainIdAspect;
import com.braintribe.model.resource.Resource;
import com.braintribe.model.resource.api.MimeTypeRegistry;
import com.braintribe.model.service.api.ServiceRequest;
import com.braintribe.model.service.api.result.Neutral;
import com.braintribe.transport.http.DefaultHttpClientProvider;
import com.braintribe.transport.http.HttpClientProvider;
import com.braintribe.transport.http.ResponseEntityInputStream;
import com.braintribe.transport.http.util.HttpTools;
import com.braintribe.utils.IOTools;
import com.braintribe.utils.StringTools;
import com.braintribe.utils.collection.impl.AttributeContexts;
import com.braintribe.utils.lcd.StopWatch;
import com.braintribe.utils.stream.api.StreamPipe;
import com.braintribe.utils.stream.api.StreamPipeFactory;
import com.braintribe.web.multipart.api.FormDataWriter;
import com.braintribe.web.multipart.api.MutablePartHeader;
import com.braintribe.web.multipart.api.PartWriter;
import com.braintribe.web.multipart.impl.Multiparts;

import hiconic.rx.webapi.client.api.HttpClient;
import hiconic.rx.webapi.client.api.HttpClientException;
import hiconic.rx.webapi.client.api.HttpConstants;
import hiconic.rx.webapi.client.api.HttpDateFormatting;
import hiconic.rx.webapi.client.api.HttpErrorResponse;
import hiconic.rx.webapi.client.api.HttpMultipartFormData;
import hiconic.rx.webapi.client.api.HttpMultipartPart;
import hiconic.rx.webapi.client.api.HttpRequestContext;
import hiconic.rx.webapi.client.api.HttpResponse;
import hiconic.rx.webapi.client.api.HttpResponseBuilder;
import hiconic.rx.webapi.client.api.HttpResponseMapping;
import hiconic.rx.webapi.client.api.HttpResponseDecodingException;

public class GmHttpClient implements HttpClient, AutoCloseable {

	private static final Logger logger = Logger.getLogger(GmHttpClient.class);
	private static final int MAX_REASON_BODY_BYTES = 16 * 1024;
	private static final int MAX_ERROR_BODY_BYTES = 32 * 1024;

	private String baseUrl;
	protected HttpClientProvider httpClientProvider = new DefaultHttpClientProvider();
	private final Object clientMonitor = new Object();
	private volatile CloseableHttpClient client;
	private volatile boolean closed;
	private RequestConfig httpRequestConfig = RequestConfig.DEFAULT;
	private MarshallerRegistry marshallerRegistry = defaultMarshallerRegistry();
	private Credentials credentials = null;
	private Map<String, String> defaultHeaders = Collections.emptyMap();
	private final BaseType baseType = BaseType.INSTANCE;
	private LogLevel requestLogging;
	private LogLevel responseLogging;
	private Evaluator<ServiceRequest> evaluator;
	private StreamPipeFactory streamPipeFactory;
	private MimeTypeRegistry mimeTypeRegistry;
	private Function<String, CmdResolver> domainIdToCmdResolver;

	// ***************************************************************************************************
	// Setter
	// ***************************************************************************************************

	/**
	 * Default constructor (usually for IOC usage).
	 */
	public GmHttpClient() {
	}

	/**
	 * Convenience constructor (usually for standalone usage).
	 */
	public GmHttpClient(String baseUrl) {
		setBaseUrl(baseUrl);
	}

	// ***************************************************************************************************
	// Setter
	// ***************************************************************************************************

	@Configurable
	public void setMimeTypeRegistry(MimeTypeRegistry mimeTypeRegistry) {
		this.mimeTypeRegistry = mimeTypeRegistry;
	}

	@Configurable
	public void setDomainIdToCmdResolver(Function<String, CmdResolver> domainIdToCmdResolver) {
		this.domainIdToCmdResolver = domainIdToCmdResolver;
	}

	@Configurable
	public void setBaseUrl(String baseUrl) {
		if (!StringTools.isBlank(baseUrl)) {
			assertValidUri(baseUrl);
			this.baseUrl = baseUrl;
		}
	}

	@Configurable
	public void setHttpClientProvider(HttpClientProvider httpClientProvider) {
		this.httpClientProvider = httpClientProvider;
	}

	@Configurable
	public void setHttpRequestConfig(RequestConfig httpRequestConfig) {
		this.httpRequestConfig = httpRequestConfig;
	}

	@Configurable
	public void setMarshallerRegistry(MarshallerRegistry marshallerRegistry) {
		this.marshallerRegistry = marshallerRegistry;
	}

	@Configurable
	public void setCredentials(Credentials credentials) {
		this.credentials = credentials;
	}

	/**
	 * Static headers to be sent with every request, e.g. gateway credentials which identify the client beyond its TLS certificate. Headers of
	 * the individual request take precedence.
	 */
	@Configurable
	public void setDefaultHeaders(Map<String, String> defaultHeaders) {
		if (defaultHeaders == null || defaultHeaders.isEmpty()) {
			this.defaultHeaders = Collections.emptyMap();
			return;
		}

		defaultHeaders.forEach((name, value) -> {
			if (name == null || name.isBlank())
				throw new IllegalArgumentException("A default HTTP header name must not be null or blank.");
			if (value == null)
				throw new IllegalArgumentException("Default HTTP header '" + name + "' must not have a null value.");
		});

		this.defaultHeaders = Map.copyOf(defaultHeaders);
	}

	@Configurable
	public void setRequestLogging(LogLevel requestLogging) {
		this.requestLogging = requestLogging;
	}

	@Configurable
	public void setResponseLogging(LogLevel responseLogging) {
		this.responseLogging = responseLogging;
	}

	@Mandatory
	@Configurable
	public void setEvaluator(Evaluator<ServiceRequest> evaluator) {
		this.evaluator = evaluator;
	}

	@Mandatory
	@Configurable
	public void setStreamPipeFactory(StreamPipeFactory streamPipeFactory) {
		this.streamPipeFactory = streamPipeFactory;
	}

	// ***************************************************************************************************
	// RestClient
	// ***************************************************************************************************

	@Override
	public HttpResponse sendRequest(HttpRequestContext context) {
		StopWatch stopWatch = new StopWatch();

		RequestBuilder requestBuilder = requestBuilder(context);
		HttpUriRequest httpRequest = requestBuilder.build();

		URI requestUri = httpRequest.getURI();
		CloseableHttpClient httpClient = getClient();
		CloseableHttpResponse httpResponse = null;
		try {
			logger.trace(() -> "Sending rest request to: " + requestUri.toString());

			addBasicAuthorizationHeader(httpRequest);

			requestLogging(context, requestBuilder, requestUri);

			httpResponse = httpClient.execute(httpRequest);

			if (responseLogging != null) {
				logger.log(responseLogging, "Received response from " + requestUri.toString() + "\n" + summarizeResponse(httpResponse));
			}

			HttpResponseBuilder responseBuilder = HttpResponseBuilder.instance(context);

			Object responsePayload = null;
			GenericModelType responseType = null;
			int code = httpResponse.getStatusLine().getStatusCode();
			HttpResponseMapping responseMapping = context.responseMappingForCode(code);
			if (code == HttpURLConnection.HTTP_NO_CONTENT) {
				if (responseMapping != null)
					throw new HttpException(code, "Rest request responded with failure code: " + code);
				responseBuilder.payload(Neutral.NEUTRAL);
			} else {

				StreamPipe pipe = streamPipeFactory.newPipe(requestUri.toString());
				Marshaller responseMarshaller = null;
				String responseMimeType = null;
				String decodingFailure = null;
				Reason decodingReason = null;
				Throwable decodingCause = null;
				responseType = context.responseTypeForCode(code);
				ResponseBodyCapture responseBodyCapture = responseType == null && responseMapping == null ? null
						: new ResponseBodyCapture(MAX_ERROR_BODY_BYTES);

				try (OutputStream pipeOut = pipe.acquireOutputStream();
						InputStream in = new TeeInputStream(new ResponseEntityInputStream(httpResponse), pipeOut)) {
					InputStream contentIn = responseBodyCapture == null ? in : new TeeInputStream(in, responseBodyCapture, false);

					boolean isSuccessfulNeutralResponse = responseType == Neutral.T && context.wasSuccessful(code);
					responseMimeType = responseMapping != null ? responseMapping.bodyMimeType() : null;
					if (StringTools.isBlank(responseMimeType)) {
						Header contentType = httpResponse.getFirstHeader(HttpConstants.HTTP_HEADER_CONTENTTYPE);
						responseMimeType = contentType != null ? contentType.getValue() : null;
					}
					if (StringTools.isBlank(responseMimeType)) responseMimeType = context.produces();
					responseMarshaller = isSuccessfulNeutralResponse ? null : getMarshaller(responseMimeType);

					if (isSuccessfulNeutralResponse) {
						// A neutral result explicitly declares that no response representation is expected. Some APIs acknowledge
						// such commands with 200/201 and an empty body rather than 204. Do not feed that empty stream to a
						// marshaller: an empty stream is correctly not valid JSON (or XML).
						IOTools.consume(contentIn);
						responsePayload = Neutral.NEUTRAL;
					} else if (responseType != null && responseMarshaller != null) {

						String streamContentResponseResourceProperty = context.streamContentResponseResourceProperty();

						if (streamContentResponseResourceProperty != null) {
							EntityType<?> responseEntityType = (EntityType<?>) responseType;
							Property property = responseEntityType.findProperty(streamContentResponseResourceProperty);
							if (property == null || !Resource.T.isAssignableFrom(property.getType())) {
								streamContentResponseResourceProperty = null;
							}
						}

						if (streamContentResponseResourceProperty != null) {

							responseMarshaller = null;

							StreamPipe responsePipe = streamPipeFactory.newPipe("download-" + requestUri.toString());
							try (OutputStream responseBodyPipeOutputStream = responsePipe.acquireOutputStream()) {
								IOTools.transferBytes(contentIn, responseBodyPipeOutputStream);
							}

							Resource resource = Resource.createTransient(responsePipe::openInputStream);
							Optional.ofNullable(httpResponse.getFirstHeader("Content-Type")).ifPresent(h -> resource.setMimeType(h.getValue()));
							Optional.ofNullable(httpResponse.getFirstHeader("Content-Length"))
									.ifPresent(h -> resource.setFileSize(Long.parseLong(h.getValue())));
							Optional.ofNullable(httpResponse.getFirstHeader("Content-Disposition")).ifPresent(h -> {
								String disposition = h.getValue();
								String filename = disposition.replaceFirst("(?i)^.*filename=\"?([^\"]+)\"?.*$", "$1");
								resource.setName(filename);
							});
							if (resource.getName() == null && resource.getMimeType() != null) {
								String ext = "bin";
								if (mimeTypeRegistry != null) {
									ext = mimeTypeRegistry.getExtension(resource.getMimeType()).orElse(null);
									if (ext == null) {
										ext = "bin";
									}
								}
								resource.setName("content." + ext);
							}
							logger.debug(() -> "Created transient resource " + resource + " from response body.");

							EntityType<?> responseEntityType = (EntityType<?>) responseType;
							responsePayload = responseEntityType.create();
							responseEntityType.getProperty(streamContentResponseResourceProperty).set((GenericEntity) responsePayload, resource);

						} else {

							HttpDateFormatting dateFormatting = context.dateFormatting();

							GmDeserializationOptions options = //
									GmDeserializationOptions //
											.deriveDefaults() //
											.setInferredRootType(responseType) //
											.setDecodingLenience(new DecodingLenience(context.lenientResponseDecodingForCode(code))) //
											.set(PropertyTypeInferenceOverride.class, context::propertyTypeInference) //
											.set(PropertyDeserializationTranslation.class, context::responseBodyParameterTranslation) //
											.set(DateFormatOption.class, dateFormatting != null ? dateFormatting.getDateFormat() : null) //
											.set(DateDefaultZoneOption.class, dateFormatting != null ? dateFormatting.getDefaultZone() : null) //
											.set(DateLocaleOption.class, dateFormatting != null ? dateFormatting.getDefaultLocale() : null) //
											.set(CmdResolverOption.class, findCmdResolver()).build();

							try {
								// A marshaller owns its decoding view, but not the HTTP response stream. Some marshallers close their input
								// when decoding fails. Keep the response stream open so the remaining bytes can still be captured for the
								// modeled fallback reason.
								Maybe<Object> decoded = responseMarshaller.unmarshallReasoned(new NonClosingInputStream(contentIn), options);
								if (decoded.isSatisfied()) {
									responsePayload = decoded.get();
								} else {
									decodingReason = decoded.whyUnsatisfied();
									decodingFailure = decodingFailure(responseType, decodingReason);
								}
							} catch (Exception e) {
								decodingFailure = "Could not decode the HTTP response as " + responseType.getTypeSignature() + ": " + e.getMessage();
								decodingReason = ParseError.create(decodingFailure);
								decodingCause = e;
							}
							if (decodingReason != null) {
								try {
									IOTools.consume(contentIn);
								} catch (Exception captureFailure) {
									// Capturing the remaining response is diagnostic and must never replace the original decoding reason.
									decodingFailure += "; additionally failed to capture the remaining response body: " + captureFailure.getMessage();
									if (decodingCause != null) decodingCause.addSuppressed(captureFailure);
								}
								responsePayload = null;
								if (responseMapping == null) {
									HttpErrorResponse captured = new HttpErrorResponse(null, responseBodyCapture.text(MAX_REASON_BODY_BYTES), responseMimeType,
											responseType.getTypeSignature(), responseBodyCapture.size(),
											responseBodyCapture.size() > MAX_REASON_BODY_BYTES, decodingFailure, decodingReason);
									throw new HttpResponseDecodingException(code, captured, decodingCause);
								}
							}
							if (decodingFailure == null && responsePayload == null && responseType.isEntity()) {
								logger.debug("Got not payload from the client. Creating an empty " + responseType);
								responsePayload = ((EntityType<?>) responseType).create();
							}

						}
					} else {
						responsePayload = getResponseAsString(contentIn);
						responseBuilder.isGeneric();
					}

					if (responseMapping != null) {
						// A failed decoder already attempted to drain the response in its catch block. Do not read a second time:
						// if the source itself failed, another read would replace the modeled HTTP error with a generic client exception.
						if (decodingFailure == null) IOTools.consume(contentIn);
						String expectedType = responseType == null ? null : responseType.getTypeSignature();
						responsePayload = new HttpErrorResponse(responsePayload, responseBodyCapture.text(MAX_REASON_BODY_BYTES), responseMimeType,
								expectedType, responseBodyCapture.size(), responseBodyCapture.size() > MAX_REASON_BODY_BYTES, decodingFailure,
								decodingReason);
						HttpException ex = new HttpException(code, "Rest request responded with failure code: " + code);
						ex.withPayload(responsePayload);
						throw ex;
					}

					if (responsePayload == null && responseType == Neutral.T) {
						responseBuilder.payload(Neutral.NEUTRAL);
					} else {
						responseBuilder.payload(responsePayload);
						for (Header responseHeader : httpResponse.getAllHeaders()) {
							responseBuilder.addHeaderParameter(responseHeader.getName(), responseHeader.getValue());
						}
					}

				} finally {
					if (responseLogging != null) {
						final String content;
						if (responseMarshaller instanceof CharacterMarshaller) {
							try (InputStream pipeIn = pipe.openInputStream()) {
								content = com.braintribe.utils.IOTools.slurp(pipeIn, "UTF-8");
							}
						} else {
							content = "<binary>";
						}
						logger.log(responseLogging, () -> "Received body from " + requestUri + ": " + content);
					}
				}
			}

			HttpResponse response = responseBuilder.build();

			long elapsedTime = stopWatch.getElapsedTime();
			responseLogging(code, responsePayload, responseType, context, elapsedTime);

			return response;
		} catch (HttpException e) {
			throw e;
		} catch (HttpResponseDecodingException e) {
			throw e;
		} catch (Exception e) {
			throw new HttpClientException("Error while sending rest request to " + requestUri.toString() + ": " + e.getMessage(), e);
		} finally {
			HttpTools.consumeResponse(requestUri.toString(), httpResponse);
			HttpTools.closeResponseQuietly(requestUri.toString(), httpResponse);
			logger.trace(() -> "Finished rest request execution to: " + requestUri.toString());
		}
	}

	private CmdResolver findCmdResolver() {
		if (domainIdToCmdResolver == null)
			return null;

		String domainId = AttributeContexts.peek().findOrNull(DomainIdAspect.class);

		if (domainId == null)
			return null;

		return domainIdToCmdResolver.apply(domainId);
	}

	// ***************************************************************************************************
	// Helper
	// ***************************************************************************************************

	private void addBasicAuthorizationHeader(HttpUriRequest httpRequest) {
		if (this.credentials != null) {
			String encoded = Base64.getEncoder()
					.encodeToString((credentials.getUserPrincipal().getName() + ":" + credentials.getPassword()).getBytes(StandardCharsets.UTF_8));
			httpRequest.setHeader("Authorization", "Basic " + encoded);
		}
	}

	private static String summarizeResponse(org.apache.http.HttpResponse response) {
		if (response == null) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		StatusLine statusLine = response.getStatusLine();
		if (statusLine != null) {
			String statusLineString = BasicLineFormatter.INSTANCE.formatStatusLine(null, statusLine).toString();
			sb.append(statusLineString);
			sb.append('\n');
		}

		Header[] headers = response.getAllHeaders();
		if (headers != null) {
			for (Header h : headers) {
				if (h != null) {
					String headerString = BasicLineFormatter.INSTANCE.formatHeader(null, h).toString();
					sb.append(headerString);
					sb.append('\n');
				}
			}
		}
		if (sb.length() > 0) {
			sb.append('\n');
		}
		return sb.toString();
	}

	private String getResponseAsString(InputStream in) throws IOException {
		ByteArrayOutputStream os = new ByteArrayOutputStream();
		IOTools.pump(in, os);
		return os.toString();
	}

	private static final class ResponseBodyCapture extends OutputStream {
		private final ByteArrayOutputStream bytes;
		private final int limit;
		private long size;

		private ResponseBodyCapture(int limit) {
			this.limit = limit;
			this.bytes = new ByteArrayOutputStream(Math.min(limit, 4096));
		}

		@Override
		public void write(int value) {
			if (size < limit) bytes.write(value);
			size++;
		}

		@Override
		public void write(byte[] buffer, int offset, int length) {
			int retained = (int) Math.min(length, Math.max(0, limit - size));
			if (retained > 0) bytes.write(buffer, offset, retained);
			size += length;
		}

		private String text() { return text(limit); }
		private String text(int requestedLimit) {
			byte[] content = bytes.toByteArray();
			return new String(content, 0, Math.min(content.length, requestedLimit), StandardCharsets.UTF_8);
		}
		private long size() { return size; }
		private boolean truncated() { return size > limit; }
	}

	/** Prevents a response decoder from taking ownership of the underlying HTTP response stream. */
	private static final class NonClosingInputStream extends FilterInputStream {
		private NonClosingInputStream(InputStream delegate) {
			super(delegate);
		}

		@Override
		public void close() {
			// The surrounding response-processing scope owns and closes the delegate.
		}
	}

	private RequestBuilder requestBuilder(HttpRequestContext context) {
		//@formatter:off
		RequestBuilder requestBuilder = 
				RequestBuilder
				.create(context.requestMethod())
				.setConfig(this.httpRequestConfig)
				.setUri(buildUri(context));
		//@formatter:on

		context.headerParameters().forEach(p -> requestBuilder.addHeader(p.getName(), p.getValue()));

		// headers of the individual request take precedence over the client's statically configured ones
		defaultHeaders.forEach((name, value) -> {
			if (requestBuilder.getFirstHeader(name) == null) {
				requestBuilder.addHeader(name, value);
			}
		});

		if (requestBuilder.getFirstHeader(HttpConstants.HTTP_HEADER_ACCEPT) == null) {
			requestBuilder.addHeader(HttpConstants.HTTP_HEADER_ACCEPT, context.produces());
		}
		if (requestBuilder.getFirstHeader(HttpConstants.HTTP_HEADER_CONTENTTYPE) == null) {
			requestBuilder.addHeader(HttpConstants.HTTP_HEADER_CONTENTTYPE, context.consumes());
		}

		Object payload = context.payload();
		HttpMultipartFormData multipartFormData = context.multipartFormData();
		if (payload != null || multipartFormData != null) {

			final HttpEntity body;
			if (multipartFormData != null) {
				String boundary = Multiparts.generateBoundary();
				body = new MultipartFormDataHttpEntity(context, multipartFormData, boundary);
				requestBuilder.setHeader(HttpConstants.HTTP_HEADER_CONTENTTYPE, "multipart/form-data; boundary=" + boundary);
			} else if (payload instanceof Resource && context.streamResourceContent()) {

				Resource resource = (Resource) payload;
				body = new ResourceHttpEntity(resource, evaluator);

				String mimeType = resource.getMimeType();
				if (!StringTools.isBlank(mimeType)) {
					requestBuilder.addHeader(HttpConstants.HTTP_HEADER_CONTENTTYPE, mimeType);
				}

			} else {

				ByteArrayOutputStream os = new ByteArrayOutputStream();
				Marshaller bodyMarshaller = getMarshaller(context.consumes());
				GmSerializationOptions options = getMarshallingOptions(context, payload);
				bodyMarshaller.marshall(os, payload, options);
				byte[] byteArray = os.toByteArray();

				logger.trace(() -> "Request body: " + new String(byteArray));

				body = new ByteArrayEntity(byteArray);

			}
			requestBuilder.setEntity(body);

		} else if (HttpConstants.HTTP_METHOD_POST.equals(context.requestMethod()) || HttpConstants.HTTP_METHOD_PUT.equals(context.requestMethod())) {
			requestBuilder.addHeader("Content-Length", String.valueOf(0));
		}

		return requestBuilder;
	}

	private class MultipartFormDataHttpEntity extends AbstractHttpEntity {
		private final HttpRequestContext context;
		private final HttpMultipartFormData formData;
		private final String boundary;

		private MultipartFormDataHttpEntity(HttpRequestContext context, HttpMultipartFormData formData, String boundary) {
			this.context = context;
			this.formData = formData;
			this.boundary = boundary;
		}

		@Override public boolean isRepeatable() { return true; }
		@Override public long getContentLength() { return -1; }
		@Override public boolean isStreaming() { return true; }

		@Override
		public InputStream getContent() throws IOException {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			writeTo(out);
			return new ByteArrayInputStream(out.toByteArray());
		}

		@Override
		public void writeTo(OutputStream outstream) throws IOException {
			try (FormDataWriter writer = Multiparts.formDataWriter(outstream, boundary)) {
				writeRequestPart(writer);
				for (HttpMultipartPart part : formData.getParts())
					writePart(writer, part);
			} catch (IOException e) {
				throw e;
			} catch (Exception e) {
				throw new IOException("Error while writing multipart form-data request", e);
			}
		}

		private void writeRequestPart(FormDataWriter writer) throws Exception {
			if (StringTools.isBlank(formData.getRequestPartName()))
				return;
			MutablePartHeader header = Multiparts.newPartHeader().setName(formData.getRequestPartName())
					.setContentType(formData.getRequestPartMimeType());
			PartWriter partWriter = writer.openPart(header);
			try (OutputStream out = partWriter.outputStream()) {
				getMarshaller(formData.getRequestPartMimeType()).marshall(out, context.payload(),
						getMarshallingOptions(context, context.payload()));
			}
		}

		private void writePart(FormDataWriter writer, HttpMultipartPart part) throws Exception {
			MutablePartHeader header = Multiparts.newPartHeader().setName(part.getName());
			part.getHeaders().forEach(header::setHeader);
			if (!StringTools.isBlank(part.getFileName()))
				header.setFileName(part.getFileName());
			String mimeType = resolvePartMimeType(part);
			header.setContentType(mimeType);

			PartWriter partWriter = writer.openPart(header);
			try (OutputStream out = partWriter.outputStream()) {
				switch (part.getKind()) {
				case RESOURCE:
					if (!(part.getContent() instanceof Resource))
						throw new IllegalArgumentException("RESOURCE multipart content must be a Resource, but was " + typeName(part.getContent()));
					new ResourceHttpEntity((Resource) part.getContent(), evaluator).writeTo(out);
					break;
				case TEXT:
					out.write(String.valueOf(part.getContent() == null ? "" : part.getContent()).getBytes(StandardCharsets.UTF_8));
					break;
				case MARSHALLED:
					getMarshaller(mimeType).marshall(out, part.getContent(), getMarshallingOptions(context, part.getContent(), null));
					break;
				default:
					throw new IllegalArgumentException("Unsupported multipart part kind: " + part.getKind());
				}
			}
		}

		private String resolvePartMimeType(HttpMultipartPart part) {
			if (!StringTools.isBlank(part.getMimeType())) return part.getMimeType();
			return switch (part.getKind()) {
				case RESOURCE -> "application/octet-stream";
				case TEXT -> "text/plain; charset=UTF-8";
				case MARSHALLED -> "application/json";
			};
		}

		private String typeName(Object value) { return value == null ? "null" : value.getClass().getName(); }
	}

	private GmSerializationOptions getMarshallingOptions(HttpRequestContext context, Object payload) {
		return getMarshallingOptions(context, payload, context.payloadType());
	}

	private GmSerializationOptions getMarshallingOptions(HttpRequestContext context, Object payload, GenericModelType configuredRootType) {
		GmSerializationOptions marshallingOptions = context.payloadMarshallingOptions();

		if (marshallingOptions == null) {
			GenericModelType rootType = configuredRootType != null ? configuredRootType : payload == null ? baseType : baseType.getActualType(payload);

			HttpDateFormatting dateFormatting = context.dateFormatting();
			if (requestLogging != null && logger.isLevelEnabled(requestLogging)) {
				if (dateFormatting != null) {
					logger.log(requestLogging, "Outgoing date formatting: Format: " + dateFormatting.getDateFormat() + ", Default Zone: "
							+ dateFormatting.getDefaultZone() + ", Default Locale: " + dateFormatting.getDefaultLocale());
				} else {
					logger.log(requestLogging, "No outgoing date formatting");
				}
			}

			marshallingOptions = GmSerializationOptions.deriveDefaults() //
					.set(EntityRecurrenceDepth.class, -1) //
					.set(TypeExplicitnessOption.class, TypeExplicitness.never) //
					.set(IdentityManagementModeOption.class, IdentityManagementMode.off) //
					.set(PropertySerializationTranslation.class, context::requestBodyParameterTranslation) //
					.writeAbsenceInformation(false) //
					.writeEmptyProperties(false) //
					.set(DateDefaultZoneOption.class, dateFormatting != null ? dateFormatting.getDefaultZone() : null) //
					.set(DateFormatOption.class, dateFormatting != null ? dateFormatting.getDateFormat() : null) //
					.set(DateLocaleOption.class, dateFormatting != null ? dateFormatting.getDefaultLocale() : null) //
					.inferredRootType(rootType) //
					.build(); //
		}

		return marshallingOptions;
	}

	private URI buildUri(HttpRequestContext context) {
		String requestUri = buildBaseUri(context);
		try {
			URIBuilder uriBuilder = new URIBuilder(requestUri);

			context.queryParameters().forEach(p -> uriBuilder.addParameter(p.getName(), p.getValue()));

			return uriBuilder.build();
		} catch (URISyntaxException e) {
			throw new HttpClientException("Incorrect URL syntax for rest request to: " + requestUri, e);
		}
	}

	private String buildBaseUri(HttpRequestContext restContext) {
		String baseUri = this.baseUrl;
		String requestPath = restContext.requestPath();
		if (!StringTools.isBlank(requestPath)) {
			if (StringTools.isBlank(this.baseUrl)) {
				baseUri = requestPath;
			} else {
				baseUri = ensureTrailingSlash(this.baseUrl) + removeStartingSlash(restContext.requestPath());
			}
		}
		if (StringTools.isBlank(baseUri)) {
			throw new IllegalStateException("Neither the base URL nor a request path is set for context: " + restContext);
		}
		return baseUri;
	}

	private void assertValidUri(String uri) {
		if (!validateUri(uri)) {
			throw new HttpClientException("Malfromed URL provided: " + uri);
		}
	}
	private boolean validateUri(String uri) {
		try {
			URI.create(uri);
			return true;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	private String ensureTrailingSlash(String text) {
		return (!text.endsWith("/")) ? text + "/" : text;
	}

	private String removeStartingSlash(String text) {
		return (text.startsWith("/")) ? text.substring(1) : text;
	}

	private CloseableHttpClient getClient() {
		CloseableHttpClient current = client;
		if (current == null) {
			synchronized (clientMonitor) {
				if (closed)
					throw new IllegalStateException("HTTP client is closed.");
				current = client;
				if (current == null) {
					try {
						if (credentials != null) {
							CredentialsProvider credentialsProvider = new BasicCredentialsProvider();
							credentialsProvider.setCredentials(AuthScope.ANY, credentials);
							current = httpClientProvider.provideClientBuilder().setDefaultCredentialsProvider(credentialsProvider).build();
						} else {
							current = httpClientProvider.provideHttpClient();
						}
					} catch (Exception e) {
						throw new RuntimeException("Could not create HTTP client.", e);
					}
					client = current;
				}
			}
		}
		if (closed)
			throw new IllegalStateException("HTTP client is closed.");
		return current;
	}

	@Override
	public void close() throws IOException {
		synchronized (clientMonitor) {
			if (closed)
				return;
			closed = true;
			CloseableHttpClient current = client;
			client = null;
			if (current != null)
				current.close();
		}
	}

	private Marshaller getMarshaller(String mimeType) {
		Objects.requireNonNull(mimeType, "RequestContext mimeType cannot be null.");
		String normalizedMimeType = normalizeMimeType(mimeType);
		Marshaller marshaller = marshallerRegistry.getMarshaller(normalizedMimeType);
		if (marshaller == null && normalizedMimeType.endsWith("+json"))
			marshaller = marshallerRegistry.getMarshaller("application/json");
		return Objects.requireNonNull(marshaller, "No marshaller found for mime type: " + mimeType);
	}

	private static String decodingFailure(GenericModelType responseType, Reason reason) {
		String detail = reason == null ? null : reason.getText();
		return "Could not decode the HTTP response as " + responseType.getTypeSignature()
				+ (StringTools.isBlank(detail) ? "" : ": " + detail);
	}

	private static String normalizeMimeType(String mimeType) {
		int parameterSeparator = mimeType.indexOf(';');
		return (parameterSeparator < 0 ? mimeType : mimeType.substring(0, parameterSeparator)).trim().toLowerCase(Locale.ROOT);
	}

	private static BasicConfigurableMarshallerRegistry defaultMarshallerRegistry() {
		BasicConfigurableMarshallerRegistry marshallerRegistry = new BasicConfigurableMarshallerRegistry();
		marshallerRegistry.registerMarshaller("application/json", new JsonStreamMarshaller());
		marshallerRegistry.registerMarshaller("application/x-www-form-urlencoded", new UrlEncodingMarshaller());
		return marshallerRegistry;
	}

	// ***************************************************************************************************
	// Custom logging
	// ***************************************************************************************************

	private void requestLogging(HttpRequestContext context, RequestBuilder requestBuilder, URI requestUri) {
		if (requestLogging != null) {
			logger.log(requestLogging, () -> {

				StringBuilder sb = new StringBuilder();
				sb.append("HTTP Request:\n URI: '");
				sb.append(requestUri);
				sb.append("'\n requestPath: '");
				sb.append(context.requestPath());
				sb.append("'\n requestMethod: '");
				sb.append(context.requestMethod());
				sb.append("'\n headerParameters: '");
				sb.append(context.headerParameters().map(a -> a.getName() + ":" + a.getValue()).collect(Collectors.joining(",")));
				sb.append("'\n queryParameters: '");
				sb.append(context.queryParameters().map(a -> a.getName() + ":" + a.getValue()).collect(Collectors.joining(",")));
				sb.append("'\n consumes: '");
				sb.append(context.consumes());
				sb.append("'\n produces: '");
				sb.append(context.produces());

				if (credentials != null) {
					sb.append("'\n user: '");
					sb.append(credentials.getUserPrincipal().getName());
				}

				Object payload = context.payload();
				if (payload != null) {
					sb.append("'\n requestPayload: '");
					sb.append(payload.toString());
				}

				sb.append("'\n requestPayloadAsString: '");
				HttpEntity entity = requestBuilder.getEntity();
				if (entity != null && !(entity instanceof ResourceHttpEntity) && !(entity instanceof MultipartFormDataHttpEntity)) {
					try {
						String body = EntityUtils.toString(entity);
						sb.append(body);
					} catch (Exception e) {
						logger.warn(() -> "Could not stringify HTTP client body for logging - ignore and continue");
					}
				}
				return sb.toString();
			});
		}
	}

	private void responseLogging(int code, Object responsePayload, GenericModelType responseType, HttpRequestContext context, long duration) {
		if (responseLogging != null) {
			if (logger.isLevelEnabled(responseLogging)) {
				StringBuilder sb = new StringBuilder();
				if (responseType != null) {
					sb.append("HTTP Reponse: \n responseType: '");
					sb.append(responseType.getTypeSignature());
				}
				sb.append("'\n code: '");
				sb.append(code);
				if (responsePayload != null) {
					sb.append("'\n responsePayload: '");
					sb.append(responsePayload);

					// TODO: not sure if this check is really necessary
					if (responsePayload instanceof GenericEntity) {
						ByteArrayOutputStream os = new ByteArrayOutputStream();
						Marshaller bodyMarshaller = getMarshaller(context.produces());
						GmSerializationOptions options = GmSerializationOptions.deriveDefaults().outputPrettiness(OutputPrettiness.mid).build();
						bodyMarshaller.marshall(os, responsePayload, options);

						String responsePayloadAsString = new String(os.toByteArray(), Charset.defaultCharset());

						sb.append("'\n responsePayloadString: '");
						sb.append(responsePayloadAsString);
					}
				}
				sb.append("'\n duration: '");
				sb.append(duration);
				sb.append("ms'");

				String responseAsString = sb.toString();
				logger.log(responseLogging, responseAsString);
			}
		}
	}

}
