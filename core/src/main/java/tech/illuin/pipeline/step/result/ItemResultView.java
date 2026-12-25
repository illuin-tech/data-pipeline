package tech.illuin.pipeline.step.result;

import tech.illuin.pipeline.input.indexer.Indexable;

import java.time.Instant;

/**
 * What a run over an {@link Item} has access to: the results of the other items are only within reach of {@link #of(Indexable)}.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
record ItemResultView(
    Item item,
    ResultContainer container
) implements ResultView {
    @Override
    public ResultDescriptors descriptors()
    {
        return new ItemResultDescriptors(this.item, this.container);
    }

    @Override
    public Instant currentStart()
    {
        return this.container.createdAt();
    }

    @Override
    public ScopedResults self()
    {
        return this.of(this.item);
    }

    @Override
    public ScopedResults of(Indexable indexable)
    {
        return this.of(indexable.uid());
    }

    @Override
    public ScopedResults of(String uid)
    {
        return new ScopedResults(uid, this.container);
    }
}
