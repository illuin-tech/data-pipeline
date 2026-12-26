package tech.illuin.pipeline.step.result;

import tech.illuin.pipeline.input.indexer.Indexable;

/**
 * A result over which a step or a sink is executed, see {@link tech.illuin.pipeline.annotation.Each}.
 * All the versions of a result are the same item.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class Item implements Indexable
{
    private final Class<?> type;
    private final Registration registration;

    /**
     * @param type the type the result was selected for
     */
    Item(Class<?> type, Registration registration)
    {
        this.type = type;
        this.registration = registration;
    }

    @Override
    public String uid()
    {
        ResultDescriptor<?> descriptor = this.registration.descriptor();
        return descriptor.resultUid() != null ? descriptor.resultUid() : descriptor.uid();
    }

    /**
     * @return what a step, its modifiers and a sink get to know the item by: the result if it is {@link Indexable}, its descriptor otherwise
     */
    public Indexable subject()
    {
        ResultDescriptor<?> descriptor = this.registration.descriptor();
        return descriptor.result() instanceof Indexable indexable ? indexable : descriptor;
    }

    Class<?> type()
    {
        return this.type;
    }

    Registration registration()
    {
        return this.registration;
    }

    Identity identity()
    {
        return this.registration.identity();
    }

    @Override
    public boolean equals(Object o)
    {
        return o instanceof Item item && this.identity().equals(item.identity());
    }

    @Override
    public int hashCode()
    {
        return this.identity().hashCode();
    }
}
