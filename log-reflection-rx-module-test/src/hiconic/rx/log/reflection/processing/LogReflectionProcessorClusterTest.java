package hiconic.rx.log.reflection.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.Test;

import com.braintribe.model.generic.eval.AbstractEvalContext;
import com.braintribe.model.generic.eval.EvalContext;
import com.braintribe.model.generic.eval.EvalException;
import com.braintribe.model.generic.eval.Evaluator;
import com.braintribe.model.processing.service.common.context.UserSessionAspect;
import com.braintribe.model.processing.service.commons.StandardServiceRequestContextBuilder;
import com.braintribe.model.resource.Resource;
import com.braintribe.model.service.api.InstanceId;
import com.braintribe.model.service.api.MulticastRequest;
import com.braintribe.model.service.api.NoRequestSummary;
import com.braintribe.model.service.api.ServiceRequest;
import com.braintribe.model.service.api.UnicastRequest;
import com.braintribe.model.service.api.result.MulticastResponse;
import com.braintribe.model.service.api.result.ResponseEnvelope;
import com.braintribe.model.service.api.result.Failure;
import com.braintribe.model.usersession.UserSession;
import com.braintribe.processing.async.api.AsyncCallback;

import hiconic.rx.log.reflection.model.LogOrigin;
import hiconic.rx.log.reflection.model.LogReflectionCapabilities;
import hiconic.rx.log.reflection.model.LogBundleFormat;
import hiconic.rx.log.reflection.model.LogBundleLayout;
import hiconic.rx.log.reflection.model.LogBundleScope;
import hiconic.rx.log.reflection.model.LogRecord;
import hiconic.rx.log.reflection.model.LogTarget;
import hiconic.rx.log.reflection.model.api.CreateLocalLogBundle;
import hiconic.rx.log.reflection.model.api.CreateLogBundle;
import hiconic.rx.log.reflection.model.api.GetLogReflectionCapabilities;
import hiconic.rx.log.reflection.model.api.ListLocalLogStreams;
import hiconic.rx.log.reflection.model.api.ListLogStreams;
import hiconic.rx.log.reflection.model.api.LogRecordPage;
import hiconic.rx.log.reflection.model.api.LogStreams;
import hiconic.rx.log.reflection.model.api.QueryLocalLogRecords;
import hiconic.rx.log.reflection.model.api.QueryLogRecords;
import hiconic.rx.log.reflection.model.configuration.LogReflectionConfiguration;
import hiconic.rx.module.api.auth.RoleAuthorization;

public class LogReflectionProcessorClusterTest {
	@Test
	public void configurationDefaultsMakeManagersReaders() {
		LogReflectionConfiguration configuration = LogReflectionConfiguration.T.create();
		assertThat(configuration.getReaderRoles()).containsExactlyInAnyOrder("log-reflection-reader", "log-reflection-manager");
		assertThat(configuration.getManagerRoles()).containsExactly("log-reflection-manager");
		assertThat(configuration.getTailPollIntervalMillis()).isEqualTo(1_000);
	}

