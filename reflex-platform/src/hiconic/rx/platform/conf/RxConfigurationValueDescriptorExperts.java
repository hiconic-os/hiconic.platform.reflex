// ============================================================================
// Licensed under the Apache License, Version 2.0
// ============================================================================
package hiconic.rx.platform.conf;

import com.braintribe.model.bvd.resource.PackagedResource;
import com.braintribe.gm.model.reason.config.PropertyNotFound;
import com.braintribe.model.bvd.resource.PackagedResourceText;
import com.braintribe.model.bvd.resource.PackagedSource;
import com.braintribe.model.bvd.resource.ResourceText;
import com.braintribe.model.processing.resource.packaged.PackagedResourceValueDescriptorExperts;
import com.braintribe.model.processing.vde.expression.ModelBasedValueDescriptorExpressionCodec;
import com.braintribe.model.processing.vde.expression.api.ValueDescriptorExpressionCodec;
import com.braintribe.model.processing.vde.reasoned.impl.ValueDescriptorExpertRegistry;

import hiconic.rx.module.api.resource.RxPackagedResourceResolver;
import hiconic.rx.platform.model.configuration.vd.Decrypt;
import hiconic.rx.platform.model.configuration.vd.CanonicalPath;

/** The typed value-descriptor vocabulary understood by RX modeled configuration. */
public final class RxConfigurationValueDescriptorExperts {

	private RxConfigurationValueDescriptorExperts() {
	}

	public static ValueDescriptorExpressionCodec expressionCodec() {
		return new ModelBasedValueDescriptorExpressionCodec( //
				Decrypt.T, CanonicalPath.T, PackagedSource.T, PackagedResource.T, PackagedResourceText.T, ResourceText.T);
	}

	public static void register(ValueDescriptorExpertRegistry registry, RxPackagedResourceResolver resources, RxPropertyResolver properties) {

		PackagedResourceValueDescriptorExperts.register(registry, resources);
        registry.register(CanonicalPath.T, (context, descriptor) -> {
            if (descriptor.getBase() != null) return CanonicalPaths.resolve(descriptor.getPath(), descriptor.getBase());
            var app = properties.resolveReasoned(SystemProperties.PROPERTY_APP_DIR);
            if (app.isUnsatisfied() && !app.isUnsatisfiedBy(PropertyNotFound.T)) return app;
            return CanonicalPaths.resolve(descriptor.getPath(), app.isSatisfied() ? app.get() : null);
        });
		registry.register(Decrypt.T, (context, descriptor) -> properties.decryptReasoned(descriptor.getValue()));
	}
}
