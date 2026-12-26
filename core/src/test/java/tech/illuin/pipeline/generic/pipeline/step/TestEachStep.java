package tech.illuin.pipeline.generic.pipeline.step;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.generic.model.A;
import tech.illuin.pipeline.generic.model.B;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.result.Result;

import java.util.function.Function;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class TestEachStep
{
    private static final Logger logger = LoggerFactory.getLogger(TestEachStep.class);

    private TestEachStep() {}

    public record OfA(
        String name,
        Function<A, String> function
    ) {
        public OfA(String name, String status)
        {
            this(name, a -> status);
        }

        @StepConfig(id = "test-step")
        public Result execute(@Each A data)
        {
            logger.info("test:{}: {}", this.name, data);
            return new TestResult(this.name, this.function.apply(data));
        }
    }

    public record OfB(
        String name,
        Function<B, String> function
    ) {
        public OfB(String name, String status)
        {
            this(name, b -> status);
        }

        @StepConfig(id = "test-step")
        public Result execute(@Each B data)
        {
            logger.info("test:{}: {}", this.name, data);
            return new TestResult(this.name, this.function.apply(data));
        }
    }
}
