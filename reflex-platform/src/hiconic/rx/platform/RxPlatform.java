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
package hiconic.rx.platform;

import static com.braintribe.console.ConsoleOutputs.cyan;
import static com.braintribe.console.ConsoleOutputs.green;
import static com.braintribe.console.ConsoleOutputs.magenta;
import static com.braintribe.console.ConsoleOutputs.red;
import static com.braintribe.console.ConsoleOutputs.sequence;
import static com.braintribe.console.ConsoleOutputs.text;

import java.io.File;
import java.io.PrintStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.LoggerFactory;
import org.slf4j.bridge.SLF4JBridgeHandler;

import com.braintribe.codec.marshaller.yaml.YamlMarshaller;
import com.braintribe.console.AbstractAnsiConsole;
import com.braintribe.console.ConsoleConfiguration;
import com.braintribe.console.ConsoleOutputs;
import com.braintribe.config.configurator.ClasspathConfigurator;
import com.braintribe.config.configurator.ConfiguratorContext;
import com.braintribe.gm.config.assembly.model.MaterializedResource;
import com.braintribe.gm.config.assembly.model.PackagedResourceIndex;
import com.braintribe.gm.config.yaml.YamlConfigurations;
import com.braintribe.gm.config.yaml.index.ClasspathIndex;
import com.braintribe.gm.model.reason.Reason;
import com.braintribe.gm.model.reason.UnsatisfiedMaybeTunneling;
import com.braintribe.logging.level.LogLevelSetup;
import com.braintribe.ve.impl.StandardEnvironment;
import com.braintribe.wire.api.Wire;
import com.braintribe.wire.api.context.WireContext;
import com.braintribe.wire.impl.properties.PropertyLookups;

import ch.qos.logback.classic.LoggerContext;
import hiconic.rx.module.api.service.ServiceDomain;
import hiconic.rx.module.api.wire.RxPlatformContract;
import hiconic.rx.platform.conf.ApplicationProperties;
import hiconic.rx.platform.conf.ConfigurationPropertyImports;
import hiconic.rx.platform.conf.RxConfigurationConstants;
import hiconic.rx.platform.conf.RxPropertyResolver;
import hiconic.rx.platform.conf.SystemProperties;
import hiconic.rx.platform.configuration.ConfigurationImportDeclarations;
import hiconic.rx.platform.logging.LayeredLogbackConfiguration;
import hiconic.rx.platform.logging.LayeredLogLevelPersistence;
import hiconic.rx.platform.logging.LogbackLogLevelFramework;
import hiconic.rx.platform.logging.ProcessStandardStreams;
import hiconic.rx.platform.loading.RxModuleLoader;
import hiconic.rx.platform.loading.RxPropertiesLoader;
import hiconic.rx.platform.processing.resource.PackagedArtifact;
import hiconic.rx.platform.wire.RxPlatformWireModule;
import hiconic.rx.platform.wire.RxWireExceptionHandling;
import hiconic.rx.platform.wire.contract.ExtendedRxPlatformContract;

public class RxPlatform implements AutoCloseable {
	private static final Logger logger = System.getLogger(RxPlatform.class.getName());

	private final SystemProperties systemProperties;
	private final ApplicationProperties applicationProperties;
	private final ClasspathIndex classpathIndex;
	private final RxPropertyResolver propertyResolver;
	private final Map<String, String> managedPropertyOverrides;

	private final String[] args;

	private ExtendedRxPlatformContract platformContract;

	private WireContext<RxPlatformContract> wireContext;

	private final boolean configureLogging;
	
	public RxPlatform() {
		this(new String[] {}, defaultSystemPropertyLookup(), defaultApplicationPropertyLookup(), Map.of(), false);
	}

	public RxPlatform(String[] args) {
		this(//
				args, //
				defaultSystemPropertyLookup(), //
				defaultApplicationPropertyLookup(), //
				Map.of(), //
				true //
		);
	}

	public RxPlatform(Function<String, String> systemPropertyLookup, Function<String, String> applicationPropertyLookup) {
		this(new String[] {}, systemPropertyLookup, applicationPropertyLookup, Map.of(), true);
	}

	public RxPlatform(String[] args, Function<String, String> systemPropertyLookup, Function<String, String> applicationPropertyLookup) {
		this(args, systemPropertyLookup, applicationPropertyLookup, Map.of(), true);
	}

