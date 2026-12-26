package tech.illuin.pipeline.step.result;

import tech.illuin.pipeline.input.indexer.Indexable;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class GlobalResultView implements ResultView
{
    private final ResultContainer container;

    GlobalResultView(ResultContainer container)
    {
        this.container = container;
    }

    @Override
    public Stream<Result> stream()
    {
        return this.container.stream();
    }

    @Override
    public ResultDescriptors descriptors()
    {
        return new GlobalResultDescriptors(this.container);
    }

    @Override
    public Instant currentStart()
    {
        return this.container.createdAt();
    }

    public ScopedResults of(Indexable indexable)
    {
        return new ScopedResults(indexable.uid(), this.container);
    }

    public ScopedResults of(String uid)
    {
        return new ScopedResults(uid, this.container);
    }
}
