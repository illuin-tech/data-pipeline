package tech.illuin.pipeline.execution.phase.impl;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.context.ComponentContext;
import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.context.LocalContext;
import tech.illuin.pipeline.execution.phase.IO;
import tech.illuin.pipeline.execution.phase.PipelinePhase;
import tech.illuin.pipeline.execution.phase.PipelineStrategy;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.input.uid_generator.UIDGenerator;
import tech.illuin.pipeline.metering.manager.ObservabilityManager;
import tech.illuin.pipeline.metering.tag.MetricTags;
import tech.illuin.pipeline.output.ComponentFamily;
import tech.illuin.pipeline.output.ComponentTag;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.output.PipelineTag;
import tech.illuin.pipeline.sink.builder.SinkDescriptor;
import tech.illuin.pipeline.sink.metering.SinkMarkerManager;
import tech.illuin.pipeline.sink.metering.SinkMetrics;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SinkPhase<I> implements PipelinePhase<I>
{
    private final String pipelineId;
    private final List<SinkDescriptor> sinks;
    private final PipelineExecutor executor;
    private final int closeTimeout;
    private final UIDGenerator uidGenerator;
    private final ObservabilityManager observabilityManager;
    private final Set<CompletableFuture<Void>> pending;

    private static final Logger logger = LoggerFactory.getLogger(SinkPhase.class);

    public SinkPhase(
        String pipelineId,
        List<SinkDescriptor> sinks,
        PipelineExecutor executor,
        int closeTimeout,
        UIDGenerator uidGenerator,
        ObservabilityManager observabilityManager
    ) {
        this.pipelineId = pipelineId;
        this.sinks = sinks;
        this.executor = executor;
        this.closeTimeout = closeTimeout;
        this.uidGenerator = uidGenerator;
        this.observabilityManager = observabilityManager;
        this.pending = ConcurrentHashMap.newKeySet();
    }

    @Override
    public PipelineStrategy run(IO<I> io, Context context, MetricTags metricTags) throws Exception
    {
        Span span = this.observabilityManager.tracer().nextSpan().name("sink_phase");
        try (Tracer.SpanInScope scope = this.observabilityManager.tracer().withSpan(span.start()))
        {
            for (SinkDescriptor descriptor : this.sinks)
            {
                ComponentTag tag = this.createTag(io.output().tag(), descriptor);
                SinkMarkerManager markerManager = new SinkMarkerManager(tag, metricTags);
                SinkMetrics metrics = new SinkMetrics(this.observabilityManager.meterRegistry(), markerManager);
                LocalContext localContext = new ComponentContext(context, io.input(), tag, this.uidGenerator, this.observabilityManager, markerManager);
                List<Callable<Void>> runs = getCandidates(descriptor, io.output()).stream()
                    .<Callable<Void>>map(indexed -> () -> {
                        this.runSink(descriptor, tag, indexed, io, localContext, metrics);
                        return null;
                    })
                    .toList()
                ;

                if (descriptor.isAsync())
                    this.queue(descriptor, tag, runs);
                else
                    this.runAll(descriptor, runs);
            }

            return PipelineStrategy.CONTINUE;
        }
        finally {
            span.end();
        }
    }

    /* An asynchronous sink is a single task, whatever it runs over: its runs only overlap if it is parallel */
    @SuppressWarnings("IllegalCatch")
    private void queue(SinkDescriptor sink, ComponentTag tag, List<Callable<Void>> runs)
    {
        logger.trace("{}#{} queuing sink {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), tag.id());
        CompletableFuture<Void> task = CompletableFuture.runAsync(() -> {
            try {
                this.runAll(sink, runs);
            }
            catch (Exception e) {
                /* Runs take care of their own failures, what is left is about the ones that didn't start */
                logger.error("{}#{} sink {} stopped before it went through all results: {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), tag.id(), e.getMessage());
            }
        }, this.executor);
        this.pending.add(task);
        task.whenComplete((nothing, error) -> this.pending.remove(task));
    }

    private void runAll(SinkDescriptor sink, List<Callable<Void>> runs) throws Exception
    {
        /* The runs of a parallel sink are over before the first failure is thrown, those of any other sink are performed as we go */
        List<Callable<Void>> outcomes = sink.isParallel() ? this.executor.runAll(runs, sink.maxParallelism(), nothing -> false) : runs;
        for (Callable<Void> outcome : outcomes)
            outcome.call();
    }

    @SuppressWarnings("IllegalCatch")
    private void runSink(SinkDescriptor sink, ComponentTag tag, Indexable indexed, IO<I> io, LocalContext context, SinkMetrics metrics) throws Exception
    {
        long start = System.nanoTime();
        metrics.setMDC();
        Span span = this.observabilityManager.tracer().nextSpan().name(tag.id());
        try (Tracer.SpanInScope scope = this.observabilityManager.tracer().withSpan(span.start()))
        {
            span.tag("uid", tag.uid());

            span.event(sink.isAsync() ? "sink:run_async" : "sink:run_sync");
            logger.trace("{}#{} launching sink {} over argument {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), tag.id(), indexed.uid());
            sink.execute(indexed, io.output(), context);
            metrics.successCounter().increment();
        }
        catch (Exception e) {
            metrics.setMDC(e);
            span.event("sink:error");
            logger.error("{}#{} sink {} threw an {}: {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), tag.id(), e.getClass().getName(), e.getMessage());
            metrics.failureCounter().increment();
            metrics.errorCounter(e).increment();
            if (sink.isAsync())
                sink.handleExceptionThenSwallow(e, io.output(), context);
            else
                sink.handleException(e, io.output(), context);
        }
        finally {
            metrics.runTimer().record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            metrics.totalCounter().increment();
            metrics.unsetMDC();
            span.end();
        }
    }

    private static List<? extends Indexable> getCandidates(SinkDescriptor sink, Output output)
    {
        if (sink.each().isPresent())
            return output.results().items(sink.each().get());
        return List.of(output.tag());
    }

    private ComponentTag createTag(PipelineTag pipelineTag, SinkDescriptor sink)
    {
        return new ComponentTag(this.uidGenerator.generate(), pipelineTag, sink.id(), ComponentFamily.SINK);
    }

    /* What the sinks write to is likely to be closed next, whoever the executor belongs to */
    @Override
    public void close() throws Exception
    {
        if (this.sinks.stream().noneMatch(SinkDescriptor::isAsync))
            return;

        boolean success = CompletableFuture.allOf(this.pending.toArray(CompletableFuture<?>[]::new))
            .handle((nothing, error) -> true)
            .completeOnTimeout(false, this.closeTimeout, TimeUnit.SECONDS)
            .get()
        ;
        String status = success ? "done" : "timeout after " + this.closeTimeout + " seconds";

        logger.info("{} closed (asynchronous sinks termination status: {})", this.pipelineId, status);
    }
}