	/**
	 * Starts a platform with explicit values added to the managed configuration property graph.
	 * <p>
	 * This is primarily useful to embedders and test harnesses. It does not restore the legacy implicit environment fallback.
	 */
	public RxPlatform(String[] args, Function<String, String> systemPropertyLookup, Function<String, String> applicationPropertyLookup,
			Map<String, String> managedPropertyOverrides) {
		this(args, systemPropertyLookup, applicationPropertyLookup, managedPropertyOverrides, true);
	}

	private RxPlatform(String[] args, Function<String, String> systemPropertyLookup, Function<String, String> applicationPropertyLookup,
			Map<String, String> managedPropertyOverrides, boolean configureLogging) {
		this.args = args;
		this.managedPropertyOverrides = Map.copyOf(managedPropertyOverrides);
		this.configureLogging = configureLogging;
		
		systemProperties = PropertyLookups.create(SystemProperties.class, systemPropertyLookup);
		applicationProperties = PropertyLookups.create(ApplicationProperties.class, applicationPropertyLookup);
		classpathIndex = createClasspathIndex();
		// Install Logback and the JUL bridge before configuration loading initializes
		// model reflection. Otherwise those early diagnostics escape through JUL's
		// default ConsoleHandler even when the application disables console logging.
		setupLogging();
		runClasspathConfigurators();
		propertyResolver = createPropertyResolver();

		start();
	}

	private void runClasspathConfigurators() {
		ConfiguratorContext context = new ConfiguratorContext("");
		context.setMaster(true);
		new ClasspathConfigurator(context).configure();
	}

	private ClasspathIndex createClasspathIndex() {
		String resourcesDir = systemProperties.packagedResourcesDir();
		if (resourcesDir == null || resourcesDir.isBlank())
			resourcesDir = systemProperties.classpathResourcesDir();

		List<ClasspathIndex.FilesystemSource> sources = new ArrayList<>();
		Path integralResourceIndex = systemProperties.appDir().toPath().resolve("packaged-resource-index.yaml");
		Path effectiveConfDir = systemProperties.appDir().toPath().resolve("effective-conf");

		if (Files.isRegularFile(integralResourceIndex)) {
			// The integral conf plus its resource index is the complete productive resource space. A packaged-resources folder may optionally remain
			// as a diagnostic snapshot, but must never affect runtime behavior.
			addIntegralConfigurationSources(sources, integralResourceIndex);
		} else if (Files.isDirectory(effectiveConfDir)) {
			if (resourcesDir == null || resourcesDir.isBlank())
				return new ClasspathIndex();
			sources.add(ClasspathIndex.filesystemSource(new File(resourcesDir).toPath(), "",
					List.of(RxConfigurationConstants.CLASSPATH_CONF_PATH)));
			sources.add(ClasspathIndex.filesystemSlots(effectiveConfDir, RxConfigurationConstants.CLASSPATH_CONF_PATH));

		} else {
			if (resourcesDir == null || resourcesDir.isBlank())
				return new ClasspathIndex();
			sources.add(ClasspathIndex.filesystemSource(new File(resourcesDir).toPath(), ""));

			// Compatibility with the first filesystem projection generation.
			Path packagedConfDir = systemProperties.appDir().toPath().resolve("packaged-conf");
			if (Files.isDirectory(packagedConfDir))
				sources.add(ClasspathIndex.filesystemSource(packagedConfDir, RxConfigurationConstants.CLASSPATH_CONF_PATH));
		}

		return new ClasspathIndex(sources);
	}

	private void addIntegralConfigurationSources(List<ClasspathIndex.FilesystemSource> sources, Path indexFile) {
		Path conf = systemProperties.appDir().toPath().resolve("conf");
		PackagedResourceIndex index = YamlConfigurations.read(PackagedResourceIndex.T).from(indexFile.toFile()).get();
		List<ClasspathIndex.FilesystemMapping> mappings = new ArrayList<>();
		Set<String> materializedPaths = new LinkedHashSet<>();
		index.getArtifacts().forEach((coordinate, section) -> {
			// The index names an artifact by its groupId:artifactId coordinate.
			PackagedArtifact artifact = PackagedArtifact.parse(coordinate);
			for (MaterializedResource resource : section.getResources()) {
				String materialized = resource.getMaterializedAs();
				if (materialized == null || materialized.isBlank())
					materialized = resource.getPath().startsWith(RxConfigurationConstants.CLASSPATH_CONF_PATH)
							? resource.getPath().substring(RxConfigurationConstants.CLASSPATH_CONF_PATH.length())
							: resource.getPath();
				mappings.add(new ClasspathIndex.FilesystemMapping(resource.getPath(), materialized, artifact.groupId(), artifact.artifactId()));
				materializedPaths.add(materialized);
			}
		});
		sources.add(ClasspathIndex.filesystemTree(conf, RxConfigurationConstants.CLASSPATH_CONF_PATH, "compiled", materializedPaths));
		if (!mappings.isEmpty())
			sources.add(ClasspathIndex.filesystemMappings(conf, mappings));
	}

