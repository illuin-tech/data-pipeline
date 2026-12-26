package tech.illuin.pipeline.builder;

import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.builder.runner_compiler.GenericRunnerCompiler;
import tech.illuin.pipeline.builder.runner_compiler.MethodValidator;
import tech.illuin.pipeline.builder.runner_compiler.RunnerCompiler;
import tech.illuin.pipeline.builder.runner_compiler.argument_resolver.MethodArgumentResolver;
import tech.illuin.pipeline.step.result.ItemSelector;
import tech.illuin.pipeline.step.result.Result;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public abstract class ComponentBuilder<I, CD, CC extends Annotation>
{
    protected final RunnerCompiler<CC, I> compiler;
    private final Class<CC> configType;

    protected ComponentBuilder(Class<CC> configType, MethodArgumentResolver<I> methodArgumentResolver, MethodValidator methodValidator)
    {
        this.compiler = new GenericRunnerCompiler<>(configType, methodArgumentResolver, methodValidator);
        this.configType = configType;
    }

    protected Optional<CC> checkAnnotation(Object component)
    {
        var type = component.getClass();
        if (!type.isAnnotationPresent(this.configType))
            return Optional.empty();

        var annotation = type.getAnnotation(this.configType);

        return Optional.of(annotation);
    }

    protected static Optional<Parameter> findItem(Method method)
    {
        List<Parameter> parameters = Stream.of(method.getParameters())
            .filter(p -> p.isAnnotationPresent(Each.class))
            .toList()
        ;
        if (parameters.size() > 1)
            throw new IllegalStateException("There can only be one @Each argument on a method, what goes with it is expected to be a @Current or a @Latest argument");
        return parameters.stream().findFirst();
    }

    protected static ItemSelector resolveSelector(Parameter item)
    {
        Class<? extends Result> type = item.getType().asSubclass(Result.class);
        Current current = item.getAnnotation(Current.class);
        Latest latest = item.getAnnotation(Latest.class);

        if (current != null && latest != null)
            throw new IllegalStateException("@Each goes through the results of a single scope, either @Current or @Latest");
        if (current != null && current.required() || latest != null && latest.required())
            throw new IllegalStateException("@Each doesn't support required results, its method runs as many times as there are results");

        if (latest != null)
            return new ItemSelector(type, latest.name(), true);
        return new ItemSelector(type, current == null ? "" : current.name(), false);
    }

    protected abstract void fillFromAnnotation(CC annotation);

    protected abstract void fillDefaults();

    protected abstract CD build();
}
