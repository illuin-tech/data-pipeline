package tech.illuin.pipeline.resilience4j;

import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.generic.pipeline.step.TestResult;
import tech.illuin.pipeline.resilience4j.execution.wrapper.BulkheadWrapper;
import tech.illuin.pipeline.resilience4j.execution.wrapper.RateLimiterWrapper;
import tech.illuin.pipeline.sink.Sink;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.execution.wrapper.StepWrapper;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class AdmissionWrapperTest
{
    private static final BulkheadConfig singleCall = BulkheadConfig.custom()
        .maxConcurrentCalls(1)
        .maxWaitDuration(Duration.ZERO)
        .build()
    ;

    private static final RateLimiterConfig onePerPeriod = RateLimiterConfig.custom()
        .limitForPeriod(1)
        .limitRefreshPeriod(Duration.ofMinutes(1))
        .timeoutDuration(Duration.ZERO)
        .build()
    ;

    @Test
    public void testBulkheadLimitsStepsAndSinksTogether() throws Exception
    {
        var wrapper = new BulkheadWrapper<String>(singleCall);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Step<String> step = wrapper.wrap((object, input, view, context) -> {
            entered.countDown();
            Assertions.assertTrue(release.await(10, TimeUnit.SECONDS));
            return new TestResult("step", input);
        });
        List<String> calls = new ArrayList<>();
        Sink sink = (output, context) -> calls.add("sink");

        var running = new FutureTask<>(() -> step.execute(null, "first", null, null));
        Thread.startVirtualThread(running);
        try {
            Assertions.assertTrue(entered.await(5, TimeUnit.SECONDS));
            Assertions.assertThrows(BulkheadFullException.class, () -> step.execute(null, "second", null, null));
            Assertions.assertThrows(BulkheadFullException.class, () -> wrapper.wrap(sink).execute(null, null));
            Assertions.assertTrue(calls.isEmpty());
            new BulkheadWrapper<>(singleCall).wrap(sink).execute(null, null);
        }
        finally {
            release.countDown();
        }
        Assertions.assertEquals(new TestResult("step", "first"), running.get(5, TimeUnit.SECONDS));
        wrapper.wrap(sink).execute(null, null);
        Assertions.assertEquals(List.of("sink", "sink"), calls);
    }

    @Test
    public void testBulkheadReleasesPermissionAfterFailure() throws Exception
    {
        var wrapper = new BulkheadWrapper<Void>(singleCall);
        var error = new IOException("failed");
        Sink sink = wrapper.wrap((output, context) -> {
            throw error;
        });
        Assertions.assertSame(error, Assertions.assertThrows(IOException.class, () -> sink.execute(null, null)));

        var result = new TestResult("step", "ok");
        Step<Void> step = wrapper.wrap((object, input, view, context) -> result);
        Assertions.assertSame(result, step.execute(null, null, null, null));
    }

    @Test
    public void testRateLimiterSharesAndRefreshesPermissions() throws Exception
    {
        var clock = new AtomicLong();
        var wrapper = new RateLimiterWrapper<String>(RateLimiter.of("shared", onePerPeriod, clock::get));
        List<String> calls = new ArrayList<>();
        Sink sink = wrapper.wrap((output, context) -> calls.add("sink"));
        Step<String> step = wrapper.wrap((object, input, view, context) -> {
            calls.add(input);
            return new TestResult("step", input);
        });

        sink.execute(null, null);
        Assertions.assertThrows(RequestNotPermitted.class, () -> step.execute(null, "rejected", null, null));
        clock.addAndGet(onePerPeriod.getLimitRefreshPeriod().toNanos());
        Assertions.assertEquals(new TestResult("step", "accepted"), step.execute(null, "accepted", null, null));
        Assertions.assertThrows(RequestNotPermitted.class, () -> sink.execute(null, null));
        Assertions.assertEquals(List.of("sink", "accepted"), calls);
    }

    @Test
    public void testRateLimiterCountsFailedCalls() throws Exception
    {
        var wrapper = new RateLimiterWrapper<Void>(onePerPeriod);
        var error = new IOException("unavailable");
        Step<Void> step = wrapper.wrap((object, input, view, context) -> {
            throw error;
        });
        Assertions.assertSame(error, Assertions.assertThrows(IOException.class, () -> step.execute(null, null, null, null)));
        Assertions.assertThrows(RequestNotPermitted.class, () -> step.execute(null, null, null, null));

        var independent = new RateLimiterWrapper<Void>(onePerPeriod);
        var result = new TestResult("step", "ok");
        Assertions.assertSame(result, independent.wrap((object, input, view, context) -> result).execute(null, null, null, null));
    }

    @Test
    public void testPipelineAppliesLimitsAcrossRuns() throws Exception
    {
        StepWrapper<String> bulkhead = new BulkheadWrapper<>(singleCall);
        var rateLimiter = new RateLimiterWrapper<String>(onePerPeriod);
        Step<String> step = (object, input, view, context) -> new TestResult("step", input);
        List<String> published = new ArrayList<>();
        Sink sink = (output, context) -> published.add(output.results().latest(TestResult.class).orElseThrow().status());

        Assertions.assertEquals("rate-limiter.bulkhead." + step.defaultId(), bulkhead.andThen(rateLimiter).wrap(step).defaultId());
        Assertions.assertEquals("rate-limiter." + sink.defaultId(), rateLimiter.wrap(sink).defaultId());

        try (var pipeline = Pipeline.<String>of("limited")
            .registerStep(builder -> builder.step(step)
                .withWrapper(bulkhead.andThen(rateLimiter))
                .withErrorHandler((error, input, results, context) -> {
                    Assertions.assertInstanceOf(RequestNotPermitted.class, error);
                    return new TestResult("step", "fallback");
                })
            )
            .registerSink(builder -> builder.sink(sink).withWrapper(new BulkheadWrapper<>(singleCall)))
            .build())
        {
            pipeline.run("first");
            pipeline.run("second");
        }
        Assertions.assertEquals(List.of("first", "fallback"), published);
    }
}