	@Test
	public void reportsAnonymousAndRoleSpecificCapabilities() {
		GetLogReflectionCapabilities request = GetLogReflectionCapabilities.T.create();

		LogReflectionCapabilities anonymous = (LogReflectionCapabilities) processor(failingEvaluator(), Set.of()).process(context(), request);
		assertThat(anonymous.getAuthenticated()).isFalse();
		assertThat(anonymous.getCanRead()).isFalse();
		assertThat(anonymous.getCanManageLevels()).isFalse();

		LogReflectionCapabilities reader = (LogReflectionCapabilities) processor(failingEvaluator(), Set.of("log-reflection-reader"))
				.process(context("log-reflection-reader"), request);
		assertThat(reader.getAuthenticated()).isTrue();
		assertThat(reader.getCanRead()).isTrue();
		assertThat(reader.getCanManageLevels()).isFalse();

		LogReflectionCapabilities manager = (LogReflectionCapabilities) processor(failingEvaluator(), Set.of("log-reflection-manager"))
				.process(context("log-reflection-manager"), request);
		assertThat(manager.getAuthenticated()).isTrue();
		assertThat(manager.getCanManageLevels()).isTrue();
	}
	@Test
	public void usesUnicastWithLocalPayloadForAnExactRemoteNode() {
		AtomicReference<ServiceRequest> dispatched = new AtomicReference<>();
		LogStreams expected = LogStreams.T.create();
		expected.setStreams(List.of());

		Evaluator<ServiceRequest> evaluator = evaluator(request -> {
			dispatched.set(request);
			return expected;
		});

		ListLogStreams request = ListLogStreams.T.create();
		request.setTarget(target("logs-app", "node-2"));

		LogStreams actual = (LogStreams) processor(evaluator).process(context("log-reflection-reader"), request);

		assertThat(actual).isSameAs(expected);
		assertThat(dispatched.get()).isInstanceOf(UnicastRequest.class);
		UnicastRequest unicast = (UnicastRequest) dispatched.get();
		assertThat(unicast.getAddressee().stringify()).isEqualTo("logs-app@node-2");
		assertThat(unicast.getServiceRequest()).isInstanceOf(ListLocalLogStreams.class);
	}

	@Test
	public void multicastsLocalQueryAndMergesNodeResults() {
		AtomicReference<MulticastRequest> dispatched = new AtomicReference<>();
		MulticastResponse multicastResponse = MulticastResponse.T.create();
		multicastResponse.getResponses().put(InstanceId.of("node-1", "logs-app"), envelope(page("logs-app", "node-1", 200, "later", "c1")));
		multicastResponse.getResponses().put(InstanceId.of("node-2", "logs-app"), envelope(page("logs-app", "node-2", 100, "earlier", "c2")));

		Evaluator<ServiceRequest> evaluator = evaluator(request -> {
			dispatched.set((MulticastRequest) request);
			return multicastResponse;
		});

		QueryLogRecords request = QueryLogRecords.T.create();
		request.setTarget(target("logs-app", null));
		request.setStreamId("structured-live");
		request.setLimit(20);

		LogRecordPage result = (LogRecordPage) processor(evaluator).process(context("log-reflection-reader"), request);

		assertThat(dispatched.get().getAddressee().stringify()).isEqualTo("logs-app@<undefined>");
		assertThat(dispatched.get().getServiceRequest()).isInstanceOf(QueryLocalLogRecords.class);
		assertThat(dispatched.get().getServiceRequest()).isInstanceOf(NoRequestSummary.class);
		assertThat(result.getRecords()).extracting(LogRecord::getMessage).containsExactly("earlier", "later");
		assertThat(LogClusterSupport.decodeCursor(result.getNextCursor()))
				.containsEntry("logs-app@node-1", "c1")
				.containsEntry("logs-app@node-2", "c2");
	}

	@Test
	public void multicastsAcrossApplicationsWhenApplicationIsWildcarded() {
		AtomicReference<MulticastRequest> dispatched = new AtomicReference<>();
		MulticastResponse multicastResponse = MulticastResponse.T.create();

		Evaluator<ServiceRequest> evaluator = evaluator(request -> {
			dispatched.set((MulticastRequest) request);
			return multicastResponse;
		});

		ListLogStreams request = ListLogStreams.T.create();
		request.setTarget(target("*", "node-2"));

		processor(evaluator).process(context("log-reflection-reader"), request);

		assertThat(dispatched.get().getAddressee().stringify()).isEqualTo("*@node-2");
		assertThat(dispatched.get().getServiceRequest()).isInstanceOf(ListLocalLogStreams.class);
	}

