package tech.illuin.pipeline.resilience4j.step;

import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.PipelineException;
import tech.illuin.pipeline.resilience4j.execution.wrapper.TimeLimiterWrapper;
import tech.illuin.pipeline.generic.pipeline.step.TestResult;
import tech.illuin.pipeline.generic.pipeline.step.TestStep;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.step.builder.StepAssembler;
import tech.illuin.pipeline.step.builder.StepBuilder;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static tech.illuin.pipeline.generic.Tests.getResultTypes;
import static tech.illuin.pipeline.generic.Tests.sleep;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class StepWrapperTimeLimitTest
{
    @Test
    public void testPipeline_shouldTimeout()
    {
        Pipeline<?> pipeline = Assertions.assertDoesNotThrow(() -> createTimeoutPipeline(StepWrapperTimeLimitTest::addTimeLimitedStep));

        PipelineException ex = Assertions.assertThrows(PipelineException.class, pipeline::run);
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertTrue(ex.getCause() instanceof TimeoutException);
    }

    @Test
    public void testPipeline_shouldTimeoutThenBeHandled()
    {
        Pipeline<?> pipeline = Assertions.assertDoesNotThrow(() -> createTimeoutPipeline(StepWrapperTimeLimitTest::addTimeLimitedStepWithErrorHandler));
        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertIterableEquals(List.of("1", "3", "timed-out"), getResultTypes(output));

        Assertions.assertEquals(1, output.results().size());
        Assertions.assertEquals(3, output.results().current().count());

        Assertions.assertTrue(output.results().current("1").isPresent());
        Assertions.assertTrue(output.results().current("timed-out").isPresent());
        Assertions.assertTrue(output.results().current("3").isPresent());
    }

    @Test
    public void testPipeline_shouldInterruptStep_pastTimeLimit()
    {
        CountDownLatch interrupted = new CountDownLatch(1);
        Pipeline<?> pipeline = Assertions.assertDoesNotThrow(() -> createTimeoutPipeline(builder -> builder
            .step((object, input, results, context) -> {
                try {
                    Thread.sleep(20_000);
                }
                catch (InterruptedException e) {
                    interrupted.countDown();
                }
                return new TestResult("2", "ok");
            })
            .withWrapper(new TimeLimiterWrapper<>(TimeLimiterConfig.custom().timeoutDuration(Duration.ofMillis(100)).build()))
        ));

        Assertions.assertThrows(PipelineException.class, pipeline::run);
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertTrue(Assertions.assertDoesNotThrow(() -> interrupted.await(5, TimeUnit.SECONDS)));
    }

    @Test
    public void testPipeline_shouldNotCountWaitForThread()
    {
        /* The common pool belongs to the whole application, which may keep all of it busy */
        CountDownLatch busy = new CountDownLatch(ForkJoinPool.getCommonPoolParallelism());
        CountDownLatch over = new CountDownLatch(1);
        for (long i = busy.getCount(); i > 0; i--)
            ForkJoinPool.commonPool().submit(() -> {
                busy.countDown();
                over.await();
                return null;
            });

        Pipeline<?> pipeline = Assertions.assertDoesNotThrow(() -> createTimeoutPipeline(builder -> builder
            .step(new TestStep<>("2", "ok"))
            .withWrapper(new TimeLimiterWrapper<>(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(2)).build()))
        ));
        try {
            Assertions.assertTrue(Assertions.assertDoesNotThrow(() -> busy.await(5, TimeUnit.SECONDS)));
            Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());

            Assertions.assertIterableEquals(List.of("1", "2", "3"), getResultTypes(output));
        }
        finally {
            over.countDown();
        }
        Assertions.assertDoesNotThrow(pipeline::close);
    }

    public static Pipeline<?> createTimeoutPipeline(StepAssembler<Object> timeLimitedAssembler)
    {
        return Pipeline.of("test-error-timelimit")
            .registerStep(new TestStep<>("1", "ok"))
            .registerStep(timeLimitedAssembler)
            .registerStep(new TestStep<>("3", "ok"))
            .build()
        ;
    }

    public static void addTimeLimitedStep(StepBuilder<?> builder)
    {
        builder
            .step(new TestStep<>("2", b -> {
                sleep(Duration.ofMillis(300));
                return "ok";
            }))
            .withWrapper(new TimeLimiterWrapper<>(TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(100))
                .build()
            ))
        ;
    }

    public static void addTimeLimitedStepWithErrorHandler(StepBuilder<?> builder)
    {
        addTimeLimitedStep(builder);
        builder.withErrorHandler((exception, input, results, context) -> new TestResult("timed-out", "ko"));
    }
}
