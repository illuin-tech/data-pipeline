/**
 * Retry, time-limiter, circuit-breaker, bulkhead and rate-limiter wrappers for {@code Step} and {@code Sink} components, backed by resilience4j.
 */
@SuppressWarnings("requires-transitive-automatic")
module tech.illuin.pipeline.resilience4j
{
    requires transitive io.github.resilience4j.bulkhead;
    requires transitive io.github.resilience4j.circuitbreaker;
    requires transitive io.github.resilience4j.ratelimiter;
    requires transitive io.github.resilience4j.retry;
    requires transitive io.github.resilience4j.timelimiter;
    requires transitive tech.illuin.pipeline;

    exports tech.illuin.pipeline.resilience4j.execution.wrapper;
    exports tech.illuin.pipeline.resilience4j.execution.wrapper.config;
    exports tech.illuin.pipeline.resilience4j.execution.wrapper.config.circuitbreaker;
    exports tech.illuin.pipeline.resilience4j.execution.wrapper.config.retry;
    exports tech.illuin.pipeline.resilience4j.execution.wrapper.config.timelimiter;
    exports tech.illuin.pipeline.resilience4j.sink.wrapper.circuitbreaker;
    exports tech.illuin.pipeline.resilience4j.sink.wrapper.retry;
    exports tech.illuin.pipeline.resilience4j.sink.wrapper.timelimiter;
    exports tech.illuin.pipeline.resilience4j.step.wrapper.circuitbreaker;
    exports tech.illuin.pipeline.resilience4j.step.wrapper.retry;
    exports tech.illuin.pipeline.resilience4j.step.wrapper.timelimiter;
}
