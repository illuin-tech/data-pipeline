package tech.illuin.pipeline.resilience4j.execution.wrapper;

import tech.illuin.pipeline.context.LocalContext;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.sink.Sink;
import tech.illuin.pipeline.sink.execution.wrapper.SinkWrapper;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.execution.wrapper.StepWrapper;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.result.ResultView;

import java.util.concurrent.Callable;

/* Components are wrapped at each invocation, so the limit belongs to the wrapper, not the component returned by wrap. */
abstract class AdmissionWrapper<I> implements StepWrapper<I>, SinkWrapper
{
    private final String prefix;
    private final Admission admission;

    AdmissionWrapper(String prefix, Admission admission)
    {
        this.prefix = prefix;
        this.admission = admission;
    }

    @Override
    public Step<I> wrap(Step<I> step)
    {
        return new Step<>() {
            @Override
            public Result execute(Indexable object, I input, ResultView view, LocalContext context) throws Exception
            {
                return AdmissionWrapper.this.admission.execute(() -> step.execute(object, input, view, context));
            }

            @Override
            public String defaultId()
            {
                return AdmissionWrapper.this.prefix + "." + step.defaultId();
            }
        };
    }

    @Override
    public Sink wrap(Sink sink)
    {
        return new Sink() {
            @Override
            public void execute(Output output, LocalContext context) throws Exception
            {
                AdmissionWrapper.this.admission.execute(() -> {
                    sink.execute(output, context);
                    return null;
                });
            }

            @Override
            public String defaultId()
            {
                return AdmissionWrapper.this.prefix + "." + sink.defaultId();
            }
        };
    }

    @FunctionalInterface
    interface Admission
    {
        <T> T execute(Callable<T> call) throws Exception;
    }
}
