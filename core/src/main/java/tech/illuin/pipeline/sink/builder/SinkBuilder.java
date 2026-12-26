package tech.illuin.pipeline.sink.builder;

import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.builder.ComponentBuilder;
import tech.illuin.pipeline.builder.runner_compiler.CompiledMethod;
import tech.illuin.pipeline.sink.Sink;
import tech.illuin.pipeline.sink.annotation.SinkConfig;
import tech.illuin.pipeline.sink.execution.error.SinkErrorHandler;
import tech.illuin.pipeline.sink.execution.wrapper.SinkWrapper;
import tech.illuin.pipeline.sink.runner.SinkRunner;
import tech.illuin.pipeline.step.result.ItemSelector;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Parameter;
import java.util.Optional;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SinkBuilder extends ComponentBuilder<Object, SinkDescriptor, SinkConfig>
{
    private String id;
    private Sink sink;
    private ItemSelector each;
    private Boolean parallel;
    private Integer maxParallelism;
    private SinkWrapper executionWrapper;
    private SinkErrorHandler errorHandler;
    private Boolean async;

    public SinkBuilder()
    {
        super(SinkConfig.class, new SinkMethodArgumentResolver<>(), SinkMethodValidators.validator);
    }

    @Override
    protected void fillFromAnnotation(SinkConfig annotation)
    {
        try {
            if (this.id == null && annotation.id() != null && !annotation.id().isBlank())
                this.id = annotation.id();
            if (this.async == null)
                this.async = annotation.async();
            if (this.errorHandler == null && annotation.errorHandler() != null && annotation.errorHandler() != SinkErrorHandler.class)
                this.errorHandler = annotation.errorHandler().getConstructor().newInstance();
        }
        catch (InvocationTargetException | InstantiationException | IllegalAccessException | NoSuchMethodException e) {
            throw new RuntimeException("An error occurred while attempting to instantiate a SinkConfig argument", e);
        }
    }

    @Override
    protected void fillDefaults()
    {
        if (this.id == null)
            this.id = this.sink.defaultId();
        if (this.parallel == null)
            this.parallel = false;
        if (this.maxParallelism == null)
            this.maxParallelism = Integer.MAX_VALUE;
        if (this.async == null)
            this.async = false;
        if (this.executionWrapper == null)
            this.executionWrapper = SinkWrapper::noOp;
        if (this.errorHandler == null)
            this.errorHandler = SinkErrorHandler.RETHROW_ALL;
    }
    
    public SinkBuilder sink(Sink sink)
    {
        this.sink = sink;
        return this;
    }

    public SinkBuilder sink(Object target)
    {
        this.sink = Sink.of(target);
        return this;
    }

    public SinkBuilder withId(String id)
    {
        this.id = id;
        return this;
    }

    public SinkBuilder withWrapper(SinkWrapper wrapper)
    {
        this.executionWrapper = wrapper;
        return this;
    }

    public SinkBuilder withErrorHandler(SinkErrorHandler errorHandler)
    {
        this.errorHandler = errorHandler;
        return this;
    }

    public SinkBuilder setAsync(boolean async)
    {
        this.async = async;
        return this;
    }

    /**
     * Takes precedence over {@link Each#parallel()}.
     */
    public SinkBuilder setParallel(boolean parallel)
    {
        this.parallel = parallel;
        return this;
    }

    /**
     * Takes precedence over {@link Each#maxParallelism()}.
     */
    public SinkBuilder setMaxParallelism(int maxParallelism)
    {
        this.maxParallelism = maxParallelism;
        return this;
    }

    @Override
    protected SinkDescriptor build()
    {
        if (this.sink == null)
            throw new IllegalStateException("A SinkDescriptor cannot be built from a null sink");

        Optional<SinkConfig> config;
        if (this.sink instanceof SinkRunner sinkRunner)
        {
            CompiledMethod<SinkConfig, Object> compiled = this.compiler.compile(sinkRunner.target());
            sinkRunner.build(compiled);
            config = Optional.of(compiled.config());
            findItem(compiled.method()).ifPresent(this::fillFromItem);
        }
        else
            config = this.checkAnnotation(this.sink);

        config.ifPresent(this::fillFromAnnotation);

        this.fillDefaults();
        this.validate();

        return new SinkDescriptor(
            this.id,
            this.sink,
            this.each,
            this.parallel,
            this.maxParallelism,
            this.async,
            this.executionWrapper,
            this.errorHandler
        );
    }

    private void fillFromItem(Parameter item)
    {
        Each annotation = item.getAnnotation(Each.class);
        this.each = resolveSelector(item);
        if (this.parallel == null)
            this.parallel = annotation.parallel();
        if (this.maxParallelism == null)
            this.maxParallelism = annotation.maxParallelism();
    }

    private void validate()
    {
        if (this.id == null)
            throw new IllegalStateException("A sink cannot have a null id, make sure the defaultId() return value is not null");
        if (this.parallel && this.each == null)
            throw new IllegalStateException("A parallel sink runs over several results at the same time, it is expected to have an @Each argument");
        if (this.maxParallelism < 1)
            throw new IllegalStateException("The maximum parallelism of a sink is expected to be 1 or more");
    }
}
