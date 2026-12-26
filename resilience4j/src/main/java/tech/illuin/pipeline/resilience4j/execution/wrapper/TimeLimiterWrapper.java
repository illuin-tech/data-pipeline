package tech.illuin.pipeline.resilience4j.execution.wrapper;

import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import tech.illuin.pipeline.input.uid_generator.KSUIDGenerator;
import tech.illuin.pipeline.resilience4j.execution.wrapper.config.timelimiter.TimeLimiterWrapperConfig;
import tech.illuin.pipeline.sink.Sink;
import tech.illuin.pipeline.sink.execution.wrapper.SinkWrapper;
import tech.illuin.pipeline.resilience4j.sink.wrapper.timelimiter.TimeLimiterSink;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.execution.wrapper.StepWrapper;
import tech.illuin.pipeline.resilience4j.step.wrapper.timelimiter.TimeLimiterStep;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class TimeLimiterWrapper<I> implements StepWrapper<I>, SinkWrapper
{
    private final TimeLimiter limiter;
    private final ExecutorService executor;
    private final TimeLimiterWrapperConfig wrapperConfig;

    /* Waiting for a thread counts in the time limit, here there is always one. It holds none when idle, so it doesn't have to be closed */
    private static final ExecutorService defaultExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public TimeLimiterWrapper(TimeLimiterConfig config, TimeLimiterWrapperConfig wrapperConfig)
    {
        this(config, defaultExecutor, wrapperConfig);
    }

    public TimeLimiterWrapper(TimeLimiterConfig config)
    {
        this(config, TimeLimiterWrapperConfig.NOOP_WRAPPER_CONFIG);
    }

    public TimeLimiterWrapper(TimeLimiterConfig config, ExecutorService executor, TimeLimiterWrapperConfig wrapperConfig)
    {
        this.limiter = TimeLimiterRegistry.of(config).timeLimiter("time-limiter-" + KSUIDGenerator.INSTANCE.generate());
        this.executor = executor;
        this.wrapperConfig = wrapperConfig;
    }

    public TimeLimiterWrapper(TimeLimiterConfig config, ExecutorService executor)
    {
        this(config, executor, TimeLimiterWrapperConfig.NOOP_WRAPPER_CONFIG);
    }

    @Override
    public Step<I> wrap(Step<I> step)
    {
        return new TimeLimiterStep<>(step, this.limiter, this.executor, this.wrapperConfig.stepHandler());
    }

    @Override
    public Sink wrap(Sink sink)
    {
        return new TimeLimiterSink(sink, this.limiter, this.executor, this.wrapperConfig.sinkHandler());
    }
}
