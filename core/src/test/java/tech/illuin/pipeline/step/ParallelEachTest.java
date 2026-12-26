package tech.illuin.pipeline.step;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.MDC;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.PipelineResult;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.builder.SimplePipelineBuilder;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.builder.StepAssembler;
import tech.illuin.pipeline.step.builder.StepBuilder;
import tech.illuin.pipeline.step.execution.error.StepErrorHandler;
import tech.illuin.pipeline.step.execution.evaluator.ResultEvaluator;
import tech.illuin.pipeline.step.execution.evaluator.StepStrategy;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.result.ResultView;
import tech.illuin.pipeline.step.variant.InputStep;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static tech.illuin.pipeline.generic.Tests.sleep;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class ParallelEachTest
{
    @Test
    public void testPipeline_shouldRunAsFarAsPipelineAllows()
    {
        assertOverlap(3, 3, work -> builder -> builder.step(new ParallelStep(work)));
        assertOverlap(4, 4, work -> builder -> builder.step(new SequentialStep(work)).setParallel(true));
        assertOverlap(3, 3, work -> builder -> builder.step(new ParallelStep(work)).setMaxParallelism(4));
    }

    @Test
    public void testPipeline_shouldRunAsFarAsStepAllows()
    {
        assertOverlap(2, 8, work -> builder -> builder.step(new LimitedStep(work)));
        assertOverlap(3, 8, work -> builder -> builder.step(new ParallelStep(work)).setMaxParallelism(3));
        assertOverlap(4, 8, work -> builder -> builder.step(new LimitedStep(work)).setMaxParallelism(4));
    }

    @Test
    public void testPipeline_shouldRunOneAfterTheOther()
    {
        assertSequence(1, work -> builder -> builder.step(new ParallelStep(work)));
        assertSequence(8, work -> builder -> builder.step(new ParallelStep(work)).setMaxParallelism(1));
        assertSequence(8, work -> builder -> builder.step(new SequentialStep(work)));
        assertSequence(8, work -> builder -> builder.step(new SequentialStep(work)).setMaxParallelism(4));
        assertSequence(8, work -> builder -> builder.step(new LimitedStep(work)).setParallel(false));
    }

    @Test
    public void testPipeline_shouldNotCompile()
    {
        assertNotCompiling("maximum parallelism of a pipeline", builder -> builder.setMaxParallelism(0));
        assertNotCompiling("maximum parallelism of a step", builder -> builder.registerStep(new IllegalStep()));
        assertNotCompiling("maximum parallelism of a step", builder -> builder.registerStep(b -> b.step(new ParallelStep(document -> {})).setMaxParallelism(0)));
        /* These two run once */
        assertNotCompiling("expected to have an @Each argument", builder -> builder.registerStep(b -> b.step(new SummaryLoader()).setParallel(true)));
        assertNotCompiling("expected to have an @Each argument", builder -> builder.registerStep(b -> b.step(traces("step", new ArrayList<>())).setParallel(true)));
    }

    @Test
    public void testPipeline_shouldRegisterResults_onceAllRunsAreOver()
    {
        for (int maxParallelism : List.of(1, 4))
        {
            Output output = run("test-parallel-summary", builder -> builder
                .registerStep(new SummaryLoader())
                .registerStep(new DocumentLoader(3))
                .registerStep(new SummaryStep())
                .setMaxParallelism(maxParallelism)
            );

            /* Each run completes the summary from before the step */
            Assertions.assertEquals(List.of(List.of(), List.of(1), List.of(2), List.of(3)), output.results().stream(Summary.class).map(Summary::documents).toList());
            Assertions.assertEquals(List.of(3), output.results().current(Summary.class).map(Summary::documents).orElse(null));
        }
    }

    @Test
    public void testPipeline_shouldKeepWhatComesBeforeFailure()
    {
        CountDownLatch fifth = new CountDownLatch(1);
        assertOutcome("[1, 2] failed: IllegalStateException document 3", builder -> {}, document -> {
            if (document.number() == 5)
                fifth.countDown();
            /* When they overlap, the fifth one is the first to fail */
            if (document.number() == 3)
                fifth.await(20, TimeUnit.MILLISECONDS);
            if (document.number() == 3 || document.number() == 5)
                throw new IllegalStateException("document " + document.number());
        });
    }

    @Test
    public void testPipeline_shouldKeepWhatComesBeforeFailure_inEvaluator()
    {
        assertOutcome("[1, 2] failed: IllegalStateException document 3", builder -> builder.withEvaluation((result, object, input, context) -> {
            if (((Translation) result).number() == 3)
                throw new IllegalStateException("document 3");
            return StepStrategy.CONTINUE;
        }), document -> {});
    }

    @Test
    public void testPipeline_shouldFail_withoutStrategy()
    {
        for (int maxParallelism : List.of(1, 4))
        {
            String outcome = runOver(6, maxParallelism, builder -> builder
                .step(new ParallelStep(document -> {}))
                .withEvaluation((result, object, input, context) -> null)
            );
            Assertions.assertTrue(outcome.startsWith("[] failed: NullPointerException"), outcome);
        }
    }

    @Test
    public void testPipeline_shouldThrowErrors()
    {
        for (int maxParallelism : List.of(1, 4))
            Assertions.assertThrows(StackOverflowError.class, () -> runOver(6, maxParallelism, builder -> builder
                .step(new ParallelStep(document -> {}))
                .withEvaluation((result, object, input, context) -> { throw new StackOverflowError(); })
            ));
    }

    @Test
    public void testPipeline_shouldGoOn_afterHandledFailure()
    {
        StepErrorHandler handler = (exception, input, results, context) -> new Translation(-1);
        assertOutcome("[1, 2, -1, 4, 5, 6] step pinned sink", builder -> builder.withErrorHandler(handler), document -> {
            if (document.number() == 3)
                throw new IllegalStateException("document 3");
        });
    }

    @Test
    public void testPipeline_shouldFollowStrategy()
    {
        Map<StepStrategy, String> outcomes = Map.of(
            StepStrategy.CONTINUE, "[1, 2, 3, 4, 5, 6] step pinned sink",
            StepStrategy.SKIP, "[1, 2, 4, 5, 6] step pinned sink",
            StepStrategy.STOP, "[1, 2, 3] pinned sink",
            StepStrategy.ABORT, "[1, 2, 3] sink",
            StepStrategy.EXIT, "[1, 2, 3]"
        );
        outcomes.forEach((strategy, expected) -> assertOutcome(
            expected,
            builder -> builder.withEvaluation((result, object, input, context) -> ((Translation) result).number() == 3 ? strategy : StepStrategy.CONTINUE),
            document -> {}
        ));
    }

    @Test
    public void testPipeline_shouldNotStartOthers_onceStopped()
    {
        assertStopped("[1] pinned sink", (result, object, input, context) -> StepStrategy.STOP);
        assertStopped("[1] sink", (result, object, input, context) -> StepStrategy.ABORT);
        assertStopped("[1]", (result, object, input, context) -> StepStrategy.EXIT);
        assertStopped("[] failed: IllegalStateException stop", (result, object, input, context) -> { throw new IllegalStateException("stop"); });
    }

    @Test
    public void testPipeline_shouldWaitForOthers_afterFailure()
    {
        CountDownLatch started = new CountDownLatch(1);
        AtomicInteger over = new AtomicInteger(0);
        String outcome = runOver(2, 2, builder -> builder.step(new ParallelStep(document -> {
            if (document.number() == 1)
            {
                started.await();
                throw new IllegalStateException("document 1");
            }
            started.countDown();
            Thread.sleep(50);
            over.incrementAndGet();
        })));

        Assertions.assertEquals("[] failed: IllegalStateException document 1", outcome);
        Assertions.assertEquals(1, over.get());
    }

    @Test
    public void testPipeline_shouldInterruptOthers()
    {
        /* The calling thread is either running over a document as well, or waiting for the others */
        assertInterruption(() -> Thread.sleep(20_000));
        assertInterruption(() -> {});
    }

    @Test
    public void testPipeline_shouldKeepWhatComesBeforeInterruption()
    {
        Work work = document -> {
            if (document.number() == 3)
                Thread.currentThread().interrupt();
            Thread.sleep(1);
        };
        for (Object step : List.of(new SequentialStep(work), new ParallelStep(work)))
        {
            Assertions.assertEquals("[1, 2] failed: InterruptedException sleep interrupted", runOver(6, 1, builder -> builder.step(step)));
            Assertions.assertFalse(Thread.interrupted());
        }
    }

    @Test
    public void testPipeline_shouldNotLoseInterruption()
    {
        for (Object step : List.of(new SequentialStep(document -> {}), new ParallelStep(document -> {})))
        {
            /* Nothing in the run notices, so that is up to the caller */
            Thread.currentThread().interrupt();
            Assertions.assertEquals("[1, 2, 3, 4, 5, 6] step pinned sink", runOver(6, 1, builder -> builder.step(step)));
            Assertions.assertTrue(Thread.interrupted());
        }
    }

    @Test
    public void testPipeline_shouldGoOn_withoutThreads()
    {
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService busy = Executors.newFixedThreadPool(1); ExecutorService closed = Executors.newFixedThreadPool(1))
        {
            busy.submit(() -> release.await(10, TimeUnit.SECONDS));
            closed.shutdown();
            Executor full = task -> { throw new RejectedExecutionException("full"); };

            for (Executor executor : List.<Executor>of(busy, closed, full, Runnable::run))
            {
                Output output = run("test-parallel-executor", builder -> builder
                    .registerStep(new DocumentLoader(6))
                    .registerStep(new ParallelStep(document -> {}))
                    .setMaxParallelism(4)
                    .setExecutor(executor)
                );
                Assertions.assertEquals(List.of(1, 2, 3, 4, 5, 6), getTranslations(output));
            }
            release.countDown();
        }
    }

    @Test
    public void testPipeline_shouldSupportNestedPipelines_onTheSameThread()
    {
        try (ExecutorService executor = Executors.newFixedThreadPool(1))
        {
            Pipeline<Object> nested = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-parallel-nested")
                .registerStep(new DocumentLoader(3))
                .registerStep(new ParallelStep(document -> Thread.sleep(1)))
                .setMaxParallelism(4)
                .setExecutor(executor)
                .build()
            );
            Output output = run("test-parallel-enclosing", builder -> builder
                .registerStep(new DocumentLoader(5))
                .registerStep(new NestedStep(nested))
                .setMaxParallelism(4)
                .setExecutor(executor)
            );
            Assertions.assertDoesNotThrow(nested::close);

            Assertions.assertEquals(5 * 3, getTranslations(output).size());
        }
    }

    @Test
    public void testPipeline_shouldOnlyCreateExecutor_ifNeeded()
    {
        List<ExecutorService> executors = new ArrayList<>();
        Consumer<SimplePipelineBuilder<Object>> settings = builder -> builder.registerStep(new DocumentLoader(2)).setExecutorProvider(() -> {
            executors.add(Executors.newFixedThreadPool(2));
            return executors.getLast();
        });

        run("test-parallel-not-allowed", settings.andThen(builder -> builder.registerStep(new ParallelStep(document -> {}))));
        run("test-parallel-not-flagged", settings.andThen(builder -> builder.registerStep(new SequentialStep(document -> {})).setMaxParallelism(4)));
        Assertions.assertEquals(0, executors.size());

        run("test-parallel-needed", settings.andThen(builder -> builder.registerStep(new ParallelStep(document -> {})).setMaxParallelism(4)));
        Assertions.assertEquals(1, executors.size());
        Assertions.assertTrue(executors.getFirst().isShutdown());
    }

    @Test
    public void testPipeline_shouldCarryMDC()
    {
        CyclicBarrier barrier = new CyclicBarrier(3);
        Map<Thread, Map<String, String>> contexts = new ConcurrentHashMap<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2))
        {
            MDC.put("request", "42");
            run("test-parallel-mdc", builder -> builder
                .registerStep(new DocumentLoader(3))
                .registerStep(new ParallelStep(document -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    contexts.put(Thread.currentThread(), MDC.getCopyOfContextMap());
                }))
                .setMaxParallelism(3)
                .setExecutor(executor)
            );

            Assertions.assertEquals(3, contexts.size());
            Assertions.assertEquals(
                Set.of(Map.of("request", "42", "pipeline", "test-parallel-mdc", "author", "anonymous", "step", "parallel")),
                Set.copyOf(contexts.values())
            );
            Assertions.assertEquals(Map.of("request", "42"), MDC.getCopyOfContextMap());
        }
        finally {
            MDC.clear();
        }
    }

    @Test
    public void testPipeline_shouldReturnTheSame_whateverPipelineAllows()
    {
        for (int seed = 0; seed < 150; seed++)
            Assertions.assertEquals(runRandomly(seed, 1), runRandomly(seed, 4), "Seed " + seed);
    }

    /* The steps return something that depends on what they see, and some of their runs fail or stop the pipeline */
    private static String runRandomly(int seed, int maxParallelism)
    {
        Random random = new Random(seed);
        List<String> failures = new ArrayList<>();
        Output output = run("test-parallel-random", builder -> {
            builder.registerStep(new ColorLoader());
            for (int i = 0; i < 3; i++)
            {
                RandomStep step = new RandomStep(seed + "-" + i);
                boolean pinned = random.nextInt(4) == 0;
                StepErrorHandler handler = random.nextBoolean() ? StepErrorHandler.RETHROW_ALL : (exception, input, results, context) -> new Color("c0", exception.getMessage());
                builder.registerStep(b -> b.step(step).setPinned(pinned).withErrorHandler(handler).withEvaluation((result, object, input, context) -> step.evaluate(object)));
            }
            builder.setMaxParallelism(maxParallelism);
            builder.setErrorHandler((exception, partial, input, context, tag) -> {
                failures.add(exception.getMessage());
                return partial;
            });
        });
        return output.results().stream().toList() + " " + output.results().current().toList() + " " + failures;
    }

    /* The runs wait for one another, they only get through if as many of them as expected overlap */
    private static void assertOverlap(int expected, int maxParallelism, Function<Work, StepAssembler<Object>> step)
    {
        CyclicBarrier barrier = new CyclicBarrier(expected);
        AtomicInteger current = new AtomicInteger(0);
        AtomicInteger highest = new AtomicInteger(0);
        String outcome = runOver(12, maxParallelism, step.apply(document -> {
            highest.accumulateAndGet(current.incrementAndGet(), Math::max);
            Thread.sleep(2);
            barrier.await(10, TimeUnit.SECONDS);
            current.decrementAndGet();
        }));

        Assertions.assertEquals("[1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] step pinned sink", outcome);
        Assertions.assertEquals(expected, highest.get());
    }

    private static void assertSequence(int maxParallelism, Function<Work, StepAssembler<Object>> step)
    {
        Set<Thread> threads = ConcurrentHashMap.newKeySet();
        String outcome = runOver(12, maxParallelism, step.apply(document -> {
            threads.add(Thread.currentThread());
            Thread.sleep(2);
        }));

        Assertions.assertEquals("[1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] step pinned sink", outcome);
        Assertions.assertEquals(Set.of(Thread.currentThread()), threads);
    }

    /* The outcome is the same without the flag, in a pipeline that doesn't allow several runs at the same time, and in one that does */
    private static void assertOutcome(String expected, Consumer<StepBuilder<Object>> settings, Work work)
    {
        Assertions.assertEquals(expected, runOver(6, 1, builder -> settings.accept(builder.step(new SequentialStep(work)))));
        Assertions.assertEquals(expected, runOver(6, 1, builder -> settings.accept(builder.step(new ParallelStep(work)))));
        Assertions.assertEquals(expected, runOver(6, 6, builder -> settings.accept(builder.step(new ParallelStep(work)))));
    }

    /* The step may have started to run over the documents that follow, but not over all of them */
    private static void assertStopped(String expected, ResultEvaluator evaluator)
    {
        AtomicInteger runs = new AtomicInteger(0);
        String outcome = runOver(1000, 4, builder -> builder
            .step(new ParallelStep(document -> {
                runs.incrementAndGet();
                Thread.sleep(1);
            }))
            .withEvaluation(evaluator)
        );

        Assertions.assertEquals(expected, outcome);
        Assertions.assertTrue(runs.get() < 1000, "The step ran over all documents");
    }

    /* The pipeline is interrupted while its step runs over four documents, it has to stop the runs on other threads and to wait for them */
    private static void assertInterruption(Pause ownRun)
    {
        Thread caller = Thread.currentThread();
        CountDownLatch started = new CountDownLatch(4);
        AtomicInteger interrupted = new AtomicInteger(0);
        Thread.ofVirtual().start(() -> {
            Assertions.assertDoesNotThrow(() -> started.await());
            sleep(Duration.ofMillis(20));
            caller.interrupt();
        });
        String outcome = runOver(4, 4, builder -> builder.step(new ParallelStep(document -> {
            started.countDown();
            started.await();
            if (Thread.currentThread() == caller)
                ownRun.take();
            else
            {
                Assertions.assertThrows(InterruptedException.class, () -> Thread.sleep(20_000));
                sleep(Duration.ofMillis(20));
                interrupted.incrementAndGet();
            }
        })));

        Assertions.assertTrue(outcome.contains("failed: InterruptedException"), outcome);
        Assertions.assertEquals(3, interrupted.get());
        Assertions.assertFalse(Thread.interrupted());
    }

    private static void assertNotCompiling(String message, Consumer<SimplePipelineBuilder<Object>> settings)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of("test-parallel-not-compiling").registerStep(new DocumentLoader(1));
        settings.accept(builder);
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class, builder::build);
        Assertions.assertTrue(exception.getMessage().contains(message), exception.getMessage());
    }

    /* What the step returned, then what came after it */
    private static String runOver(int documents, int maxParallelism, StepAssembler<Object> step)
    {
        List<String> trace = new ArrayList<>();
        Output output = run("test-parallel", builder -> builder
            .registerStep(new DocumentLoader(documents))
            .registerStep(step)
            .registerStep(traces("step", trace))
            .registerStep(b -> b.step(traces("pinned", trace)).setPinned(true))
            .registerSink((out, context) -> trace.add("sink"))
            .setMaxParallelism(maxParallelism)
            .setErrorHandler((exception, partial, input, context, tag) -> {
                trace.add("failed: " + exception.getClass().getSimpleName() + " " + exception.getMessage());
                return partial;
            })
        );
        return (getTranslations(output) + " " + String.join(" ", trace)).trim();
    }

    private static Output run(String id, Consumer<SimplePipelineBuilder<Object>> settings)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of(id);
        settings.accept(builder);
        try (Pipeline<Object> pipeline = builder.build()) {
            return pipeline.run(null);
        }
        catch (Exception e) {
            return Assertions.fail(e);
        }
    }

    private static InputStep<Object> traces(String name, List<String> trace)
    {
        return (input, results, context) -> {
            trace.add(name);
            return MultiResult.empty();
        };
    }

    private static List<Integer> getTranslations(Output output)
    {
        return output.results().stream(Translation.class).map(Translation::number).toList();
    }

    public interface Work
    {
        void accept(Document document) throws Exception;
    }

    public interface Pause
    {
        void take() throws InterruptedException;
    }

    public record DocumentLoader(
        int documents
    ) {
        @StepConfig(id = "document-loader")
        public List<Document> load()
        {
            return IntStream.rangeClosed(1, this.documents).mapToObj(Document::new).toList();
        }
    }

    public record SequentialStep(
        Work work
    ) {
        @StepConfig(id = "sequential")
        public Translation translate(@Each Document document) throws Exception
        {
            this.work.accept(document);
            return new Translation(document.number());
        }
    }

    public record ParallelStep(
        Work work
    ) {
        @StepConfig(id = "parallel")
        public Translation translate(@Each(parallel = true) Document document) throws Exception
        {
            return new SequentialStep(this.work).translate(document);
        }
    }

    public record LimitedStep(
        Work work
    ) {
        @StepConfig(id = "limited")
        public Translation translate(@Each(parallel = true, maxParallelism = 2) Document document) throws Exception
        {
            return new SequentialStep(this.work).translate(document);
        }
    }

    public static class IllegalStep
    {
        @StepConfig(id = "illegal")
        public Translation translate(@Each(parallel = true, maxParallelism = 0) Document document)
        {
            return new Translation(document.number());
        }
    }

    public record NestedStep(
        Pipeline<Object> nested
    ) {
        @StepConfig(id = "nested")
        public PipelineResult run(@Each(parallel = true) Document document) throws Exception
        {
            return new PipelineResult(this.nested.run(null));
        }
    }

    public static class SummaryLoader
    {
        @StepConfig(id = "summary-loader")
        public Summary load()
        {
            return new Summary("summary", List.of());
        }
    }

    public static class SummaryStep
    {
        @StepConfig(id = "summary")
        public Summary complete(@Each(parallel = true) Document document, @Current Summary summary)
        {
            return new Summary(summary.uid(), Stream.concat(summary.documents().stream(), Stream.of(document.number())).toList());
        }
    }

    public static class ColorLoader
    {
        @StepConfig(id = "color-loader")
        public List<Color> load()
        {
            return IntStream.range(0, 5).mapToObj(i -> new Color("c" + i, "0")).toList();
        }
    }

    public record RandomStep(
        String id
    ) {
        @StepConfig
        public List<Color> run(@Each(parallel = true) Color color, ResultView results) throws Exception
        {
            int seen = (this.id + color + results.stream().toList()).hashCode();
            Random random = new Random(seen);
            Thread.sleep(0, random.nextInt(50_000));
            if (random.nextInt(20) == 0)
                throw new IllegalStateException(this.id + " " + color);
            return random.ints(random.nextInt(4), 0, 8).mapToObj(i -> new Color("c" + i, Integer.toHexString(seen))).toList();
        }

        private StepStrategy evaluate(Object object)
        {
            return switch (new Random((this.id + object).hashCode()).nextInt(30)) {
                case 0 -> StepStrategy.STOP;
                case 1 -> StepStrategy.ABORT;
                case 2 -> StepStrategy.EXIT;
                case 3, 4 -> StepStrategy.DISCARD_AND_CONTINUE;
                case 5, 6 -> StepStrategy.SKIP;
                default -> StepStrategy.CONTINUE;
            };
        }
    }

    public record Document(
        int number
    ) implements Result {}

    public record Translation(
        int number
    ) implements Result {}

    public record Summary(
        String uid,
        List<Integer> documents
    ) implements Indexable, Result {}

    public record Color(
        String uid,
        String version
    ) implements Indexable, Result {}
}
