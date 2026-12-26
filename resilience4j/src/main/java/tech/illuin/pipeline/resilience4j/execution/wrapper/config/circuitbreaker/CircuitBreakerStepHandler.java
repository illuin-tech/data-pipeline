package tech.illuin.pipeline.resilience4j.execution.wrapper.config.circuitbreaker;

import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.resilience4j.execution.wrapper.config.StepHandler;
import tech.illuin.pipeline.step.result.ResultView;

/**
 * @author Theo Malka (theo.malka@illuin.tech)
 */
public interface CircuitBreakerStepHandler extends StepHandler
{
    CircuitBreakerStepHandler NOOP = new CircuitBreakerStepHandler() {

        @Override
        public <I> void onError(Indexable object, I input, ResultView view, Context context, Exception e) {}

        @Override
        public <I> void onSuccess(Indexable object, I input, ResultView view, Context context) {}
    };
}
