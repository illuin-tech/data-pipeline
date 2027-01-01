package tech.illuin.pipeline.resilience4j.execution.wrapper;

import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import tech.illuin.pipeline.input.uid_generator.KSUIDGenerator;

/**
 * Limits the number of calls per refresh period across all steps and sinks using this wrapper.
 *
 * @param <I> the pipeline input type
 */
public final class RateLimiterWrapper<I> extends AdmissionWrapper<I>
{
    /**
     * Create a rate limiter shared by all components using this wrapper.
     *
     * @param config rate limit, refresh period and wait policy
     */
    public RateLimiterWrapper(RateLimiterConfig config)
    {
        this(RateLimiter.of("rate-limiter-" + KSUIDGenerator.INSTANCE.generate(), config));
    }

    /**
     * Share permissions with other users of an existing rate limiter.
     *
     * @param rateLimiter the rate limiter to use
     */
    public RateLimiterWrapper(RateLimiter rateLimiter)
    {
        super("rate-limiter", rateLimiter::executeCallable);
    }
}
