package tech.illuin.pipeline.resilience4j.execution.wrapper.config.retry;

import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.resilience4j.execution.wrapper.config.StepHandler;
import tech.illuin.pipeline.step.result.ResultView;

/**
 * @author Theo Malka (theo.malka@illuin.tech)
 */
public interface RetryStepHandler extends StepHandler
{
    <I> void onRetry(Indexable object, I input, ResultView view, Context context);

    RetryStepHandler NOOP = new RetryStepHandler() {

        @Override
        public <I> void onError(Indexable object, I input, ResultView view, Context context, Exception e) {}

        @Override
        public <I> void onSuccess(Indexable object, I input, ResultView view, Context context) {}

        @Override
        public <I> void onRetry(Indexable object, I input, ResultView view, Context context) {}
    };
}
