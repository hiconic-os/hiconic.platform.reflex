// Licensed under the Apache License, Version 2.0. See LICENSE in the repository root.
package hiconic.rx.platform.processing.cluster;

import java.util.Objects;
import com.braintribe.gm.model.reason.Maybe;
import com.braintribe.gm.model.reason.Reasons;
import com.braintribe.gm.model.reason.essential.UnsupportedOperation;
import com.braintribe.model.processing.service.api.ReasonedServiceProcessor;
import com.braintribe.model.processing.service.api.ServiceProcessor;
import com.braintribe.model.processing.service.api.ServiceRequestContext;
import com.braintribe.model.service.api.MulticastRequest;
import com.braintribe.model.service.api.result.MulticastResponse;

/** Selects only on explicit delivery requirements, never on synchronous/asynchronous execution. */
public class CastingRouter implements ReasonedServiceProcessor<MulticastRequest, MulticastResponse> {
    private final ServiceProcessor<MulticastRequest, MulticastResponse> local;
    private volatile ServiceProcessor<MulticastRequest, MulticastResponse> defaultCarrier;
    private volatile ServiceProcessor<MulticastRequest, MulticastResponse> liveCarrier;

    public CastingRouter(ServiceProcessor<MulticastRequest, MulticastResponse> local) {
        this.local = Objects.requireNonNull(local);
    }

    public synchronized void bindDefaultCarrier(ServiceProcessor<MulticastRequest, MulticastResponse> carrier) {
        if (defaultCarrier != null) throw new IllegalStateException("Default casting carrier already bound");
        defaultCarrier = Objects.requireNonNull(carrier);
    }

    public synchronized void bindLiveCarrier(ServiceProcessor<MulticastRequest, MulticastResponse> carrier) {
        if (liveCarrier != null) throw new IllegalStateException("Live casting carrier already bound");
        liveCarrier = Objects.requireNonNull(carrier);
    }

    private Maybe<? extends MulticastResponse> invoke(ServiceProcessor<MulticastRequest, MulticastResponse> processor,
            ServiceRequestContext context, MulticastRequest request) {
        try { return Maybe.complete(processor.process(context, request)); }
        catch (com.braintribe.gm.model.reason.UnsatisfiedMaybeTunneling e) { return e.getMaybe(); }
    }

    @Override
    public Maybe<? extends MulticastResponse> processReasoned(ServiceRequestContext context, MulticastRequest request) {
        if (request.getLiveOnly()) {
            var carrier = liveCarrier;
            if (carrier != null) return invoke(carrier, context, request);
            // With no remote carrier, the existing single-instance implementation is sufficient.
            if (defaultCarrier == null) return invoke(local, context, request);
            return Reasons.build(UnsupportedOperation.T).text("No carrier configured for live-instance casting").toMaybe();
        }
        var carrier = defaultCarrier;
        return invoke(carrier == null ? local : carrier, context, request);
    }
}
