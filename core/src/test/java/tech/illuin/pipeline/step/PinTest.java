package tech.illuin.pipeline.step;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.generic.model.A;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.generic.pipeline.step.TestEachStep;
import tech.illuin.pipeline.generic.pipeline.step.TestLoader;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.step.execution.evaluator.ResultEvaluator;
import tech.illuin.pipeline.step.result.Result;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import static tech.illuin.pipeline.generic.Tests.getResultTypes;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class PinTest
{
    @Test
    public void testPipeline_shouldHandleErrorWithPinned()
    {
        this.testPipeline_shouldHandleErrorWithPinned__runTest(ResultEvaluator.ALWAYS_CONTINUE, List.of("1", "3", "error"), 3, Optional::isPresent);
        this.testPipeline_shouldHandleErrorWithPinned__runTest(ResultEvaluator.ALWAYS_DISCARD, List.of("1", "3", "error"), 3, Optional::isPresent);
        this.testPipeline_shouldHandleErrorWithPinned__runTest(ResultEvaluator.ALWAYS_STOP, List.of("1", "3", "error"), 3, Optional::isPresent);
        this.testPipeline_shouldHandleErrorWithPinned__runTest(ResultEvaluator.ALWAYS_ABORT, List.of("1", "error"), 2, Optional::isEmpty);
    }

    private void testPipeline_shouldHandleErrorWithPinned__runTest(ResultEvaluator evaluator, List<String> tags, int resultCount, Predicate<Optional<Result>> predicate4)
    {
        Pipeline<Void> pipeline = Assertions.assertDoesNotThrow(() -> PinTest.createErrorHandledWithPinnedPipeline(evaluator));
        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertIterableEquals(tags, getResultTypes(output, output.results().current(A.class).orElseThrow()));

        Assertions.assertEquals(2, output.results().size());
        Assertions.assertEquals(resultCount, output.results().current().filter(TestResult.class::isInstance).count());

        Assertions.assertTrue(predicate4.test(output.results().current("3")));
        Assertions.assertTrue(output.results().current("error").isPresent());
    }

    public static Pipeline<Void> createErrorHandledWithPinnedPipeline(ResultEvaluator evaluator)
    {
        return Pipeline.<Void>of("test-error-handled-with-pinned")
           .registerStep(new TestLoader("b1", "b2"))
           .registerStep(builder -> builder
               .step(new TestEachStep.OfA("1", "ok"))
               .withId("step-1")
           )
           .registerStep(builder -> builder
               .step(new TestEachStep.OfA("2", b -> { throw new RuntimeException("Some error"); }))
               .withId("step-2")
               .withErrorHandler((ex, in, payload, res, ctx) -> new TestResult("error", "ko"))
               .withEvaluation(evaluator)
           )
           .registerStep(builder -> builder
               .step(new TestEachStep.OfA("3", "ok"))
               .withId("step-3")
               .setPinned(true)
           )
           .build()
        ;
    }
}
