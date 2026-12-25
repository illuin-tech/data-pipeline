package tech.illuin.pipeline.step.annotation.step;

import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.result.Result;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class IllegalStepEachBothScopes
{
    @StepConfig
    public Result execute(@Each @Current @Latest TestResult data)
    {
        return new TestResult("test-annotation", "ok");
    }
}
