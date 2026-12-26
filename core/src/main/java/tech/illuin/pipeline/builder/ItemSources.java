package tech.illuin.pipeline.builder;

import tech.illuin.pipeline.PipelineResult;
import tech.illuin.pipeline.commons.Reflection;
import tech.illuin.pipeline.sink.builder.SinkDescriptor;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.builder.StepDescriptor;
import tech.illuin.pipeline.step.result.ItemSelector;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.runner.StepRunner;

import java.lang.reflect.Modifier;
import java.util.List;

/**
 * A step or a sink without any result to run over is skipped, which would hide the fact that the step supposed to return them is missing or comes too late.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
final class ItemSources
{
    private ItemSources() {}

    static <I> void check(List<StepDescriptor<I>> steps, List<SinkDescriptor> sinks)
    {
        for (int i = 0; i < steps.size(); i++)
        {
            ItemSelector each = steps.get(i).each().orElse(null);
            if (each != null && !haveSource(steps.subList(0, i), each))
                throw new IllegalStateException("Step " + steps.get(i).id() + " runs over each " + each.type().getSimpleName() + ", a step registered before it is expected to return some");
        }
        for (SinkDescriptor sink : sinks)
        {
            ItemSelector each = sink.each().orElse(null);
            if (each != null && !haveSource(steps, each))
                throw new IllegalStateException("Sink " + sink.id() + " runs over each " + each.type().getSimpleName() + ", a step is expected to return some");
        }
    }

    private static <I> boolean haveSource(List<StepDescriptor<I>> steps, ItemSelector each)
    {
        /* The latest results may come from a previous run */
        return each.latest() || steps.stream().anyMatch(step -> mayReturn(step.step(), each.type()));
    }

    private static boolean mayReturn(Step<?> step, Class<? extends Result> type)
    {
        if (!(step instanceof StepRunner<?> runner))
            return true;

        Class<?> declared = Reflection.asClass(Reflection.getElementType(runner.method().getGenericReturnType())).orElse(Result.class);
        /* These stand for the results they hold */
        if (MultiResult.class.isAssignableFrom(declared) || PipelineResult.class == declared)
            return true;
        return declared.isAssignableFrom(type) || type.isAssignableFrom(declared) || haveCommonSubtypes(declared, type);
    }

    private static boolean haveCommonSubtypes(Class<?> a, Class<?> b)
    {
        return (a.isInterface() && !Modifier.isFinal(b.getModifiers())) || (b.isInterface() && !Modifier.isFinal(a.getModifiers()));
    }
}
