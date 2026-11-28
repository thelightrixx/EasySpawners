package de.lightrixx.easyspawners.storage;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

class IoQueueTest {
    @Test
    void overloadAndShutdownCompleteRejectedFutures() throws Exception {
        var io = new IoQueue(1);
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            var first =
                    io.submit(
                            () -> {
                                running.countDown();
                                release.await();
                                return 1;
                            });
            assertTrue(running.await(2, TimeUnit.SECONDS));
            var second = io.submit(() -> 2);
            var rejected = io.submit(() -> 3);
            assertTrue(rejected.isCompletedExceptionally());
            release.countDown();
            assertEquals(1, first.get(2, TimeUnit.SECONDS));
            assertEquals(2, second.get(2, TimeUnit.SECONDS));
            assertTrue(io.drain(Duration.ofSeconds(2)));
            assertTrue(io.submit(() -> 4).isCompletedExceptionally());
        } finally {
            release.countDown();
            io.close();
        }
    }

    @Test
    void failedTaskDoesNotBlockFollowingTasks() throws Exception {
        try (var io = new IoQueue(4)) {
            assertThrows(
                    java.util.concurrent.ExecutionException.class,
                    () ->
                            io.submit(
                                            () -> {
                                                throw new IllegalStateException("test");
                                            })
                                    .get());
            assertEquals(42, io.submit(() -> 42).get(2, TimeUnit.SECONDS));
        }
    }
}
