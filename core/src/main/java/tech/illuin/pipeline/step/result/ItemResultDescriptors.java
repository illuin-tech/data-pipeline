package tech.illuin.pipeline.step.result;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
record ItemResultDescriptors(
    Item item,
    ResultContainer container
) implements ResultDescriptors {
    @Override
    public Stream<ResultDescriptor<?>> stream()
    {
        return this.container.descriptorStream(this.item);
    }

    @Override
    public Instant currentStart()
    {
        return this.container.createdAt();
    }
}
