// Licensed under the Apache License, Version 2.0. See LICENSE in the repository root.
package hiconic.rx.casting.messaging.processing;

import static org.junit.Assert.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import com.braintribe.model.generic.eval.*;
import com.braintribe.model.processing.service.api.ParentAttributeContextAspect;
import com.braintribe.model.processing.service.commons.StandardServiceRequestContext;
import com.braintribe.model.service.api.*;
import com.braintribe.model.service.api.result.ResponseEnvelope;
import com.braintribe.processing.async.api.AsyncCallback;

public class LocalMulticastEvaluationTest {
    private final AtomicInteger asynchronous = new AtomicInteger();
    private final AtomicInteger synchronous = new AtomicInteger();
    private final AbstractEvalContext<String> evaluation = new AbstractEvalContext<>() {
        @Override public String get() { synchronous.incrementAndGet(); return "result"; }
        @Override public void get(AsyncCallback<? super String> callback) { throw new AssertionError("Use reasoned async evaluation"); }
        @Override public void executeAsync() { asynchronous.incrementAndGet(); }
    };
    private void verify(boolean async) {
        Evaluator<ServiceRequest> evaluator = new Evaluator<>() {
            @Override @SuppressWarnings("unchecked")
            public <T> EvalContext<T> eval(ServiceRequest request) { return (EvalContext<T>) evaluation; }
        };
        var processor = new MulticastRxProcessor();
        processor.setRequestEvaluator(evaluator);
        processor.setSenderId(InstanceId.of("node", "app"));
        var context = new StandardServiceRequestContext(evaluator);
        var request = MulticastRequest.T.create();
        request.setServiceRequest(CompositeRequest.T.create());
        request.setAsynchronous(async);
        var response = processor.processLocally(context, request);
        assertSame(context, evaluation.getAttribute(ParentAttributeContextAspect.class));
        if(async) {
            assertNull(response);
            assertEquals(1, asynchronous.get());
            assertEquals(0, synchronous.get());
        } else {
            assertEquals(0, asynchronous.get());
            assertEquals(1, synchronous.get());
            assertEquals("result", ((ResponseEnvelope) response.getResponses().values().iterator().next()).getResult());
        }
    }
    @Test public void asynchronousLocalDeliveryActuallyStartsEvaluation() { verify(true); }
    @Test public void synchronousLocalDeliveryStillReturnsTheEnvelope() { verify(false); }
}
