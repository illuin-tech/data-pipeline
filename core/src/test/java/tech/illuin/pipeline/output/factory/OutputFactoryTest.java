package tech.illuin.pipeline.output.factory;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.context.SimpleContext;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.output.PipelineTag;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class OutputFactoryTest
{
    @Test
    public void testPipeline()
    {
        AtomicInteger counter = new AtomicInteger(0);

        var pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.<Void>of("test-output-factory")
            .setOutputFactory(CustomOutput::new)
            .registerSink((out, ctx) -> {
                if (out instanceof CustomOutput)
                    counter.incrementAndGet();
            })
            .build()
        );

        Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals(1, counter.get());
    }

    @Test
    public void testPipeline_shouldHandleAFailure()
    {
        Output recovery = new Output(new PipelineTag("recovery", "test-output-factory-failure", "anon"), new SimpleContext());
        var pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.<String>of("test-output-factory-failure")
            .setOutputFactory((tag, input, context) -> { throw new IllegalStateException("No output for " + input); })
            .setErrorHandler((exception, previous, input, context, tag) -> {
                Assertions.assertNull(previous);
                Assertions.assertEquals("No output for abc", exception.getMessage());
                return recovery;
            })
            .build()
        );

        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run("abc"));
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertSame(recovery, output);
    }

    @Test
    public void testPipeline_shouldRefuseANullContext()
    {
        var pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.<String>of("test-null-context").build());

        var exception = Assertions.assertThrows(IllegalArgumentException.class, () -> pipeline.run("abc", (Context) null));
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals("Runtime context cannot be null", exception.getMessage());
    }

    private static class CustomOutput extends Output
    {
        public CustomOutput(PipelineTag tag, Void input, Context context)
        {
            super(tag, context);
        }
    }
}
