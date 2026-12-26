package tech.illuin.pipeline.step.execution.wrapper;

import tech.illuin.pipeline.step.Step;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
@FunctionalInterface
public interface StepWrapper<I>
{
    Step<I> wrap(Step<I> step);

    static <I> Step<I> noOp(Step<I> step)
    {
        return step;
    }

    default StepWrapper<I> andThen(StepWrapper<I> nextWrapper)
    {
        return step -> nextWrapper.wrap(this.wrap(step));
    }
}
