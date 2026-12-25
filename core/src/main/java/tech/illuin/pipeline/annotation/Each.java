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

}
