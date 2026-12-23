package hiconic.rx.platform.conf;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class CanonicalPathsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    @Test public void resolvesRelativePathsAndBothSeparatorSpellingsWithoutCreatingFiles() throws Exception {
        Path base = temporary.newFolder("directory with spaces").toPath();
        var slash = CanonicalPaths.resolve("data/../db/repository", base.toString());
        var backslash = CanonicalPaths.resolve("data\\..\\db\\repository", base.toString());
        assertTrue(slash.isSatisfied()); assertEquals(slash.get(), backslash.get());
        assertEquals(base.resolve("db/repository").toFile().getCanonicalPath().replace('\\', '/'), slash.get());
        assertFalse(Files.exists(base.resolve("db")));
    }
    @Test public void acceptsAbsolutePathAndReportsInvalidInput() throws Exception {
        Path base = temporary.newFolder().toPath();
        assertEquals(base.toFile().getCanonicalPath().replace('\\', '/'), CanonicalPaths.resolve(base.toString(), "ignored").get());
        assertTrue(CanonicalPaths.resolve(null, base.toString()).isUnsatisfied());
        assertTrue(CanonicalPaths.resolve("bad\u0000path", base.toString()).isUnsatisfied());
    }
    @Test public void evaluatesEmbeddedInJdbcUrlInModeledYaml() throws Exception {
        Path app = temporary.newFolder("app").toPath(); Path conf = Files.createDirectory(app.resolve("conf"));
        Files.writeString(conf.resolve("reflex-app-configuration.yaml"),
                "applicationId: \"jdbc:h2:${canonicalPath('../runtime/db/repository')}\"\n");
        RxPropertyResolver properties = new RxPropertyResolver();
        properties.setRawProperties(java.util.Map.of(SystemProperties.PROPERTY_APP_DIR, app.toString()));
        var config = new com.braintribe.gm.config.yaml.ModeledYamlConfiguration();
        config.setConfigFolder(conf.toFile()); config.setExternalReasonedPropertyLookup(properties::resolvePlaceholderReasoned);
        config.setValueDescriptorExpressionCodec(RxConfigurationValueDescriptorExperts.expressionCodec());
        config.setValueDescriptorExpertConfigurer(registry -> RxConfigurationValueDescriptorExperts.register(registry,
                new hiconic.rx.platform.processing.resource.RxIndexedPackagedResourceResolver(
                        new com.braintribe.gm.config.yaml.index.ClasspathIndex(getClass().getClassLoader()), ""), properties));
        var value = config.config(hiconic.rx.platform.model.configuration.ReflexAppConfiguration.T);
        assertEquals("jdbc:h2:" + app.resolve("../runtime/db/repository").toFile().getCanonicalPath().replace('\\', '/'), value.getApplicationId());
    }
}
