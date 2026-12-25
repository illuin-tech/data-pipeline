package tech.illuin.pipeline.step.annotation.step;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.step.annotation.PipelineStepAnnotationTest.TestObject;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.result.Result;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class StepWithEach
{
    private static final Logger logger = LoggerFactory.getLogger(StepWithEach.class);

    @StepConfig(id = "step-with_each")
    public Result execute(@Each TestObject object)
    {
        logger.info("each: {}", object);
        return new TestResult("annotation-test", object.uid());
    }

    public static class LatestScope
    {
        @StepConfig(id = "step-with_each+latest")
        public Result execute(@Each @Latest TestObject object)
        {
            logger.info("each latest: {}", object);
            return new TestResult("annotation-test", object.uid());
        }
    }

    public static class Named
    {
        @StepConfig(id = "step-with_each+named")
        public Result execute(@Each @Current(name = "annotation-named") TestResult result)
        {
            logger.info("each named: {}", result);
            return new TestResult("annotation-test", "each(" + result.status() + ")");
        }
    }
}
