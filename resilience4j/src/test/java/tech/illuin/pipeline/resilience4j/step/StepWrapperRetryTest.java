package tech.illuin.pipeline.resilience4j.step;

import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.PipelineException;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.generic.TestFactory;
import tech.illuin.pipeline.generic.model.A;
import tech.illuin.pipeline.generic.pipeline.step.TestResult;
import tech.illuin.pipeline.generic.pipeline.step.TestStep;
import tech.illuin.pipeline.input.indexer.SingleIndexer;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.resilience4j.execution.wrapper.RetryWrapper;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Result;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static tech.illuin.pipeline.generic.Tests.getResultTypes;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class StepWrapperRetryTest
{
    @Test
    public void testPipeline_shouldRetryException()
    {
        Pipeline<Void> pipeline = Assertions.assertDoesNotThrow(() -> StepWrapperRetryTest.createErrorRetryPipeline(() -> new RuntimeException("Some error"), ex -> true));
        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertIterableEquals(List.of("1", "2", "3"), getResultTypes(output, output.payload(A.class)));

        Assertions.assertEquals(1, output.results().size());
        Assertions.assertEquals(3, output.results().current().count());

        Assertions.assertTrue(output.results().current("1").isPresent());
        Assertions.assertTrue(output.results().current("2").isPresent());
        Assertions.assertTrue(output.results().current("3").isPresent());
    }

    @Test
    public void testPipeline_shouldRetryException_withTypeCondition_shouldMatch()
    {
        Pipeline<Void> pipeline = Assertions.assertDoesNotThrow(() -> StepWrapperRetryTest.createErrorRetryPipeline(TestException::new, ex -> ex instanceof TestException));
        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertIterableEquals(List.of("1", "2", "3"), getResultTypes(output, output.payload(A.class)));

        Assertions.assertEquals(1, output.results().size());
        Assertions.assertEquals(3, output.results().current().count());

        Assertions.assertTrue(output.results().current("1").isPresent());
        Assertions.assertTrue(output.results().current("2").isPresent());
        Assertions.assertTrue(output.results().current("3").isPresent());
    }

    @Test
    public void testPipeline_shouldRetryException_withTypeCondition_shouldNotMatch()
    {
        Pipeline<Void> pipeline = Assertions.assertDoesNotThrow(() -> StepWrapperRetryTest.createErrorRetryPipeline(TestException::new, ex -> ex instanceof RuntimeException));
        PipelineException ex = Assertions.assertThrows(PipelineException.class, pipeline::run);
        Assertions.assertTrue(ex.getCause() instanceof TestException);
    }

    @Test
    public void testPipeline_shouldOnlyRetryTheFailingItem()
    {
        List<String> calls = new ArrayList<>();
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> StepWrapperRetryTest.createEachRetryPipeline(calls));
        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals(List.of("a", "b", "b", "b", "c"), calls);
        Assertions.assertEquals(
            List.of("a", "b", "c"),
            output.results().stream(TestResult.class).filter(r -> r.name().equals("called")).map(TestResult::status).toList()
        );
    }

    public static Pipeline<Void> createErrorRetryPipeline(Supplier<Exception> errorSupplier, Predicate<Throwable> retryPredicate)
    {
        var counter = new AtomicInteger(0);
        return Pipeline.of("test-error-retry", TestFactory::initializerOfEmpty)
            .registerIndexer(SingleIndexer.auto())
            .registerStep(new TestStep<>("1", "ok"))
            .registerStep(builder -> builder
                .step(new TestStep<>("2", b -> {
                   if (counter.getAndIncrement() < 4)
                       throw errorSupplier.get();
                   return "ok";
                }))
                .withWrapper(new RetryWrapper<>(RetryConfig.custom()
                    .maxAttempts(5)
                    .waitDuration(Duration.ofMillis(500))
                    .retryOnException(retryPredicate)
                    .build()
                ))
            )
            .registerStep(new TestStep<>("3", "ok"))
            .build()
        ;
    }

    public static Pipeline<Object> createEachRetryPipeline(List<String> calls)
    {
        return Pipeline.of("test-each-retry")
            .registerStep((input, results, context) -> MultiResult.of(new TestResult("item", "a"), new TestResult("item", "b"), new TestResult("item", "c")))
            .registerStep(builder -> builder
                .step(new UnstableStep(calls))
                .withWrapper(new RetryWrapper<>(RetryConfig.custom()
                    .maxAttempts(3)
                    .waitDuration(Duration.ofMillis(1))
                    .build()
                ))
            )
            .build()
        ;
    }

    public record UnstableStep(
        List<String> calls
    ) {
        @StepConfig(id = "unstable")
        public Result call(@Each TestResult item)
        {
            this.calls.add(item.status());
            if (item.status().equals("b") && this.calls.size() < 4)
                throw new IllegalStateException("Some error");
            return new TestResult("called", item.status());
        }
    }

    private static class TestException extends Exception {}
}
