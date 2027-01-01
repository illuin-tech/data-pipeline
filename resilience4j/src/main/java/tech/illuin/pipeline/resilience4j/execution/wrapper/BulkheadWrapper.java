package tech.illuin.pipeline.resilience4j.execution.wrapper;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import tech.illuin.pipeline.input.uid_generator.KSUIDGenerator;

/**
 * Limits concurrent calls without moving the step or sink to a different thread.
 *
 * @param <I> the pipeline input type
 */
public final class BulkheadWrapper<I> extends AdmissionWrapper<I>
{
    /**
     * Create a bulkhead shared by all components using this wrapper.
     *
     * @param config concurrency limit and wait policy
     */
    public BulkheadWrapper(BulkheadConfig config)
    {
        this(Bulkhead.of("bulkhead-" + KSUIDGenerator.INSTANCE.generate(), config));
    }

    /**
     * Share permits with other users of an existing bulkhead.
     *
     * @param bulkhead the semaphore bulkhead to use
     */
    public BulkheadWrapper(Bulkhead bulkhead)
    {
        super("bulkhead", bulkhead::executeCallable);
    }
}
