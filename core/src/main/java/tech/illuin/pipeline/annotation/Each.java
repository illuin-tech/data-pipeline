package tech.illuin.pipeline.annotation;

import jdk.jfr.Label;

import java.lang.annotation.*;

/**
 * Runs a step once for each {@link tech.illuin.pipeline.step.result.Result} of the parameter's type, whichever step returned it.
 * <p>
 * It goes through the current results, unless {@link Latest} or {@link Current} comes with it to tell which scope or which name to look for:
 * <pre>{@code public Result run(@Each @Latest Product product)}</pre>
 * These are the results a {@code Stream} argument would have.
 * <p>
 * What the step returns is linked to the result it ran over, and none of its other arguments resolves to another result of that type, nor to what was only produced from another one.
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
     * Whether the step can run over several results at the same time. It then has to be thread-safe, and can't rely on what is bound to the calling thread.
     * <p>
     * All its runs work on the results from before the step, and what they return is registered once they are all over.
     * They overlap as far as the pipeline allows, which it doesn't by default: see {@link tech.illuin.pipeline.builder.SimplePipelineBuilder#setMaxParallelism(int)}.
     */
    boolean parallel() default false;

    /**
     * How many results a {@link #parallel()} step can run over at the same time, when that has to be less than what the pipeline allows.
     * It doesn't make a step parallel by itself.
     */
    int maxParallelism() default Integer.MAX_VALUE;
}
