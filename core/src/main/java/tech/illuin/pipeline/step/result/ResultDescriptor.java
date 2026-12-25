package tech.illuin.pipeline.step.result;

import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.ComponentTag;

import java.time.Instant;

/**
 * @param uid the uid of the descriptor, generated for each registered result
 * @param resultUid the uid of the result itself when it is {@link Indexable}, null otherwise. Results which share it are versions of the same thing, see {@link ResultDescriptors#latest()}
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public record ResultDescriptor<R extends Result>(
    String uid,
    ComponentTag tag,
    Instant createdAt,
    R result,
    String resultUid
) implements Indexable {
    public ResultDescriptor(String uid, ComponentTag tag, Instant createdAt, R result)
    {
        this(uid, tag, createdAt, result, result instanceof Indexable indexable ? indexable.uid() : null);
    }

    public ResultDescriptor(String uid, ComponentTag tag, R result)
    {
        this(uid, tag, Instant.now(), result);
    }
}
