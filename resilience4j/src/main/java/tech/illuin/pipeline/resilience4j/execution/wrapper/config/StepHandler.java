package tech.illuin.pipeline.resilience4j.execution.wrapper.config;

import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.step.result.ResultView;

/**
 * @author Theo Malka (theo.malka@illuin.tech)
 */
public interface StepHandler
{
    <I> void onError(Indexable object, I input, ResultView view, Context context, Exception e);

    <I> void onSuccess(Indexable object, I input, ResultView view, Context context);
}
