package tech.illuin.pipeline.step.builder;


/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public interface StepAssembler<I>
{
    void assemble(StepBuilder<I> builder);

    default StepDescriptor<I> build(StepBuilder<I> builder)
    {
        this.assemble(builder);
        return builder.build();
    }
}
