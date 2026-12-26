package tech.illuin.pipeline;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.close.OnCloseHandler;
import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.execution.error.PipelineErrorHandler;
import tech.illuin.pipeline.execution.phase.IO;
import tech.illuin.pipeline.execution.phase.PipelinePhase;
import tech.illuin.pipeline.execution.phase.PipelineStrategy;
import tech.illuin.pipeline.execution.phase.impl.PipelineExecutor;
import tech.illuin.pipeline.execution.phase.impl.SinkPhase;
import tech.illuin.pipeline.execution.phase.impl.StepPhase;
import tech.illuin.pipeline.input.author_resolver.AuthorResolver;
import tech.illuin.pipeline.input.uid_generator.UIDGenerator;
import tech.illuin.pipeline.metering.PipelineMarkerManager;
import tech.illuin.pipeline.metering.PipelineMetrics;
import tech.illuin.pipeline.metering.manager.ObservabilityManager;
import tech.illuin.pipeline.metering.tag.MetricTags;
import tech.illuin.pipeline.metering.tag.TagResolver;
import tech.illuin.pipeline.observer.Observer;
import tech.illuin.pipeline.observer.descriptor.DescriptorObserver;
import tech.illuin.pipeline.observer.descriptor.model.PipelineDescription;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.output.PipelineTag;
import tech.illuin.pipeline.output.factory.OutputFactory;
import tech.illuin.pipeline.sink.builder.SinkDescriptor;
import tech.illuin.pipeline.step.builder.StepDescriptor;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * <p>The CompositePipeline works by separating its run implementation into predefined categories of components:</p>
 * <ul>
 *     <li>0 to n {@link tech.illuin.pipeline.step.Step} performing transformative operations, ideally without external side effects, their output is indexed in the {@link tech.illuin.pipeline.step.result.ResultContainer}</li>
 *     <li>0 to n {@link tech.illuin.pipeline.sink.Sink} performing terminal operations, expected to be external side effects, they can be executed in a synchronous or asynchronous fashion</li>
 *     <li>0 to 1 {@link tech.illuin.pipeline.execution.error.PipelineErrorHandler} responsible for handling and possibly recovering from exceptions occurring during the pipeline's execution</li>
 *     <li>0 to n {@link tech.illuin.pipeline.close.OnCloseHandler} responsible for cleaning up when tearing down the pipeline</li>
 * </ul>
 * <p>The pipeline references an {@link java.util.concurrent.Executor} on which its asynchronous sinks run, along with the steps that run over several results at the same time. It is closed along with the pipeline unless it is shared with others.</p>
 * <p>It will additionally handle a variety of {@link io.micrometer.core.instrument.MeterRegistry} counters reflecting the activity of its components.</p>
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class CompositePipeline<I> implements Pipeline<I>
{
    private final String id;
    private final UIDGenerator uidGenerator;
    private final AuthorResolver<I> authorResolver;
    private final List<PipelinePhase<I>> phases;
    private final PipelineExecutor executor;
    private final PipelineErrorHandler errorHandler;
    private final List<OnCloseHandler> onCloseHandlers;
    private final ObservabilityManager observabilityManager;
    private final TagResolver<I> tagResolver;
    private final OutputFactory<I> outputFactory;
    private final DescriptorObserver descriptorObserver;
    private final List<Observer> observers;

    private static final Logger logger = LoggerFactory.getLogger(CompositePipeline.class);

    @SuppressWarnings("ParameterNumber")
    public CompositePipeline(
        String id,
        UIDGenerator uidGenerator,
        AuthorResolver<I> authorResolver,
        OutputFactory<I> outputFactory,
        List<StepDescriptor<I>> steps,
        List<SinkDescriptor> sinks,
        Supplier<Executor> executorProvider,
        int maxParallelism,
        PipelineErrorHandler errorHandler,
        int closeTimeout,
        List<OnCloseHandler> onCloseHandlers,
        ObservabilityManager observabilityManager,
        TagResolver<I> tagResolver,
        List<Observer> observers
    ) {
        this.id = id;
        this.uidGenerator = uidGenerator;
        this.authorResolver = authorResolver;
        this.errorHandler = errorHandler;
        this.onCloseHandlers = onCloseHandlers;
        this.observabilityManager = observabilityManager;
        this.tagResolver = tagResolver;
        this.outputFactory = outputFactory;
        this.descriptorObserver = new DescriptorObserver(maxParallelism);
        this.observers = Stream.concat(
            Stream.of(this.descriptorObserver),
            observers.stream()
        ).toList();
        this.observers.forEach(s -> s.init(
            id, steps, sinks, errorHandler, onCloseHandlers, observabilityManager.meterRegistry()
        ));
        boolean isParallel = steps.stream().anyMatch(StepDescriptor::isParallel) || sinks.stream().anyMatch(SinkDescriptor::isParallel);
        boolean needsExecutor = sinks.stream().anyMatch(SinkDescriptor::isAsync) || maxParallelism > 1 && isParallel;
        this.executor = new PipelineExecutor(id, needsExecutor ? executorProvider.get() : Runnable::run, maxParallelism, observabilityManager.tracer());
        this.phases = List.of(
            new StepPhase<>(steps, this.executor, uidGenerator, observabilityManager),
            new SinkPhase<>(id, sinks, this.executor, closeTimeout, uidGenerator, observabilityManager)
        );
    }

    @Override
    public String id()
    {
        return this.id;
    }

    @Override
    @SuppressWarnings("IllegalCatch")
    public Output run(I input, Context context) throws PipelineException
    {
        PipelineTag tag = this.createTag(input, context);
        MetricTags metricTags = new MetricTags();
        this.tagResolver.resolve(metricTags, input, context);
        PipelineMarkerManager markerManager = new PipelineMarkerManager(tag, metricTags);
        PipelineMetrics metrics = new PipelineMetrics(this.observabilityManager.meterRegistry(), markerManager);
        IO<I> io = new IO<>(tag, input);

        long start = System.nanoTime();
        metrics.setMDC();
        Span span = this.observabilityManager.tracer().nextSpan().name(tag.pipeline());
        try (Tracer.SpanInScope scope = this.observabilityManager.tracer().withSpan(span.start()))
        {
            span.tag("uid", tag.uid());
            span.tag("input_type", io.input() == null ? "null" : io.input().getClass().getName());
            metricTags.asMarker().forEach(span::tag);

            logger.debug("{}: launching pipeline over input of type {}", this.id(), input != null ? input.getClass().getName() : "null");

            if (context == null)
                throw new IllegalArgumentException("Runtime context cannot be null");

            io.setOutput(this.outputFactory.create(tag, input, context));

            /* We will go iteratively through each phase, if one requires a pipeline exit we will skip remaining phases */
            for (PipelinePhase<I> phase : this.phases)
            {
                span.event("pipeline:phase:" + phase.getClass().getName());
                PipelineStrategy strategy = phase.run(io, context, metricTags);

                span.event("pipeline:phase:evaluate_strategy:" + strategy.name());
                if (strategy == PipelineStrategy.EXIT)
                    break;
            }

            logger.trace("{}#{} finished", this.id(), io.output().tag().uid());
            metrics.successCounter().increment();

            return io.output();
        }
        catch (Exception e) {
            metrics.setMDC(e);
            span.event("pipeline:error");
            metrics.failureCounter().increment();
            metrics.errorCounter(e).increment();
            logger.error("{}: {}", this.id(), e.getMessage());
            return this.errorHandler.handle(e, io.output(), input, context, tag);
        }
        finally {
            metrics.runTimer().record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            metrics.totalCounter().increment();
            metrics.unsetMDC();
            span.end();
        }
    }

    @Override
    public synchronized void close() throws Exception
    {
        logger.trace("{} closing, launching {} on-close handlers", this.id(), this.onCloseHandlers.size());
        for (OnCloseHandler handler : this.onCloseHandlers)
            handler.execute();

        logger.trace("{} closing, closing {} phases", this.id(), this.phases.size());
        try {
            for (PipelinePhase<I> phase : this.phases)
                phase.close();
        }
        finally {
            /* The sinks that phases wait for may still ask for threads, and those have to end even if waiting is interrupted */
            this.executor.close();
        }

        logger.trace("{} closing, closing {} observers", this.id(), this.observers.size());
        for (Observer observer : this.observers)
            observer.close();
    }

    private PipelineTag createTag(I input, Context context)
    {
        return new PipelineTag(this.uidGenerator.generate(), this.id(), this.authorResolver.resolve(input, context));
    }

    @Override
    public PipelineDescription describe()
    {
        return this.descriptorObserver.describe();
    }
}
