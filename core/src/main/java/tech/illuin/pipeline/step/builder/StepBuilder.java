package tech.illuin.pipeline.step.builder;

import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.builder.ComponentBuilder;
import tech.illuin.pipeline.builder.runner_compiler.CompiledMethod;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.execution.condition.StepCondition;
import tech.illuin.pipeline.step.execution.error.StepErrorHandler;
import tech.illuin.pipeline.step.execution.evaluator.ResultEvaluator;
import tech.illuin.pipeline.step.execution.wrapper.StepWrapper;
import tech.illuin.pipeline.step.result.ItemSelector;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.runner.StepRunner;
import tech.illuin.pipeline.step.variant.InputStep;
import tech.illuin.pipeline.step.variant.PipelineStep;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class StepBuilder<I> extends ComponentBuilder<I, StepDescriptor<I>, StepConfig>
{
    private String id;
    private Step<I> step;
    private ItemSelector each;
    private Boolean parallel;
    private Integer maxParallelism;
    private Boolean pinned;
    private StepWrapper<I> executionWrapper;
    private StepCondition executionCondition;
    private ResultEvaluator resultEvaluator;
    private StepErrorHandler errorHandler;

    public StepBuilder()
    {
        super(StepConfig.class, new StepMethodArgumentResolver<>(), StepMethodValidators.validator);
    }

    @Override
    protected void fillFromAnnotation(StepConfig annotation)
    {
        try {
            if (this.id == null && annotation.id() != null && !annotation.id().isBlank())
                this.id = annotation.id();
            if (this.pinned == null)
                this.pinned = annotation.pinned();
            if (this.executionCondition == null && annotation.condition() != null && annotation.condition() != StepCondition.class)
                this.executionCondition = annotation.condition().getConstructor().newInstance();
            if (this.resultEvaluator == null && annotation.evaluator() != null && annotation.evaluator() != ResultEvaluator.class)
                this.resultEvaluator = annotation.evaluator().getConstructor().newInstance();
            if (this.errorHandler == null && annotation.errorHandler() != null && annotation.errorHandler() != StepErrorHandler.class)
                this.errorHandler = annotation.errorHandler().getConstructor().newInstance();
        }
        catch (InvocationTargetException | InstantiationException | IllegalAccessException | NoSuchMethodException e) {
            throw new RuntimeException("An error occurred while attempting to instantiate a StepConfig argument", e);
        }
    }

    @Override
    protected void fillDefaults()
    {
        if (this.id == null)
            this.id = this.step.defaultId();
        if (this.parallel == null)
            this.parallel = false;
        if (this.maxParallelism == null)
            this.maxParallelism = Integer.MAX_VALUE;
        if (this.pinned == null)
            this.pinned = false;
        if (this.executionWrapper == null)
            this.executionWrapper = StepWrapper::noOp;
        if (this.executionCondition == null)
            this.executionCondition = StepCondition.ALWAYS_TRUE;
        if (this.resultEvaluator == null)
            this.resultEvaluator = ResultEvaluator.ALWAYS_CONTINUE;
        if (this.errorHandler == null)
            this.errorHandler = StepErrorHandler.RETHROW_ALL;
    }

    public StepBuilder<I> step(Step<I> step)
    {
        this.step = step;
        return this;
    }

    public StepBuilder<I> step(InputStep<I> step)
    {
        this.step = step;
        return this;
    }

    public StepBuilder<I> step(Object target)
    {
        if (target instanceof PipelineStep<?> pipelineStep)
            //noinspection unchecked
            this.step = (Step<I>) pipelineStep;
        else
            this.step = Step.of(target);
        return this;
    }

    public StepBuilder<I> withId(String id)
    {
        this.id = id;
        return this;
    }

    public StepBuilder<I> withWrapper(StepWrapper<I> wrapper)
    {
        this.executionWrapper = wrapper;
        return this;
    }

    public StepBuilder<I> withCondition(StepCondition predicate)
    {
        this.executionCondition = predicate;
        return this;
    }

    public StepBuilder<I> withEvaluation(ResultEvaluator evaluator)
    {
        this.resultEvaluator = evaluator;
        return this;
    }

    public StepBuilder<I> withErrorHandler(StepErrorHandler errorHandler)
    {
        this.errorHandler = errorHandler;
        return this;
    }

    public StepBuilder<I> setPinned(boolean pin)
    {
        this.pinned = pin;
        return this;
    }

    /**
     * Takes precedence over {@link Each#parallel()}.
     */
    public StepBuilder<I> setParallel(boolean parallel)
    {
        this.parallel = parallel;
        return this;
    }

    /**
     * Takes precedence over {@link Each#maxParallelism()}.
     */
    public StepBuilder<I> setMaxParallelism(int maxParallelism)
    {
        this.maxParallelism = maxParallelism;
        return this;
    }

    @Override
    protected StepDescriptor<I> build()
    {
        if (this.step == null)
            throw new IllegalStateException("A StepDescriptor cannot be built from a null step");

        Optional<StepConfig> config;
        if (this.step instanceof StepRunner<I> stepRunner)
        {
            CompiledMethod<StepConfig, I> compiled = this.compiler.compile(stepRunner.target());
            stepRunner.build(compiled);
            config = Optional.of(compiled.config());
            findItem(compiled.method()).ifPresent(this::fillFromItem);
        }
        else
            config = this.checkAnnotation(this.step);

        config.ifPresent(this::fillFromAnnotation);

        this.fillDefaults();
        this.validate();

        return new StepDescriptor<>(
            this.id,
            this.step,
            this.each,
            this.parallel,
            this.maxParallelism,
            this.pinned,
            this.executionWrapper,
            this.executionCondition,
            this.resultEvaluator,
            this.errorHandler
        );
    }

    private static Optional<Parameter> findItem(Method method)
    {
        List<Parameter> parameters = Stream.of(method.getParameters())
            .filter(p -> p.isAnnotationPresent(Each.class))
            .toList()
        ;
        if (parameters.size() > 1)
            throw new IllegalStateException("There can only be one @Each argument on a step method, what goes with it is expected to be a @Current or a @Latest argument");
        return parameters.stream().findFirst();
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

    private static ItemSelector resolveSelector(Parameter item)
    {
        Class<? extends Result> type = item.getType().asSubclass(Result.class);
        Current current = item.getAnnotation(Current.class);
        Latest latest = item.getAnnotation(Latest.class);

        if (current != null && latest != null)
            throw new IllegalStateException("@Each goes through the results of a single scope, either @Current or @Latest");
        if (current != null && current.required() || latest != null && latest.required())
            throw new IllegalStateException("@Each doesn't support required results, a step runs as many times as there are results");

        if (latest != null)
            return new ItemSelector(type, latest.name(), true);
        return new ItemSelector(type, current == null ? "" : current.name(), false);
    }

    private void validate()
    {
        if (this.id == null)
            throw new IllegalStateException("A step cannot have a null id, make sure the defaultId() return value is not null");
        if (this.parallel && this.each == null)
            throw new IllegalStateException("A parallel step runs over several results at the same time, it is expected to have an @Each argument");
        if (this.maxParallelism < 1)
            throw new IllegalStateException("The maximum parallelism of a step is expected to be 1 or more");
    }
}
