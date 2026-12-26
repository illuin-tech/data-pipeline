package tech.illuin.pipeline.execution.phase.impl;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

/**
 * The threads a pipeline has next to the one that runs it, for its asynchronous sinks.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class PipelineExecutor implements Executor, AutoCloseable
{
    /* Beware of using a ForkJoinPool, it does not play nice with the Spring ClassLoader ; if absolutely needed a custom ForkJoinWorkerThreadFactory would be required. */
    private final Executor executor;
    private final Tracer tracer;

    /**
     * @param executor closed along with the pipeline if it is an {@link ExecutorService}
     */
    public PipelineExecutor(Executor executor, Tracer tracer)
    {
        this.executor = executor;
        this.tracer = tracer;
    }

    /**
     * Runs a task with the MDC and the span of the calling thread.
     */
    @Override
    public void execute(Runnable task)
    {
        Map<String, String> mdc = MDC.getCopyOfContextMap();
        Span span = this.tracer.currentSpan();
        this.executor.execute(() -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            setMDC(mdc);
            try (Tracer.SpanInScope scope = this.tracer.withSpan(span)) {
                task.run();
            }
            finally {
                setMDC(previous);
            }
        });
    }

    private static void setMDC(Map<String, String> mdc)
    {
        if (mdc == null)
            MDC.clear();
        else
            MDC.setContextMap(mdc);
    }

    /**
     * Doesn't wait for the tasks that are still running, that is up to whoever submitted them.
     */
    @Override
    public void close()
    {
        if (this.executor instanceof ExecutorService service)
            service.shutdown();
    }
}
