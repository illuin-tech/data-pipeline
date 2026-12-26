package tech.illuin.pipeline.sink;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.builder.SimplePipelineBuilder;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.sink.annotation.SinkConfig;
import tech.illuin.pipeline.sink.builder.SinkAssembler;
import tech.illuin.pipeline.sink.builder.SinkBuilder;
import tech.illuin.pipeline.sink.execution.wrapper.SinkWrapper;
import tech.illuin.pipeline.step.ParallelEachTest.Color;
import tech.illuin.pipeline.step.ParallelEachTest.Document;
import tech.illuin.pipeline.step.ParallelEachTest.DocumentLoader;
import tech.illuin.pipeline.step.ParallelEachTest.SequentialStep;
import tech.illuin.pipeline.step.ParallelEachTest.Translation;
import tech.illuin.pipeline.step.ParallelEachTest.Work;
import tech.illuin.pipeline.step.execution.evaluator.StepStrategy;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Results;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import static tech.illuin.pipeline.generic.Tests.sleep;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class EachSinkTest
{
    @Test
    public void testPipeline_shouldOnlyProvideWhatRelatesToTheItem()
    {
        List<String> published = new ArrayList<>();
        run("test-each-sink", builder -> builder
            .registerStep(new DocumentLoader(3))
            .registerStep(new SequentialStep(document -> {}))
            .registerSink(new TranslationSink(published))
        );

        /* The output is the one of the whole run */
        Assertions.assertEquals(List.of(
            "1: translation=1 results=[1] output=[1, 2, 3]",
            "2: translation=2 results=[2] output=[1, 2, 3]",
            "3: translation=3 results=[3] output=[1, 2, 3]"
        ), published);
    }

    @Test
    public void testPipeline_shouldRunOverMostRecentVersion()
    {
        List<String> published = new ArrayList<>();
        run("test-each-sink-version", builder -> builder
            .registerStep((input, results, context) -> MultiResult.of(new Color("red", "1"), new Color("blue", "1")))
            .registerStep((input, results, context) -> new Color("red", "2"))
            .registerSink(new ColorSink(published))
        );

        Assertions.assertEquals(Set.of("red 2", "blue 1"), Set.copyOf(published));
        Assertions.assertEquals(2, published.size());
    }

    @Test
    public void testPipeline_shouldRunOverDiscardedResults()
    {
        List<Integer> reviewed = new ArrayList<>();
        List<Integer> published = new ArrayList<>();
        run("test-each-sink-discarded", builder -> builder
            .registerStep(new DocumentLoader(3))
            .registerStep(b -> b
                .step(new SequentialStep(document -> {}))
                .withEvaluation((result, object, input, context) -> ((Translation) result).number() == 2 ? StepStrategy.DISCARD_AND_CONTINUE : StepStrategy.CONTINUE)
            )
            .registerStep(b -> b.step(new SequentialStep(document -> reviewed.add(document.number()))).withId("review"))
            .registerSink(new SequentialSink(document -> published.add(document.number())))
        );

        Assertions.assertEquals(List.of(1, 3), reviewed);
        Assertions.assertEquals(List.of(1, 2, 3), published);
    }

    @Test
    public void testPipeline_shouldNotRun_withoutResult()
    {
        for (boolean async : List.of(false, true))
        {
            SimpleMeterRegistry registry = new SimpleMeterRegistry();
            Assertions.assertEquals("[] other", runOver(0, 4, async, builder -> builder.sink(new ParallelSink(document -> Assertions.fail())), registry));
            Assertions.assertEquals(0, count(registry, "pipeline.sink.run.total"));
        }
    }

    @Test
    public void testPipeline_shouldCountEachRun()
    {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        runOver(6, 4, true, builder -> builder.sink(new ParallelSink(failsOver(3, new CopyOnWriteArrayList<>()))), registry);

        Assertions.assertEquals(6, count(registry, "pipeline.sink.run.total"));
        Assertions.assertEquals(5, count(registry, "pipeline.sink.run.success"));
        Assertions.assertEquals(1, count(registry, "pipeline.sink.run.failure"));
        Assertions.assertEquals(6, registry.get("pipeline.sink.run").tag("sink", "tested").timer().count());
    }

    @Test
    public void testPipeline_shouldRunAsFarAsPipelineAllows()
    {
        assertOverlap(3, 3, work -> builder -> builder.sink(new ParallelSink(work)));
        assertOverlap(4, 4, work -> builder -> builder.sink(new SequentialSink(work)).setParallel(true));
        assertOverlap(3, 3, work -> builder -> builder.sink(new ParallelSink(work)).setMaxParallelism(4));
    }

    @Test
    public void testPipeline_shouldRunAsFarAsSinkAllows()
    {
        assertOverlap(2, 8, work -> builder -> builder.sink(new LimitedSink(work)));
        assertOverlap(3, 8, work -> builder -> builder.sink(new ParallelSink(work)).setMaxParallelism(3));
        assertOverlap(4, 8, work -> builder -> builder.sink(new LimitedSink(work)).setMaxParallelism(4));
    }

    @Test
    public void testPipeline_shouldRunOneAfterTheOther()
    {
        assertSequence(1, work -> builder -> builder.sink(new ParallelSink(work)));
        assertSequence(8, work -> builder -> builder.sink(new ParallelSink(work)).setMaxParallelism(1));
        assertSequence(8, work -> builder -> builder.sink(new SequentialSink(work)));
        assertSequence(8, work -> builder -> builder.sink(new SequentialSink(work)).setMaxParallelism(4));
        assertSequence(8, work -> builder -> builder.sink(new LimitedSink(work)).setParallel(false));
    }

    @Test
    public void testPipeline_shouldNotCompile()
    {
        assertNotCompiling("maximum parallelism of a sink", builder -> builder.registerSink(new IllegalSink()));
        assertNotCompiling("maximum parallelism of a sink", builder -> builder.registerSink(b -> b.sink(new ParallelSink(document -> {})).setMaxParallelism(0)));
        /* These two run once */
        assertNotCompiling("expected to have an @Each argument", builder -> builder.registerSink(b -> b.sink(new OutputSink()).setParallel(true)));
        assertNotCompiling("expected to have an @Each argument", builder -> builder.registerSink(b -> b.sink((output, context) -> {}).setParallel(true)));
        assertNotCompiling("Sink color runs over each Color, a step is expected to return some", builder -> builder.registerSink(new ColorSink(List.of())));
    }

    @Test
    public void testPipeline_shouldCompile_somethingMayReturnTheItems()
    {
        /* All steps come before a sink, whatever the order they are registered in. The latest results may be those of another pipeline */
        run("test-each-sink-order", builder -> builder.registerSink(new SequentialSink(document -> {})).registerStep(new DocumentLoader(1)));
        run("test-each-sink-latest", builder -> builder.registerSink(new LatestSink()));
    }

    @Test
    public void testPipeline_shouldStopAtFailure()
    {
        String expected = "[1, 2] failed: IllegalStateException document 3";
        Assertions.assertEquals(expected, publish(1, false, SequentialSink::new, builder -> {}));
        Assertions.assertEquals(expected, publish(1, false, ParallelSink::new, builder -> {}));

        /* The runs that had started already have done their part */
        String outcome = publish(6, false, ParallelSink::new, builder -> {});
        Assertions.assertTrue(outcome.startsWith("[1, 2") && outcome.endsWith("] failed: IllegalStateException document 3"), outcome);
    }

    @Test
    public void testPipeline_shouldGoOn_afterHandledFailure()
    {
        List<String> handled = new CopyOnWriteArrayList<>();
        for (int maxParallelism : List.of(1, 6))
            for (Function<Work, Object> sink : List.<Function<Work, Object>>of(SequentialSink::new, ParallelSink::new))
                Assertions.assertEquals(
                    "[1, 2, 4, 5, 6] other",
                    publish(maxParallelism, false, sink, builder -> builder.withErrorHandler((exception, output, context) -> handled.add(exception.getMessage())))
                );

        Assertions.assertEquals(List.of("document 3", "document 3", "document 3", "document 3"), handled);
    }

    @Test
    public void testPipeline_shouldGoOn_afterFailureOfAsyncSink()
    {
        for (int maxParallelism : List.of(1, 6))
            for (Function<Work, Object> sink : List.<Function<Work, Object>>of(SequentialSink::new, ParallelSink::new))
                Assertions.assertEquals("[1, 2, 4, 5, 6] other", publish(maxParallelism, true, sink, builder -> {}));
    }

    @Test
    public void testPipeline_shouldWrapEachRun()
    {
        Set<Integer> attempted = ConcurrentHashMap.newKeySet();
        SinkWrapper retry = sink -> (output, context) -> {
            try {
                sink.execute(output, context);
            }
            catch (IllegalStateException e) {
                sink.execute(output, context);
            }
        };
        /* All documents fail once, and none is published twice */
        for (boolean async : List.of(false, true))
        {
            attempted.clear();
            List<Integer> published = new CopyOnWriteArrayList<>();
            Assertions.assertEquals("[1, 2, 3, 4, 5, 6] other", runOver(6, 3, async, published, builder -> builder
                .sink(new ParallelSink(document -> {
                    if (attempted.add(document.number()))
                        throw new IllegalStateException("document " + document.number());
                    published.add(document.number());
                }))
                .withWrapper(retry)
            ));
        }
    }

    @Test
    public void testPipeline_shouldGoOn_withoutThreads()
    {
        /* The sink takes the only thread there is */
        try (ExecutorService executor = Executors.newFixedThreadPool(1))
        {
            for (boolean async : List.of(false, true))
            {
                List<Integer> published = new CopyOnWriteArrayList<>();
                run("test-each-sink-single", builder -> builder
                    .registerStep(new DocumentLoader(6))
                    .registerSink(b -> b.sink(new ParallelSink(document -> published.add(document.number()))).setAsync(async))
                    .setMaxParallelism(4)
                    .setExecutor(executor)
                );
                Assertions.assertEquals(Set.of(1, 2, 3, 4, 5, 6), new HashSet<>(published));
                Assertions.assertEquals(6, published.size());
            }
        }
    }

    @Test
    public void testPipeline_shouldHaveItsThreads_whileClosing()
    {
        CyclicBarrier barrier = new CyclicBarrier(3);
        List<Integer> published = new CopyOnWriteArrayList<>();
        run("test-each-sink-closing", builder -> builder
            .registerStep(new DocumentLoader(3))
            .registerSink(b -> b
                .sink(new ParallelSink(document -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    published.add(document.number());
                }))
                .setAsync(true)
            )
            .setMaxParallelism(3)
            /* By the time the sink starts and asks for the other threads, the pipeline is closing */
            .setExecutorProvider(() -> Executors.newCachedThreadPool(task -> new Thread(() -> {
                sleep(Duration.ofMillis(50));
                task.run();
            })))
        );

        Assertions.assertEquals(Set.of(1, 2, 3), Set.copyOf(published));
    }

    @Test
    public void testPipeline_shouldOnlyCreateExecutor_ifNeeded()
    {
        List<ExecutorService> executors = new ArrayList<>();
        Consumer<SimplePipelineBuilder<Object>> settings = builder -> builder.registerStep(new DocumentLoader(2)).setExecutorProvider(() -> {
            executors.add(Executors.newFixedThreadPool(2));
            return executors.getLast();
        });

        run("test-each-sink-not-allowed", settings.andThen(builder -> builder.registerSink(new ParallelSink(document -> {}))));
        run("test-each-sink-not-flagged", settings.andThen(builder -> builder.registerSink(new SequentialSink(document -> {})).setMaxParallelism(4)));
        Assertions.assertEquals(0, executors.size());

        run("test-each-sink-needed", settings.andThen(builder -> builder.registerSink(new ParallelSink(document -> {})).setMaxParallelism(4)));
        Assertions.assertEquals(1, executors.size());
        Assertions.assertTrue(executors.getFirst().isShutdown());
    }

    @Test
    public void testPipeline_shouldInterruptAsyncSink()
    {
        /* Whoever owns the threads is shutting down, the documents that are left have to notice as well */
        for (Function<Work, Object> sink : List.<Function<Work, Object>>of(SequentialSink::new, ParallelSink::new))
        {
            CountDownLatch started = new CountDownLatch(1);
            List<Integer> published = new CopyOnWriteArrayList<>();
            ExecutorService executor = Executors.newFixedThreadPool(2);
            Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-each-sink-interrupted")
                .registerStep(new DocumentLoader(6))
                .registerSink(builder -> builder
                    .sink(sink.apply(document -> {
                        started.countDown();
                        Thread.sleep(20_000);
                        published.add(document.number());
                    }))
                    .setAsync(true)
                )
                .setMaxParallelism(2)
                .setExecutor(executor)
                .build()
            );
            Assertions.assertDoesNotThrow(() -> pipeline.run());
            Assertions.assertDoesNotThrow(() -> started.await());
            executor.shutdownNow();

            Assertions.assertTrue(Assertions.assertDoesNotThrow(() -> executor.awaitTermination(10, TimeUnit.SECONDS)));
            Assertions.assertDoesNotThrow(pipeline::close);
            Assertions.assertEquals(List.of(), published);
        }
    }

    /* The runs wait for one another, they only get through if as many of them as expected overlap */
    private static void assertOverlap(int expected, int maxParallelism, Function<Work, SinkAssembler> sink)
    {
        for (boolean async : List.of(false, true))
        {
            CyclicBarrier barrier = new CyclicBarrier(expected);
            AtomicInteger current = new AtomicInteger(0);
            AtomicInteger highest = new AtomicInteger(0);
            List<Integer> published = new CopyOnWriteArrayList<>();
            String outcome = runOver(12, maxParallelism, async, published, sink.apply(document -> {
                highest.accumulateAndGet(current.incrementAndGet(), Math::max);
                Thread.sleep(2);
                barrier.await(10, TimeUnit.SECONDS);
                current.decrementAndGet();
                published.add(document.number());
            }));

            Assertions.assertEquals("[1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] other", outcome);
            Assertions.assertEquals(expected, highest.get());
        }
    }

    private static void assertSequence(int maxParallelism, Function<Work, SinkAssembler> sink)
    {
        for (boolean async : List.of(false, true))
        {
            Set<Thread> threads = ConcurrentHashMap.newKeySet();
            List<Integer> published = new CopyOnWriteArrayList<>();
            runOver(12, maxParallelism, async, published, sink.apply(document -> {
                threads.add(Thread.currentThread());
                Thread.sleep(2);
                published.add(document.number());
            }));

            Assertions.assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), published);
            Assertions.assertEquals(1, threads.size());
            Assertions.assertEquals(!async, threads.contains(Thread.currentThread()));
        }
    }

    private static void assertNotCompiling(String message, Consumer<SimplePipelineBuilder<Object>> settings)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of("test-each-sink-not-compiling").registerStep(new DocumentLoader(1));
        settings.accept(builder);
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class, builder::build);
        Assertions.assertTrue(exception.getMessage().contains(message), exception.getMessage());
    }

    private static Work failsOver(int number, List<Integer> published)
    {
        return document -> {
            if (document.number() == number)
                throw new IllegalStateException("document " + number);
            published.add(document.number());
        };
    }

    /* The third of six documents can't be published */
    private static String publish(int maxParallelism, boolean async, Function<Work, Object> sink, Consumer<SinkBuilder> settings)
    {
        List<Integer> published = new CopyOnWriteArrayList<>();
        return runOver(6, maxParallelism, async, published, builder -> settings.accept(builder.sink(sink.apply(failsOver(3, published)))));
    }

    private static String runOver(int documents, int maxParallelism, boolean async, List<Integer> published, SinkAssembler sink)
    {
        return runOver(documents, maxParallelism, async, published, sink, new SimpleMeterRegistry());
    }

    private static String runOver(int documents, int maxParallelism, boolean async, SinkAssembler sink, SimpleMeterRegistry registry)
    {
        return runOver(documents, maxParallelism, async, List.of(), sink, registry);
    }

    /* What the sink published, then what came after it */
    private static String runOver(int documents, int maxParallelism, boolean async, List<Integer> published, SinkAssembler sink, SimpleMeterRegistry registry)
    {
        List<String> trace = new CopyOnWriteArrayList<>();
        run("test-each-sink-runs", builder -> builder
            .registerStep(new DocumentLoader(documents))
            .registerSink(b -> {
                sink.assemble(b);
                b.withId("tested").setAsync(async);
            })
            .registerSink((output, context) -> trace.add("other"))
            .setMaxParallelism(maxParallelism)
            .addObservabilityComponent(registry)
            .setErrorHandler((exception, output, input, context, tag) -> {
                trace.add("failed: " + exception.getClass().getSimpleName() + " " + exception.getMessage());
                return output;
            })
        );
        return published.stream().sorted().toList() + " " + String.join(" ", trace);
    }

    private static void run(String id, Consumer<SimplePipelineBuilder<Object>> settings)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of(id);
        settings.accept(builder);
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(builder::build);
        Assertions.assertDoesNotThrow(() -> pipeline.run());
        /* This waits for asynchronous sinks */
        Assertions.assertDoesNotThrow(pipeline::close);
    }

    private static double count(SimpleMeterRegistry registry, String name)
    {
        return registry.get(name).tag("sink", "tested").counter().count();
    }

    public record TranslationSink(
        List<String> published
    ) {
        @SinkConfig(id = "translation")
        public void publish(@Each Document document, @Current Translation translation, Results results, Output output)
        {
            this.published.add(document.number() + ": translation=" + translation.number() + " results=" + getNumbers(results) + " output=" + getNumbers(output.results()));
        }

        private static List<Integer> getNumbers(Results results)
        {
            return results.stream(Translation.class).map(Translation::number).toList();
        }
    }

    public record ColorSink(
        List<String> published
    ) {
        @SinkConfig(id = "color")
        public void publish(@Each Color color)
        {
            this.published.add(color.uid() + " " + color.version());
        }
    }

    public record SequentialSink(
        Work work
    ) {
        @SinkConfig(id = "sequential")
        public void publish(@Each Document document) throws Exception
        {
            this.work.accept(document);
        }
    }

    public record ParallelSink(
        Work work
    ) {
        @SinkConfig(id = "parallel")
        public void publish(@Each(parallel = true) Document document) throws Exception
        {
            this.work.accept(document);
        }
    }

    public record LimitedSink(
        Work work
    ) {
        @SinkConfig(id = "limited")
        public void publish(@Each(parallel = true, maxParallelism = 2) Document document) throws Exception
        {
            this.work.accept(document);
        }
    }

    public static class LatestSink
    {
        @SinkConfig(id = "latest")
        public void publish(@Each @Latest Document document)
        {
            Assertions.fail("There is no previous run");
        }
    }

    public static class OutputSink
    {
        @SinkConfig(id = "output")
        public void publish(Output output) {}
    }

    public static class IllegalSink
    {
        @SinkConfig(id = "illegal")
        public void publish(@Each(parallel = true, maxParallelism = 0) Document document) {}
    }
}
