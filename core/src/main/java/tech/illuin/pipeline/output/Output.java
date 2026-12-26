package tech.illuin.pipeline.output;

import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.step.result.ResultContainer;
import tech.illuin.pipeline.step.result.Results;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class Output implements Comparable<Output>
{
    private final PipelineTag tag;
    private final Instant createdAt;
    private final ResultContainer results;
    private final Context context;
    private Instant finishedAt;

    public Output(PipelineTag tag, Context context)
    {
        this(tag, Instant.now(), context);
    }

    public Output(PipelineTag tag, Instant createdAt, Context context)
    {
        this.tag = tag;
        this.context = context;
        this.createdAt = createdAt;
        this.results = new ResultContainer();
        context.parent().ifPresent(parent -> this.results().register(parent.results()));
    }

    public PipelineTag tag()
    {
        return this.tag;
    }

    public Instant createdAt()
    {
        return this.createdAt;
    }

    public synchronized Output finish()
    {
        if (this.finishedAt == null)
            this.finishedAt = Instant.now();
        return this;
    }

    public Optional<Instant> finishedAt()
    {
        return Optional.ofNullable(this.finishedAt);
    }

    public Context context()
    {
        return this.context;
    }

    public ResultContainer results()
    {
        return this.results;
    }

    public Results results(Indexable indexable)
    {
        return this.results.of(indexable);
    }

    @Override
    public boolean equals(Object o)
    {
        if (this == o)
            return true;
        if (o == null || getClass() != o.getClass())
            return false;

        Output output = (Output) o;
        return this.tag.equals(output.tag);
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(this.tag.uid());
    }

    @Override
    public int compareTo(Output o)
    {
        return this.tag.uid().compareTo(o.tag.uid());
    }
}
