package tech.illuin.pipeline.step.builder;

import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.context.LocalContext;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.execution.condition.StepCondition;
import tech.illuin.pipeline.step.execution.error.StepErrorHandler;
import tech.illuin.pipeline.step.execution.evaluator.ResultEvaluator;
import tech.illuin.pipeline.step.execution.evaluator.StepStrategy;
import tech.illuin.pipeline.step.execution.wrapper.StepWrapper;
import tech.illuin.pipeline.step.result.ItemSelector;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.result.ResultView;
import tech.illuin.pipeline.step.result.Results;

import java.util.Optional;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class StepDescriptor<I>
{
    private final String id;
    private final Step<I> step;
    private final ItemSelector each;
    private final boolean parallel;
    private final int maxParallelism;
    private final boolean pinned;
    private final StepWrapper<I> executionWrapper;
    private final StepCondition activationPredicate;
    private final ResultEvaluator resultEvaluator;
    private final StepErrorHandler errorHandler;

    @SuppressWarnings("ParameterNumber")
    StepDescriptor(
        String id,
        Step<I> step,
        ItemSelector each,
        boolean parallel,
        int maxParallelism,
        boolean pinned,
        StepWrapper<I> executionWrapper,
        StepCondition activationPredicate,
        ResultEvaluator resultEvaluator,
        StepErrorHandler errorHandler
    ) {
        this.id = id;
        this.step = step;
        this.each = each;
        this.parallel = parallel;
        this.maxParallelism = maxParallelism;
        this.pinned = pinned;
        this.executionWrapper = executionWrapper;
        this.activationPredicate = activationPredicate;
        this.resultEvaluator = resultEvaluator;
        this.errorHandler = errorHandler;
    }

    public Result execute(Indexable data, I input, ResultView results, LocalContext ctx) throws Exception
    {
        return this.executionWrapper.wrap(this.step).execute(data, input, results, ctx);
    }

    public boolean canExecute(Indexable indexable, Context ctx)
    {
        return this.activationPredicate.canExecute(indexable, ctx);
    }

    public StepStrategy postEvaluation(Result result, Indexable object, I input, LocalContext ctx)
    {
        return this.resultEvaluator.evaluate(result, object, input, ctx);
    }

    public Result handleException(Exception ex, I input, Results results, LocalContext ctx) throws Exception
    {
        return this.errorHandler.handle(ex, input, results, ctx);
    }

    public String id()
    {
        return this.id;
    }

    public boolean isPinned()
    {
        return this.pinned;
    }

    public Step<I> step()
    {
        return this.step;
    }

    /**
     * @return the results the step runs over, empty if it doesn't have an {@link tech.illuin.pipeline.annotation.Each} argument
     */
    public Optional<ItemSelector> each()
    {
        return Optional.ofNullable(this.each);
    }

    /**
     * @return whether the step can run over several results at the same time
     */
    public boolean isParallel()
    {
        return this.parallel;
    }

    /**
     * @return how many results a parallel step can run over at the same time, the pipeline may allow less
     */
    public int maxParallelism()
    {
        return this.maxParallelism;
    }

    public StepWrapper<I> executionWrapper()
    {
        return this.executionWrapper;
    }

    public StepCondition activationPredicate()
    {
        return this.activationPredicate;
    }

    public ResultEvaluator resultEvaluator()
    {
        return this.resultEvaluator;
    }

    public StepErrorHandler errorHandler()
    {
        return this.errorHandler;
    }
}
