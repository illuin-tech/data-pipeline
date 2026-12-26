package tech.illuin.pipeline.sink.builder;

import tech.illuin.pipeline.context.LocalContext;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.sink.Sink;
import tech.illuin.pipeline.sink.execution.error.SinkErrorHandler;
import tech.illuin.pipeline.sink.execution.wrapper.SinkWrapper;
import tech.illuin.pipeline.sink.runner.SinkRunner;
import tech.illuin.pipeline.step.result.Item;
import tech.illuin.pipeline.step.result.ItemSelector;

import java.util.Optional;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class SinkDescriptor
{
    private final String id;
    private final Sink sink;
    private final ItemSelector each;
    private final boolean parallel;
    private final int maxParallelism;
    private final boolean isAsync;
    private final SinkWrapper executionWrapper;
    private final SinkErrorHandler errorHandler;

    @SuppressWarnings("ParameterNumber")
    SinkDescriptor(
        String id,
        Sink sink,
        ItemSelector each,
        boolean parallel,
        int maxParallelism,
        boolean isAsync,
        SinkWrapper executionWrapper,
        SinkErrorHandler errorHandler
    ) {
        this.id = id;
        this.sink = sink;
        this.each = each;
        this.parallel = parallel;
        this.maxParallelism = maxParallelism;
        this.isAsync = isAsync;
        this.executionWrapper = executionWrapper;
        this.errorHandler = errorHandler;
    }

    public void execute(Indexable indexed, Output output, LocalContext ctx) throws Exception
    {
        /* Bound before being wrapped, so that a retry is about a single result */
        Sink bound = indexed instanceof Item item && this.sink instanceof SinkRunner runner ? runner.over(item) : this.sink;
        this.executionWrapper.wrap(bound).execute(output, ctx);
    }

    public void handleException(Exception ex, Output output, LocalContext ctx) throws Exception
    {
        this.errorHandler.handle(ex, output, ctx);
    }

    @SuppressWarnings("IllegalCatch")
    public void handleExceptionThenSwallow(Exception ex, Output output, LocalContext ctx)
    {
        try {
            this.handleException(ex, output, ctx);
        }
        catch (InterruptedException e) {
            /* The sink may have other results to go through, they have to know */
            Thread.currentThread().interrupt();
        }
        catch (Exception ignore) {}
    }

    public String id()
    {
        return id;
    }

    /**
     * @return the results the sink runs over, empty if it doesn't have an {@link tech.illuin.pipeline.annotation.Each} argument
     */
    public Optional<ItemSelector> each()
    {
        return Optional.ofNullable(this.each);
    }

    /**
     * @return whether the sink can run over several results at the same time
     */
    public boolean isParallel()
    {
        return this.parallel;
    }

    /**
     * @return how many results a parallel sink can run over at the same time, the pipeline may allow less
     */
    public int maxParallelism()
    {
        return this.maxParallelism;
    }

    public boolean isAsync()
    {
        return this.isAsync;
    }

    public Sink sink()
    {
        return this.sink;
    }

    public SinkWrapper executionWrapper()
    {
        return this.executionWrapper;
    }

    public SinkErrorHandler errorHandler()
    {
        return this.errorHandler;
    }
}
