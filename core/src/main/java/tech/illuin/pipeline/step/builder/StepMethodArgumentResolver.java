package tech.illuin.pipeline.step.builder;

import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.builder.runner_compiler.argument_resolver.MethodArgumentResolver;
import tech.illuin.pipeline.builder.runner_compiler.argument_resolver.mapper_factory.*;

import java.lang.annotation.Annotation;
import java.lang.reflect.Parameter;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class StepMethodArgumentResolver<T, I, P> implements MethodArgumentResolver<T, I>
{
    private final List<MethodArgumentMapperFactory<T, I>> factories;

    private static final Set<Class<?>> LEGAL_ANNOTATIONS = ANNOTATIONS;

    public StepMethodArgumentResolver()
    {
        this.factories = List.of(
            new InputMapperFactory<>(),
            new ObjectMapperFactory<>(),
            new PayloadMapperFactory<>(),
            new EachMapperFactory<>(),
            new CurrentMapperFactory<>(),
            new LatestMapperFactory<>(),
            new ContextMapperFactory<>(),
            new ContextKeyMapperFactory<>(),
            new ResultsMapperFactory<>(),
            new ResultViewMapperFactory<>(),
            new UIDGeneratorMapperFactory<>(),
            new PipelineTagMapperFactory<>(),
            new ComponentTagMapperFactory<>(),
            new ObservabilityManagerMapperFactory<>(),
            new MarkerManagerMapperFactory<>()
        );
    }

    @Override
    public MethodArgumentMapper<T, I> resolveMapper(Parameter parameter)
    {
        Class<?> parameterType = parameter.getType();
        List<Annotation> parameterAnnotations = Stream.of(parameter.getDeclaredAnnotations())
            .filter(a -> ANNOTATIONS.contains(a.annotationType()))
            /* Next to @Each, these only tell which results to go through */
            .filter(a -> !parameter.isAnnotationPresent(Each.class) || !(a instanceof Current || a instanceof Latest))
            .toList()
        ;

        if (parameterAnnotations.size() > 1)
            throw new IllegalStateException("There can only be one of " + LEGAL_ANNOTATIONS + " on a step method");
        if (parameterAnnotations.size() == 1 && !LEGAL_ANNOTATIONS.contains(parameterAnnotations.get(0).annotationType()))
            throw new IllegalStateException("There can only be one of " + LEGAL_ANNOTATIONS + " on a step method");

        Annotation category = parameterAnnotations.isEmpty() ? null : parameterAnnotations.get(0);

        for (var factory : this.factories)
        {
            if (factory.canHandle(category, parameterType))
                return factory.produce(category, parameter);
        }

        throw new IllegalStateException("No matching mapper factory could be found for parameter " + parameter.getName() + " of type " + parameter.getType().getSimpleName());
    }
}
