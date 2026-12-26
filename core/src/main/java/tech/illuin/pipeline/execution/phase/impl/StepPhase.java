package tech.illuin.pipeline.execution.phase.impl;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.PipelineResult;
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
import tech.illuin.pipeline.step.builder.StepDescriptor;
import tech.illuin.pipeline.step.execution.evaluator.StepStrategy;
import tech.illuin.pipeline.step.metering.StepMarkerManager;
import tech.illuin.pipeline.step.metering.StepMetrics;
import tech.illuin.pipeline.step.result.Item;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.result.ResultDescriptor;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static tech.illuin.pipeline.step.execution.evaluator.StrategyBehaviour.*;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class StepPhase<I> implements PipelinePhase<I>
{
    private final List<StepDescriptor<I>> steps;
    private final PipelineExecutor executor;
    private final UIDGenerator uidGenerator;
    private final ObservabilityManager observabilityManager;

    private static final Logger logger = LoggerFactory.getLogger(StepPhase.class);

    public StepPhase(List<StepDescriptor<I>> steps, PipelineExecutor executor, UIDGenerator uidGenerator, ObservabilityManager observabilityManager)
    {
        this.steps = steps;
        this.executor = executor;
        this.uidGenerator = uidGenerator;
        this.observabilityManager = observabilityManager;
        ItemSources.check(steps);
    }

    @Override
    public PipelineStrategy run(IO<I> io, Context context, MetricTags metricTags) throws Exception
    {
        Span span = this.observabilityManager.tracer().nextSpan().name("step_phase");
        try (Tracer.SpanInScope scope = this.observabilityManager.tracer().withSpan(span.start()))
        {
            Set<Indexable> discarded = new HashSet<>();
            STEP_LOOP: for (StepDescriptor<I> step : this.steps)
            {
                ComponentTag tag = this.createTag(io.output().tag(), step);
                StepMarkerManager markerManager = new StepMarkerManager(tag, metricTags);
                StepMetrics metrics = new StepMetrics(this.observabilityManager.meterRegistry(), markerManager);
                span.event("step_phase:select_step:" + tag.id());

                /* Arguments are a list of Indexable which satisfy the step's execution predicate */
                List<? extends Indexable> arguments = getCandidates(step, io.output())
                    .filter(idx -> step.isPinned() || !isDiscarded(idx, io.output(), discarded))
                    .filter(idx -> step.canExecute(getSubject(idx), context))
                    .toList();
                logger.trace("{}#{} retrieved {} arguments for step {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), arguments.size(), tag.id());

                LocalContext localContext = new ComponentContext(context, io.input(), tag, this.uidGenerator, this.observabilityManager, markerManager);
                List<Callable<StepRun>> runs = arguments.stream()
                    .<Callable<StepRun>>map(indexed -> () -> this.runThenEvaluate(step, tag, indexed, io, localContext, metrics))
                    .toList()
                ;
                /* The runs of a parallel step are over before the first Result is registered, those of any other step are performed as we go */
                List<Callable<StepRun>> outcomes = step.isParallel() ? this.executor.runAll(runs, step.maxParallelism(), StepRun::isLast) : runs;

                /* For each argument we perform the step and register the produced Result */
                for (Callable<StepRun> outcome : outcomes)
                {
                    StepRun run = outcome.call();
                    Indexable indexed = run.indexed();
                    Result result = run.result();
                    StepStrategy strategy = run.strategy();

                    logger.trace("{}#{} received {} signal after step {} over argument {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), strategy, tag.id(), indexed.uid());
                    span.event("step_phase:evaluate_strategy:" + strategy.name());

                    if (strategy.hasBehaviour(REGISTER_RESULT))
                    {
                        if (result instanceof PipelineResult pResult)
                            io.output().results().register(indexed, pResult.output().results());
                        else if (result instanceof MultiResult mResult)
                            mResult.results().forEach(r -> {
                                io.output().results().register(
                                    indexed,
                                    new ResultDescriptor<>(this.uidGenerator.generate(), tag, Instant.now(), r)
                                );
                            });
                        else {
                            io.output().results().register(
                                indexed,
                                new ResultDescriptor<>(this.uidGenerator.generate(), tag, Instant.now(), result)
                            );
                        }
                    }
                    if (strategy.hasBehaviour(EXIT_PIPELINE))
                        return PipelineStrategy.EXIT;
                    if (strategy.hasBehaviour(DISCARD_CURRENT))
                        discarded.add(indexed);
                    if (strategy.hasBehaviour(DISCARD_ALL))
                        discarded.add(io.output().tag());
                    if (strategy.hasBehaviour(STOP_CURRENT))
                        break;
                    if (strategy.hasBehaviour(STOP_ALL))
                        break STEP_LOOP;
                }
            }

            return PipelineStrategy.CONTINUE;
        }
        finally {
            io.output().finish();
            span.end();
        }
    }

    private StepRun runThenEvaluate(StepDescriptor<I> step, ComponentTag tag, Indexable indexed, IO<I> io, LocalContext context, StepMetrics metrics) throws Exception
    {
        Result result = this.runStep(step, tag, indexed, io, context, metrics);

        if (result instanceof MultiResult multi)
            multi.results().forEach(r -> metrics.resultCounter(r).increment());
        else
            metrics.resultCounter(result).increment();

        StepStrategy strategy = step.postEvaluation(result, getSubject(indexed), io.input(), context);
        boolean isLast = Stream.of(EXIT_PIPELINE, STOP_CURRENT, STOP_ALL).anyMatch(strategy::hasBehaviour);
        return new StepRun(indexed, result, strategy, isLast);
    }

    @SuppressWarnings("IllegalCatch")
    private Result runStep(StepDescriptor<I> step, ComponentTag tag, Indexable indexed, IO<I> io, LocalContext context, StepMetrics metrics) throws Exception
    {
        String name = getPrintableName(step);

        long start = System.nanoTime();
        metrics.setMDC();
        Span span = this.observabilityManager.tracer().nextSpan().name(tag.id());
        try (Tracer.SpanInScope scope = this.observabilityManager.tracer().withSpan(span.start()))
        {
            span.tag("uid", tag.uid());

            span.event("step:run");
            logger.trace("{}#{} running step {} over argument {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), name, indexed.uid());
            Result result = step.execute(getSubject(indexed), io.input(), io.output().results().view(indexed), context);

            span.tag("result_type", result.getClass().getName());
            metrics.successCounter().increment();
            return result;
        }
        catch (Exception e) {
            metrics.setMDC(e);
            span.event("step:error");
            logger.error("{}#{} step {} threw an {}: {}", tag.pipelineTag().pipeline(), tag.pipelineTag().uid(), name, e.getClass().getName(), e.getMessage());
            metrics.failureCounter().increment();
            metrics.errorCounter(e).increment();
            return step.handleException(e, io.input(), io.output().results(), context);
        }
        finally {
            metrics.runTimer().record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            metrics.totalCounter().increment();
            metrics.unsetMDC();
            span.end();
        }
    }

    private static Stream<? extends Indexable> getCandidates(StepDescriptor<?> step, Output output)
    {
        if (step.each().isPresent())
            return output.results().items(step.each().get()).stream();
        return Stream.of(output.tag());
    }

    /* Discarding an item takes what was produced from it along, discarding the run takes everything */
    private static boolean isDiscarded(Indexable indexed, Output output, Set<Indexable> discarded)
    {
        return discarded.contains(output.tag()) || output.results().lineage(indexed).stream().anyMatch(discarded::contains);
    }

    private static Indexable getSubject(Indexable indexed)
    {
        return indexed instanceof Item item ? item.subject() : indexed;
    }

    private ComponentTag createTag(PipelineTag pipelineTag, StepDescriptor<?> step)
    {
        return new ComponentTag(this.uidGenerator.generate(), pipelineTag, step.id(), ComponentFamily.STEP);
    }

    private static String getPrintableName(StepDescriptor<?> step)
    {
        return step.id() + (step.isPinned() ? " (pinned)" : "");
    }

    private record StepRun(
        Indexable indexed,
        Result result,
        StepStrategy strategy,
        boolean isLast
    ) {}
}
