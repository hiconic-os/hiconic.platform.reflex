package hiconic.rx.platform.processing.cluster;
import static org.junit.Assert.*;
import org.junit.Test;
import com.braintribe.model.service.api.MulticastRequest;
import com.braintribe.model.service.api.result.MulticastResponse;

public class CastingRouterTest {
    private final MulticastResponse local=MulticastResponse.T.create(), messaging=MulticastResponse.T.create(), live=MulticastResponse.T.create();
    @Test public void existingRequestsUseLocalThenConfiguredDefaultCarrier() {
        var router=new CastingRouter((c,r)->local);var request=MulticastRequest.T.create();
        assertSame(local,router.processReasoned(null,request).get());
        router.bindDefaultCarrier((c,r)->messaging);assertSame(messaging,router.processReasoned(null,request).get());
    }
    @Test public void liveRequestsUseExplicitCarrierWithoutChangingLegacySelection() {
        var router=new CastingRouter((c,r)->local);router.bindDefaultCarrier((c,r)->messaging);router.bindLiveCarrier((c,r)->live);
        var request=MulticastRequest.T.create();assertSame(messaging,router.processReasoned(null,request).get());
        request.setLiveOnly(true);assertSame(live,router.processReasoned(null,request).get());
        request.setAsynchronous(true);assertSame(live,router.processReasoned(null,request).get());
    }
    @Test public void missingLiveCarrierNeverFallsBackToDeferredTransport() {
        var router=new CastingRouter((c,r)->local);router.bindDefaultCarrier((c,r)->{fail("Legacy carrier must not receive live-only request");return messaging;});
        var request=MulticastRequest.T.create();request.setLiveOnly(true);assertTrue(router.processReasoned(null,request).isUnsatisfied());
    }
    @Test public void standaloneLiveRequestUsesExistingLocalImplementation() {
        var router=new CastingRouter((c,r)->local);var request=MulticastRequest.T.create();request.setLiveOnly(true);
        assertSame(local,router.processReasoned(null,request).get());
    }
    @Test public void ambiguousCarrierBindingsAreRejected() {
        var router=new CastingRouter((c,r)->local);router.bindDefaultCarrier((c,r)->messaging);
        assertThrows(IllegalStateException.class,()->router.bindDefaultCarrier((c,r)->messaging));
        router.bindLiveCarrier((c,r)->live);assertThrows(IllegalStateException.class,()->router.bindLiveCarrier((c,r)->live));
    }
}