	@Test
	public void multicastsLocalRawBundlesAndCombinesTheirResources() throws Exception {
		AtomicReference<MulticastRequest> dispatched = new AtomicReference<>();
		MulticastResponse multicastResponse = MulticastResponse.T.create();
		multicastResponse.getResponses().put(InstanceId.of("node-1", "logs-app"),
				envelope(zipResource(Map.of(
						"application_node-1.log", "node one\n",
						"__merged__/application_merged.log", "node one\n",
						"__merged__/application_merged.jsonl", "{\"message\":\"one\"}\n"))));
		multicastResponse.getResponses().put(InstanceId.of("node-2", "logs-app"),
				envelope(zipResource(Map.of(
						"application_node-2.log", "node two\n",
						"__merged__/application_merged.log", "node two\n",
						"__merged__/application_merged.jsonl", "{\"message\":\"two\"}\n"))));

		Evaluator<ServiceRequest> evaluator = evaluator(request -> {
			dispatched.set((MulticastRequest) request);
			return multicastResponse;
		});

		CreateLogBundle request = CreateLogBundle.T.create();
		request.setTarget(target("logs-app", null));
		request.setStreamIds(Set.of("appender:application"));
		request.setScope(LogBundleScope.CUSTOM_RANGE);
		request.setLayouts(Set.of(LogBundleLayout.SEPARATE, LogBundleLayout.MERGED));
		request.setFormats(Set.of(LogBundleFormat.NATURAL, LogBundleFormat.CANONICAL_JSONL));
		request.setFrom(new Date(100));
		request.setTo(new Date(200));

		Resource result = (Resource) processor(evaluator).process(context("log-reflection-reader"), request);
		Map<String, String> entries = new LinkedHashMap<>();
		try (ZipInputStream zip = new ZipInputStream(result.openStream())) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
		}

