// Licensed under the Apache License, Version 2.0. See LICENSE in the repository root.
package hiconic.rx.platform;
import static org.junit.Assert.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
public class RxPlatformShutdownHookTest {
 @Test(timeout=10000) public void shutdownHookRunsAndWaitsForCleanupBeforeNotifyingMain()throws Exception {
  Object monitor=new Object();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var finished=new AtomicBoolean();var awakened=new AtomicBoolean();var ready=new CountDownLatch(1);var closer=new AtomicReference<Thread>();
  Thread waiter=new Thread(()->{synchronized(monitor){ready.countDown();try{monitor.wait();awakened.set(finished.get());}catch(InterruptedException e){Thread.currentThread().interrupt();}}});
  Thread hook=RxPlatform.shutdownHook(()->{closer.set(Thread.currentThread());entered.countDown();try{release.await();}catch(InterruptedException e){throw new RuntimeException(e);}finished.set(true);},monitor);
  waiter.start();assertTrue(ready.await(2,TimeUnit.SECONDS));hook.start();try{assertTrue(entered.await(2,TimeUnit.SECONDS));assertTrue(hook.isAlive());assertFalse(finished.get());assertFalse(awakened.get());}finally{release.countDown();hook.join(2000);waiter.join(2000);}
  assertSame(hook,closer.get());assertTrue(finished.get());assertTrue(awakened.get());assertFalse(hook.isAlive());assertFalse(waiter.isAlive());
 }
 @Test(timeout=10000) public void cleanupFailureStillWakesTheMainThread()throws Exception {
  Object monitor=new Object();var ready=new CountDownLatch(1);var awakened=new AtomicBoolean();Thread waiter=new Thread(()->{synchronized(monitor){ready.countDown();try{monitor.wait();awakened.set(true);}catch(InterruptedException e){Thread.currentThread().interrupt();}}});
  waiter.start();assertTrue(ready.await(2,TimeUnit.SECONDS));var hook=RxPlatform.shutdownHook(()->{throw new IllegalStateException("cleanup fixture");},monitor);assertThrows(IllegalStateException.class,hook::run);waiter.join(2000);assertTrue(awakened.get());assertFalse(waiter.isAlive());
 }
}
