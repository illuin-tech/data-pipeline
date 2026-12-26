package tech.illuin.pipeline.sink.runner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.builder.runner_compiler.CompiledMethod;
import tech.illuin.pipeline.builder.runner_compiler.argument_resolver.mapper_factory.MethodArgumentMapper;
import tech.illuin.pipeline.builder.runner_compiler.argument_resolver.method_arguments.MethodArguments;
import tech.illuin.pipeline.builder.runner_compiler.argument_resolver.method_arguments.MissingArgument;
import tech.illuin.pipeline.commons.Reflection;
import tech.illuin.pipeline.context.LocalContext;
import tech.illuin.pipeline.observer.descriptor.describable.Describable;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.sink.Sink;
import tech.illuin.pipeline.sink.annotation.SinkConfig;
import tech.illuin.pipeline.step.result.Item;
import tech.illuin.pipeline.step.result.Results;
import tech.illuin.pipeline.step.runner.StepRunnerException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SinkRunner implements Sink, Describable
{
    private final Object target;
    private final Item item;
    private Method method;
    private List<MethodArgumentMapper<Object>> argumentMappers;

    private static final Logger logger = LoggerFactory.getLogger(SinkRunner.class);

    public SinkRunner(Object target)
    {
        if (target == null)
            throw new IllegalArgumentException("The target of a SinkRunner cannot be null");
        this.target = target;
        this.item = null;
    }

    private SinkRunner(SinkRunner runner, Item item)
    {
        this.target = runner.target;
        this.item = item;
        this.method = runner.method;
        this.argumentMappers = runner.argumentMappers;
    }

    /**
     * @return the same sink, for a run over one of the results of its {@link tech.illuin.pipeline.annotation.Each} argument
     */
    public SinkRunner over(Item item)
    {
        return new SinkRunner(this, item);
    }

    @Override
    public void execute(Output output, LocalContext context) throws Exception
    {
        logger.trace("{}#{} launching sink over target {}#{}", context.pipelineTag().pipeline(), context.pipelineTag().uid(), this.target.getClass().getName(), Reflection.getMethodSignature(this.method));

        try {
            Results results = this.item == null ? output.results() : output.results().view(this.item);
            MethodArguments<Object> originalArguments = new MethodArguments<>(
                this.item == null ? null : this.item.subject(),
                context.input(),
                output,
                null,
                results,
                context,
                context.pipelineTag(),
                context.componentTag(),
                context.uidGenerator(),
                context.observabilityManager(),
                context.markerManager()
            );
            List<MissingArgument> missingArgs = new ArrayList<>();
            Object[] arguments = this.argumentMappers.stream()
                .map(mapper -> mapper.map(originalArguments))
                .peek(arg -> {
                    if (arg instanceof MissingArgument missing)
                        missingArgs.add(missing);
                })
                .toArray()
            ;

            if (!missingArgs.isEmpty())
            {
                for (MissingArgument missingArg : missingArgs)
                    logger.trace("Found missing argument for sink {}: {}", this.target.getClass().getName(), missingArg.message());
                return;
            }

            this.method.invoke(this.target, arguments);
        }
        catch (InvocationTargetException e) {
            if (e.getTargetException() instanceof Exception)
                throw (Exception) e.getTargetException();

            throw new StepRunnerException(
                "The target method " + this.method.getName() + " of sink runner " + context.pipelineTag().pipeline() + "#" + context.componentTag().id()
                    + " has thrown an unexpected exception of type " + e.getTargetException().getClass().getName(), e.getTargetException()
            );
        }
        catch (IllegalAccessException e) {
            throw new StepRunnerException(
                "The target method " + this.method.getName() + " of sink runner " + context.pipelineTag().pipeline() + "#" + context.componentTag().id()
                    + " unexpectedly has illegal access", e
            );
        }
    }

    @Override
    public String defaultId()
    {
        return this.target.getClass().getName() + "#" + this.method.getName();
    }

    public Object target()
    {
        return this.target;
    }

    public void build(CompiledMethod<SinkConfig, Object> compiled)
    {
        this.method = compiled.method();
        this.argumentMappers = compiled.mappers();
    }

    @Override
    public Object describe()
    {
        return this.target();
    }
}