	public static Function<String, String> defaultSystemPropertyLookup() {
		return System::getProperty;
	}

	public static Function<String, String> defaultApplicationPropertyLookup() {
		return RxModuleLoader.readApplicationProperties()::getProperty;
	}

	public RxPlatformContract getContract() {
		return platformContract;
	}

	public WireContext<RxPlatformContract> getWireContext() {
		return wireContext;
	}

	public static void main(String[] args) {
		ProcessStandardStreams.initialize();
		ProcessStandardStreams.openConfiguredProtocol();
		int exitCode = 0;
		try {
			try (@SuppressWarnings("unused") RxPlatform platform = new RxPlatform(args)) {
				Object monitor = new Object();

				// The JVM waits for hooks, not for a main thread merely awakened by a hook.
				Runtime.getRuntime().addShutdownHook(shutdownHook(platform::close, monitor));

				try {
					synchronized (monitor) {
						monitor.wait();
					}
				} catch (InterruptedException e) {
					logger.log(Level.ERROR, "Unexpected interruption", e);
				}
			}
			catch (Throwable e) {
				Reason reason = reasonFrom(e);
				if (reason != null) {
					String msg = "Error while starting application:\n" + reason.stringify(true);
					logger.log(Level.ERROR, msg, e);
				} else {
					String msg = "Error while starting application";
					logger.log(Level.ERROR, msg, e);
				}
				printStartupFailure(e, reason);
				exitCode = 1;
			}
		} finally {
			ProcessStandardStreams.restore();
		}

		if (exitCode != 0)
			System.exit(exitCode);
	}

	static Thread shutdownHook(Runnable shutdown, Object monitor) {
		return new Thread(() -> {
			ConsoleOutputs.println("Shutting down Application");
			try {
				shutdown.run();
			} finally {
				synchronized (monitor) {
					monitor.notifyAll();
				}
			}
		}, "rx-platform-shutdown");
	}

	private static void printStartupFailure(Throwable throwable, Reason reason) {
		String details = reason != null ? reason.stringify(true) : causeMessages(throwable);

		ConsoleOutputs.println(sequence( //
				red("Error occurred:"), //
				text("\n" + details + "\n\nSee the application log for more details.") //
		));
	}