		assertThat(dispatched.get().getAddressee().stringify()).isEqualTo("logs-app@<undefined>");
		assertThat(dispatched.get().getServiceRequest()).isInstanceOf(CreateLocalLogBundle.class);
		CreateLocalLogBundle local = (CreateLocalLogBundle) dispatched.get().getServiceRequest();
		assertThat(local.getStreamIds()).containsExactly("appender:application");
		assertThat(local.getScope()).isEqualTo(LogBundleScope.CUSTOM_RANGE);
		assertThat(local.getLayouts()).containsExactlyInAnyOrder(LogBundleLayout.SEPARATE, LogBundleLayout.MERGED);
		assertThat(local.getFormats()).containsExactlyInAnyOrder(LogBundleFormat.NATURAL, LogBundleFormat.CANONICAL_JSONL);
		assertThat(local.getFrom()).isEqualTo(new Date(100));
		assertThat(local.getTo()).isEqualTo(new Date(200));
		assertThat(entries.keySet()).containsExactlyInAnyOrder(
				"application_node-1.log", "application_node-2.log", "application_merged.log",
				"application_merged.jsonl", "manifest.json");
		assertThat(entries.get("application_merged.log")).isEqualTo(
				"#1 node one\n#2 node two\n");
		assertThat(entries.get("application_merged.jsonl")).isEqualTo(
				"{\"message\":\"one\",\"node\":\"#1\"}\n{\"message\":\"two\",\"node\":\"#2\"}\n");
		assertThat(entries.get("manifest.json"))
				.contains("{\"index\": 1, \"origin\": \"logs-app@node-1\"}")
				.contains("{\"index\": 2, \"origin\": \"logs-app@node-2\"}");
	}

	@Test
	public void mergedClusterBundleOrdersWholeRecordsChronologicallyAcrossNodes() throws Exception {
		Resource nodeOne = zipResource(Map.of(
				"__merged__/application_merged.log", """
						2026-11-26T11:22:06.210+0000 INFO node-one-start
						node-one continuation
						2026-11-26T13:04:36.000+0000 INFO node-one-end
						""",
				"__merged__/application_merged.jsonl", """
						{"timestamp":"2026-11-26T11:22:06.210Z","message":"node-one-start"}
						{"timestamp":"2026-11-26T13:04:36Z","message":"node-one-end"}
						"""));
		Resource nodeTwo = zipResource(Map.of(
				"__merged__/application_merged.log", """
						2026-11-26T10:45:45.307+0000 INFO node-two-start
						2026-11-26T12:00:00.000+0000 ERROR node-two-failure
						java.lang.IllegalStateException: detail
						2026-11-26T13:04:36.000+0000 INFO node-two-end
						""",
				"__merged__/application_merged.jsonl", """
						{"timestamp":"2026-11-26T10:45:45.307Z","message":"node-two-start"}
						{"timestamp":"2026-11-26T12:00:00Z","message":"node-two-failure","throwable":"detail"}
						{"timestamp":"2026-11-26T13:04:36Z","message":"node-two-end"}
						"""));

		Resource result = new LogBundleWriter().combine(Map.of(
				"logs-app@node-1", nodeOne,
				"logs-app@node-2", nodeTwo), Map.of(), "logs-app");
		Map<String, String> entries = new LinkedHashMap<>();
		try (ZipInputStream zip = new ZipInputStream(result.openStream())) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
		}

		assertThat(entries.get("application_merged.log")).isEqualTo("""
				#2 2026-11-26T10:45:45.307+0000 INFO node-two-start
				#1 2026-11-26T11:22:06.210+0000 INFO node-one-start
				#1 node-one continuation
				#2 2026-11-26T12:00:00.000+0000 ERROR node-two-failure
				#2 java.lang.IllegalStateException: detail
				#1 2026-11-26T13:04:36.000+0000 INFO node-one-end
				#2 2026-11-26T13:04:36.000+0000 INFO node-two-end
				""");
		assertThat(entries.get("application_merged.jsonl").lines()).containsExactly(
				"{\"timestamp\":\"2026-11-26T10:45:45.307Z\",\"message\":\"node-two-start\",\"node\":\"#2\"}",
				"{\"timestamp\":\"2026-11-26T11:22:06.210Z\",\"message\":\"node-one-start\",\"node\":\"#1\"}",
				"{\"timestamp\":\"2026-11-26T12:00:00Z\",\"message\":\"node-two-failure\",\"throwable\":\"detail\",\"node\":\"#2\"}",
				"{\"timestamp\":\"2026-11-26T13:04:36Z\",\"message\":\"node-one-end\",\"node\":\"#1\"}",
				"{\"timestamp\":\"2026-11-26T13:04:36Z\",\"message\":\"node-two-end\",\"node\":\"#2\"}");
	}

	@Test
	public void rejectsIncompleteClusterBundlesInsteadOfReturningPartialSuccess() {
		MulticastResponse multicastResponse = MulticastResponse.T.create();
		multicastResponse.getResponses().put(InstanceId.of("node-1", "logs-app"),
				envelope(zipResource(Map.of("application_node-1.log", "node one\n"))));
		Failure failure = Failure.T.create();
		failure.setType("Timeout");
		failure.setMessage("node did not answer");
		multicastResponse.getResponses().put(InstanceId.of("node-2", "logs-app"), failure);

		CreateLogBundle request = CreateLogBundle.T.create();
		request.setTarget(target("logs-app", null));
		request.setStreamIds(Set.of("appender:application"));
		request.setScope(LogBundleScope.ALL);

		assertThatThrownBy(() -> processor(evaluator(ignored -> multicastResponse))
				.process(context("log-reflection-reader"), request))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("complete log bundle")
				.hasMessageContaining("logs-app@node-2")
				.hasMessageContaining("Timeout: node did not answer");
	}

	private static LogReflectionProcessor processor(Evaluator<ServiceRequest> systemEvaluator) {
		return processor(systemEvaluator, Set.of());
	}

	private static LogReflectionProcessor processor(Evaluator<ServiceRequest> systemEvaluator, Set<String> effectiveRoles) {
		LogReflectionProcessor processor = new LogReflectionProcessor();
		processor.setInstanceId(InstanceId.of("node-1", "logs-app"));
		processor.setSystemEvaluator(systemEvaluator);
		processor.setBundleWriter(new LogBundleWriter());
		processor.setReaderRoles(Set.of("log-reflection-reader", "log-reflection-manager"));
		processor.setManagerRoles(Set.of("log-reflection-manager"));
		processor.setRoleAuthorization(new ContextRoleAuthorization(effectiveRoles));
		return processor;
	}

	private record ContextRoleAuthorization(Set<String> effectiveRoles) implements RoleAuthorization {
		@Override public boolean securityActive() { return true; }

		@Override public boolean hasRole(String role) { return effectiveRoles().contains(role); }

		@Override public boolean hasAnyRole(java.util.Collection<String> roles) {
			return roles != null && roles.stream().anyMatch(this::hasRole);
		}

		@Override public boolean hasAllRoles(java.util.Collection<String> roles) {
			return roles != null && !roles.isEmpty() && roles.stream().allMatch(this::hasRole);
		}

		@Override public Set<String> adminRoles() { return Set.of(); }
	}

	private static com.braintribe.model.processing.service.api.ServiceRequestContext context(String... roles) {
		StandardServiceRequestContextBuilder builder = new StandardServiceRequestContextBuilder(failingEvaluator());
		if (roles.length > 0) {
			UserSession session = UserSession.T.create();
			session.setEffectiveRoles(Set.of(roles));
			builder.set(UserSessionAspect.class, session);
		}
		return builder.build();
	}

	private static Resource zipResource(Map<String, String> contents) {
		try {
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(output)) {
				for (Map.Entry<String, String> entry : contents.entrySet()) {
					zip.putNextEntry(new ZipEntry(entry.getKey()));
					zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
					zip.closeEntry();
				}
			}
			byte[] bytes = output.toByteArray();
			Resource resource = Resource.createTransient(() -> new ByteArrayInputStream(bytes));
			resource.setName("node.zip");
			resource.setMimeType("application/zip");
			return resource;
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private static Evaluator<ServiceRequest> failingEvaluator() {
		return evaluator(request -> {
			throw new AssertionError("Cluster envelopes must be evaluated with the system evaluator");
		});
	}

	private static LogTarget target(String applicationId, String nodeId) {
		LogTarget target = LogTarget.T.create();
		target.setApplicationId(applicationId);
		target.setNodeId(nodeId);
		return target;
	}

	private static LogRecordPage page(String applicationId, String nodeId, long timestamp, String message, String cursor) {
		LogOrigin origin = LogOrigin.T.create();
		origin.setApplicationId(applicationId);
		origin.setNodeId(nodeId);
		LogRecord record = LogRecord.T.create();
		record.setOrigin(origin);
		record.setTimestamp(new Date(timestamp));
		record.setMessage(message);

		LogRecordPage page = LogRecordPage.T.create();
		page.setRecords(List.of(record));
		page.setNextCursor(cursor);
		page.setObservedProperties(Set.of());
		return page;
	}

	private static ResponseEnvelope envelope(Object value) {
		ResponseEnvelope envelope = ResponseEnvelope.T.create();
		envelope.setResult(value);
		return envelope;
	}

	private static Evaluator<ServiceRequest> evaluator(Function<ServiceRequest, Object> responder) {
		return new Evaluator<>() {
			@Override
			@SuppressWarnings("unchecked")
			public <T> EvalContext<T> eval(ServiceRequest request) {
				return result(() -> (T) responder.apply(request));
			}
		};
	}

	private static <T> EvalContext<T> result(ResultSupplier<T> supplier) {
		return new AbstractEvalContext<>() {
			@Override
			public T get() throws EvalException {
				return supplier.get();
			}

			@Override
			public void get(AsyncCallback<? super T> callback) {
				try {
					callback.onSuccess(get());
				} catch (Throwable e) {
					callback.onFailure(e);
				}
			}
		};
	}

	@FunctionalInterface
	private interface ResultSupplier<T> {
		T get();
	}
}
