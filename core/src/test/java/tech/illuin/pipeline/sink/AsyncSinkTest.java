package tech.illuin.pipeline.sink;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.builder.SimplePipelineBuilder;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static tech.illuin.pipeline.generic.Tests.sleep;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class AsyncSinkTest
{
    @Test
    public void testPipeline_shouldOnlyCreateExecutor_ifNeeded()
    {
        List<ExecutorService> executors = new CopyOnWriteArrayList<>();
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-async-sink-none")
            .registerSink((output, context) -> {})
            .setExecutorProvider(() -> createExecutor(executors))
            .build()
        );
        Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals(List.of(), executors);
    }

    @Test
    public void testPipeline_shouldCloseExecutor_ofProvider()
    {
        List<ExecutorService> executors = new CopyOnWriteArrayList<>();
        AtomicInteger counter = new AtomicInteger(0);
        Pipeline<Object> pipeline = createPipeline("test-async-sink-provider", counter, builder -> builder.setExecutorProvider(() -> createExecutor(executors)));

        Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertEquals(1, executors.size());
        Assertions.assertFalse(executors.getFirst().isShutdown());

        Assertions.assertDoesNotThrow(pipeline::close);
        Assertions.assertTrue(executors.getFirst().isShutdown());
        Assertions.assertEquals(2, counter.get());
    }

    @Test
    public void testPipeline_shouldNotCloseExecutor_ofOthers()
    {
        AtomicInteger counter = new AtomicInteger(0);
        try (ExecutorService shared = Executors.newFixedThreadPool(1))
        {
            Pipeline<Object> pipeline = createPipeline("test-async-sink-shared", counter, builder -> builder.setExecutor(shared));
            Assertions.assertDoesNotThrow(() -> pipeline.run());
            Assertions.assertDoesNotThrow(() -> pipeline.run());
            Assertions.assertDoesNotThrow(pipeline::close);

            Assertions.assertFalse(shared.isShutdown());
            /* Closing waits for the sinks nonetheless */
            Assertions.assertEquals(2, counter.get());
        }
    }

    @Test
    public void testPipeline_shouldNotWaitForSinks_pastTimeout()
    {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger counter = new AtomicInteger(0);
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-async-sink-timeout")
            .registerSink((output, context) -> {
                release.await();
                counter.incrementAndGet();
            }, true)
            .setCloseTimeout(0)
            .build()
        );
        Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals(0, counter.get());
        release.countDown();
    }

    @Test
    public void testPipeline_shouldCloseExecutor_whenInterrupted()
    {
        CountDownLatch release = new CountDownLatch(1);
        List<ExecutorService> executors = new CopyOnWriteArrayList<>();
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-async-sink-interrupted")
            .registerSink((output, context) -> release.await(), true)
            .setExecutorProvider(() -> createExecutor(executors))
            .build()
        );
        Assertions.assertDoesNotThrow(() -> pipeline.run());

        Thread.currentThread().interrupt();
        Assertions.assertThrows(InterruptedException.class, pipeline::close);
        Assertions.assertTrue(executors.getFirst().isShutdown());
        release.countDown();
    }

    @Test
    public void testPipeline_shouldClose_afterError()
    {
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-async-sink-error")
            .registerSink((output, context) -> {
                sleep(Duration.ofMillis(50));
                throw new StackOverflowError();
            }, true)
            .build()
        );
        Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);
    }

    @Test
    public void testPipeline_shouldCarryMDC()
    {
        Map<String, String> sinkMDC = new ConcurrentHashMap<>();
        try (ExecutorService shared = Executors.newFixedThreadPool(1))
        {
            Assertions.assertDoesNotThrow(() -> shared.submit(() -> MDC.put("own", "thread")).get());
            Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-async-sink-mdc")
                .registerSink(builder -> builder
                    .withId("sink-mdc")
                    .sink((output, context) -> sinkMDC.putAll(MDC.getCopyOfContextMap()))
                    .setAsync(true)
                )
                .setExecutor(shared)
                .build()
            );

            MDC.put("request", "42");
            Assertions.assertDoesNotThrow(() -> pipeline.run());
            Assertions.assertDoesNotThrow(pipeline::close);

            Assertions.assertEquals("42", sinkMDC.get("request"));
            Assertions.assertEquals("test-async-sink-mdc", sinkMDC.get("pipeline"));
            Assertions.assertEquals("sink-mdc", sinkMDC.get("sink"));
            Assertions.assertFalse(sinkMDC.containsKey("own"));
            /* The thread gets its own back */
            Assertions.assertEquals(Map.of("own", "thread"), Assertions.assertDoesNotThrow(() -> shared.submit(MDC::getCopyOfContextMap).get()));
        }
        finally {
            MDC.clear();
        }
    }

    private static Pipeline<Object> createPipeline(String id, AtomicInteger counter, Consumer<SimplePipelineBuilder<Object>> settings)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of(id);
        builder.registerSink((output, context) -> {
            sleep(Duration.ofMillis(50));
            counter.incrementAndGet();
        }, true);
        settings.accept(builder);
        return Assertions.assertDoesNotThrow(builder::build);
    }

    private static ExecutorService createExecutor(List<ExecutorService> executors)
    {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        executors.add(executor);
        return executor;
    }
}
