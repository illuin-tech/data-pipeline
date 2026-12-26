package tech.illuin.pipeline.annotation;

import jdk.jfr.Label;

import java.lang.annotation.*;

/**
 * Runs a step or a sink once for each {@link tech.illuin.pipeline.step.result.Result} of the parameter's type, whichever step returned it.
 * <p>
 * It goes through the current results, unless {@link Latest} or {@link Current} comes with it to tell which scope or which name to look for:
 * <pre>{@code public Result run(@Each @Latest Product product)}</pre>
 * These are the results a {@code Stream} argument would have.
 * <p>
 * None of its other arguments resolves to another result of that type, nor to what was only produced from another one. What a step returns is linked to the result it ran over.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
@Documented
@Inherited
@Label("Each")
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.PARAMETER})
public @interface Each
{
    /**
     * Whether the step or the sink can run over several results at the same time. It then has to be thread-safe, and can't rely on what is bound to the calling thread.
     * <p>
     * Its runs overlap as far as the pipeline allows, which it doesn't by default: see {@link tech.illuin.pipeline.builder.SimplePipelineBuilder#setMaxParallelism(int)}.
     * Those of a step all work on the results from before it, and what they return is registered once they are all over.
     */
    boolean parallel() default false;

    /**
     * How many results it can run over at the same time if it is {@link #parallel()}, when that has to be less than what the pipeline allows.
     * This doesn't make it parallel by itself.
     */
    int maxParallelism() default Integer.MAX_VALUE;
}