	private static String causeMessages(Throwable throwable) {
		StringBuilder sb = new StringBuilder();
		for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
			if (!sb.isEmpty())
				sb.append("\n  caused by: ");
			sb.append(cause.getClass().getName());
			if (cause.getMessage() != null)
				sb.append(": ").append(cause.getMessage());
		}
		return sb.toString();
	}

	static Reason reasonFrom(Throwable throwable) {
		return RxWireExceptionHandling.reasonFrom(throwable);
	}

	private void start() {
		long startTime = System.currentTimeMillis();
		setupLogLevels();
		setupConsoleOutput();

		ConsoleOutputs.println(sequence( //
				text("Loading "), //
				magenta(applicationProperties.applicationName()), //
				text(" Application") //
		));

		wireContext = Wire.context(new RxPlatformWireModule(args, applicationProperties, systemProperties, classpathIndex, propertyResolver));

		try {
			platformContract = wireContext.contract(ExtendedRxPlatformContract.class);
			platformContract.startApplication();

			long upTime = System.currentTimeMillis();
			long startupDuration = upTime - startTime;

			double startupDurationInS = startupDuration / 1000D;

			String formattedStartupDuration = String.format("%.3f", startupDurationInS);

			ConsoleOutputs.println(sequence( //
					text("Application Loaded "), //
					green("Successfully"), //
					text(" in "), //
					cyan(formattedStartupDuration + "s") //
			));

			String domainIds = platformContract.serviceProcessing().serviceDomains().list().stream() //
					.map(RxPlatform::formatServiceDomain) //
					.sorted() //
					.collect(Collectors.joining("\n\t"));
			ConsoleOutputs.println(sequence( //
					text("Service Domains:\n\t"), //
					cyan(domainIds)) //
			);

			eagerLoading();

			logger.log(Level.INFO, "Application loaded");

		} catch (RuntimeException | Error e) {
			closeAfterFailedStart(e);
			throw e;
		}

	}

	private void closeAfterFailedStart(Throwable startupFailure) {
		try {
			if (platformContract != null)
				platformContract.onApplicationShutdown();
		} catch (Throwable cleanupFailure) {
			startupFailure.addSuppressed(cleanupFailure);
		}

		try {
			if (wireContext != null)
				wireContext.close();
		} catch (Throwable cleanupFailure) {
			startupFailure.addSuppressed(cleanupFailure);
		} finally {
			platformContract = null;
			wireContext = null;
		}
	}

	private static String formatServiceDomain(ServiceDomain domain) {
		if (domain.aliases().isEmpty())
			return domain.domainId();

		String aliases = domain.aliases().stream().sorted().collect(Collectors.joining(", "));
		return domain.domainId() + " (aliases: " + aliases + ")";
	}

	@Override
	public synchronized void close() {
		try {
			if (platformContract != null)
				platformContract.onApplicationShutdown();
		} finally {
			if (wireContext != null)
				wireContext.close();
			platformContract = null;
			wireContext = null;
		}
	}

	private void setupLogging() {
		if (!configureLogging)
			return;

		if (!applicationProperties.setupLogging())
			return;

		// Assume SLF4J is bound to logback in the current environment
		LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();

		File confDir = configurationOverlayDir();

		try {
			new LayeredLogbackConfiguration(classpathIndex, RxConfigurationConstants.CLASSPATH_CONF_PATH, confDir).configure(context);
		} catch (Exception e) {
			System.err.print("Error configuring Logback: ");
			e.printStackTrace(System.err);
		}

		// Remove existing handlers attached to the j.u.l root logger
		SLF4JBridgeHandler.removeHandlersForRootLogger();
		// Add SLF4JBridgeHandler to j.u.l's root logger
		SLF4JBridgeHandler.install();
	}

	private void setupLogLevels() {
		File confDir = configurationOverlayDir();

		LogLevelSetup setup = new LogLevelSetup();
		setup.setConfDir(confDir);
		setup.setLogLevelFramework(new LogbackLogLevelFramework());
		setup.setProfilesEnabled(true);
		setup.setPackagedLogLevelPersistence(
				new LayeredLogLevelPersistence(classpathIndex, RxConfigurationConstants.CLASSPATH_CONF_PATH, confDir, propertyResolver::resolve));
		setup.setPropertyLookup(propertyResolver::resolve);
		LogLevelSetup.setInstance(setup);

		setup.applyEffectiveLogLevels();
	}

	private RxPropertyResolver createPropertyResolver() {
		RxPropertyResolver resolver = new RxPropertyResolver();
		File confDir = configurationOverlayDir();
		Map<String, String> rawProperties = UnsatisfiedMaybeTunneling.getOrTunnel(
				RxPropertiesLoader.loadLayered(confDir, RxConfigurationConstants.CLASSPATH_CONF_PATH, "properties", new YamlMarshaller(), classpathIndex));
		rawProperties = new LinkedHashMap<>(rawProperties);
		rawProperties.putIfAbsent(SystemProperties.PROPERTY_APP_DIR, systemProperties.appDir().getPath());
		rawProperties.putAll(managedPropertyOverrides);

		ConfigurationImportDeclarations imports = UnsatisfiedMaybeTunneling.getOrTunnel(
				ConfigurationImportDeclarations.read(classpathIndex));
		if (imports.declaredConfiguration()) {
			rawProperties = UnsatisfiedMaybeTunneling.getOrTunnel(
					ConfigurationPropertyImports.bind(rawProperties, imports, StandardEnvironment.INSTANCE));
			resolver.setManagedPropertiesOnly(true);
		}

		resolver.setRawProperties(rawProperties);
		return resolver;
	}

	private File configurationOverlayDir() {
		File appDir = systemProperties.appDir();
		return new File(appDir, new File(appDir, "packaged-resource-index.yaml").isFile() ? "conf-additions" : "conf");
	}
	
	private void eagerLoading() {
		// GMF.getTypeReflection().getPackagedModels().forEach(m -> m.getMetaModel());
	}

	private void setupConsoleOutput() {
		if (applicationProperties.consoleOutput())
			ConsoleConfiguration.install(new PrintStreamConsole(ProcessStandardStreams.protocolOut(), true));
	}

	private static class PrintStreamConsole extends AbstractAnsiConsole {
		private final PrintStream out;

		public PrintStreamConsole(PrintStream out, boolean ansiConsole) {
			super(ansiConsole, false);
			this.out = out;
		}

		@Override
		protected void _out(CharSequence text, boolean linebreak) {
			if (linebreak)
				out.println(text);
			else
				out.print(text);

			out.flush();
		}
	}
}
