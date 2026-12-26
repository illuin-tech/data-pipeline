package tech.illuin.pipeline.builder.runner_compiler.argument_resolver.mapper_factory;

import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.result.ResultDescriptor;

import java.lang.annotation.Annotation;
import java.lang.reflect.Parameter;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class EachMapperFactory<I> implements MethodArgumentMapperFactory<I>
{
    @Override
    public boolean canHandle(Annotation category, Class<?> parameterType)
    {
        return category instanceof Each;
    }

    @Override
    public MethodArgumentMapper<I> produce(Annotation category, Parameter parameter)
    {
        if (!Result.class.isAssignableFrom(parameter.getType()))
            throw new IllegalStateException("@Each can only be assigned to a Result subtype");

        /* A result without an uid stands behind its descriptor */
        return args -> args.object() instanceof ResultDescriptor<?> descriptor ? descriptor.result() : args.object();
    }
}
