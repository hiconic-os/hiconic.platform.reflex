// Licensed under the Apache License, Version 2.0. See LICENSE in the repository root.
package hiconic.rx.platform;

import static org.junit.Assert.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import com.braintribe.model.processing.worker.api.Worker;
import com.braintribe.model.processing.worker.api.WorkerContext;
import hiconic.rx.test.common.AbstractRxTest;

public class DefaultWorkerManagerLifecycleTest extends AbstractRxTest {
    @Test
    public void applicationReadyStartsTheSameManagerThatReceivesWorkers() {
        AtomicBoolean started = new AtomicBoolean();
        AtomicBoolean stopped = new AtomicBoolean();
        Worker worker = new Worker() {
            @Override public void start(WorkerContext context) { started.set(true); }
            @Override public void stop(WorkerContext context) { stopped.set(true); }
        };
        var manager = platformContract.execution().workerManager();
        assertSame(manager, platformContract.execution().workerManager());
        try {
            manager.deploy(worker);
            assertTrue("Default worker manager must already be started", started.get());
        } finally {
            manager.undeploy(worker);
        }
        assertTrue("Undeployment must stop the worker", stopped.get());
    }
}
