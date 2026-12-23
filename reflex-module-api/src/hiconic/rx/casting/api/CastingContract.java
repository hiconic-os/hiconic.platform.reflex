// Licensed under the Apache License, Version 2.0. See LICENSE in the repository root.
package hiconic.rx.casting.api;

import com.braintribe.model.processing.service.api.ServiceProcessor;
import com.braintribe.model.service.api.MulticastRequest;
import com.braintribe.model.service.api.result.MulticastResponse;
import hiconic.rx.module.api.wire.RxExportContract;

/** Carrier registration; local dispatch and the logical casting requests remain transport neutral. */
public interface CastingContract extends RxExportContract {
    void bindDefaultCarrier(ServiceProcessor<MulticastRequest, MulticastResponse> carrier);
    void bindLiveCarrier(ServiceProcessor<MulticastRequest, MulticastResponse> carrier);
}
