package tech.illuin.pipeline.generic.pipeline.step;

import tech.illuin.pipeline.generic.model.A;
import tech.illuin.pipeline.generic.model.B;
import tech.illuin.pipeline.input.uid_generator.UIDGenerator;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Result;

import java.util.List;
import java.util.stream.Stream;

/**
 * Returns an {@link A} along with a {@link B} for each name, for {@link TestEachStep} to run over.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class TestLoader
{
    private final List<String> names;

    public TestLoader(String... names)
    {
        this.names = List.of(names);
    }

    @StepConfig(id = "test-loader")
    public MultiResult load(UIDGenerator generator)
    {
        List<B> bs = this.names.stream().map(name -> new B(generator.generate(), name)).toList();
        A a = new A(generator.generate(), bs);
        return MultiResult.of(Stream.<Result>concat(Stream.of(a), bs.stream()).toList());
    }
}
