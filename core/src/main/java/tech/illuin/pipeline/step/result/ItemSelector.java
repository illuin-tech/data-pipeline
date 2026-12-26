package tech.illuin.pipeline.step.result;

import java.util.stream.Stream;

/**
 * The results a step or a sink runs over, see {@link tech.illuin.pipeline.annotation.Each}.
 *
 * @param name the name they go by, blank for any
 * @param latest whether what previous runs left is part of it
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public record ItemSelector(
    Class<? extends Result> type,
    String name,
    boolean latest
) {
    Stream<ResultDescriptor<?>> select(ResultDescriptors descriptors)
    {
        return (this.latest ? descriptors.latest() : descriptors.current())
            .filter(rd -> this.type.isInstance(rd.result()))
            .filter(rd -> this.name.isBlank() || this.name.equals(rd.result().name()))
        ;
    }
}
