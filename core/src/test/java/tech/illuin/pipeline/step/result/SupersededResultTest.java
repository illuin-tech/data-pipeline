package tech.illuin.pipeline.step.result;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.context.SimpleContext;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.ComponentFamily;
import tech.illuin.pipeline.output.ComponentTag;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.output.PipelineTag;
import tech.illuin.pipeline.step.annotation.StepConfig;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SupersededResultTest
{
    @Test
    public void testPipeline_shouldSupplyMostRecentVersion()
    {
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> createPipeline(
            "test-superseded",
            MultiResult.of(new Draft("a", 1), new Draft("b", 1)),
            new Draft("a", 2)
        ));

        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals("current=a2/a2/a2,b1 latest=a2/a2/a2,b1", output.results().current("reader").map(SupersededResultTest::status).orElse(null));
        Assertions.assertEquals(List.of("a1", "b1", "a2"), documents(output.results().stream()));
        Assertions.assertEquals(List.of("a2", "b1"), documents(output.results().current()));
        Assertions.assertEquals(List.of("a2", "b1"), documents(output.results().latest()));
    }

    @Test
    public void testPipeline_shouldSupplyMostRecentVersion_acrossRuns()
    {
        Pipeline<Object> first = Assertions.assertDoesNotThrow(() -> createPipeline(
            "test-superseded-first",
            MultiResult.of(new Draft("a", 1), new Draft("b", 1))
        ));
        Pipeline<Object> second = Assertions.assertDoesNotThrow(() -> createPipeline("test-superseded-second", new Draft("a", 2)));

        Output previous = Assertions.assertDoesNotThrow(() -> first.run());
        Output output = Assertions.assertDoesNotThrow(() -> second.run(null, new SimpleContext(previous)));
        Assertions.assertDoesNotThrow(first::close);
        Assertions.assertDoesNotThrow(second::close);

        Assertions.assertEquals("current=a2/a2/a2 latest=a2/a2/a2,b1", output.results().current("reader").map(SupersededResultTest::status).orElse(null));
        Assertions.assertEquals(List.of("a1", "b1", "a2"), documents(output.results().stream()));
        Assertions.assertEquals(List.of("a1", "b1"), documents(previous.results().latest()));
    }

    @Test
    public void testPipeline_shouldKeepHistory_nestedPipeline()
    {
        Pipeline<Object> nested = Assertions.assertDoesNotThrow(() -> createPipeline("test-superseded-nested", new Draft("a", 1), new Draft("a", 2)));
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("test-superseded-enclosing").registerStep(nested.asStep()).build());

        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);
        Assertions.assertDoesNotThrow(nested::close);

        Assertions.assertEquals(List.of("a1", "a2"), documents(output.results().stream()));
        Assertions.assertEquals(List.of("a2"), documents(output.results().current()));
    }

    @Test
    public void testPipeline_shouldSupersede_otherSubtype()
    {
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> createPipeline("test-superseded-subtype", new Draft("a", 1), new SignedDraft("a", 2)));

        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertEquals(List.of("a2"), documents(output.results().current()));
        Assertions.assertTrue(output.results().current(Draft.class).isEmpty());
        Assertions.assertTrue(output.results().current(SignedDraft.class).isPresent());
    }

    @Test
    public void testPipeline_shouldNotSupersede_unrelatedType()
    {
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> createPipeline("test-superseded-unrelated", new Draft("a", 1), new Recipient("a")));

        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run());
        Assertions.assertDoesNotThrow(pipeline::close);

        Assertions.assertTrue(output.results().current(Draft.class).isPresent());
        Assertions.assertTrue(output.results().current(Recipient.class).isPresent());
    }

    @Test
    public void testResultContainer_shouldSupersede_explicitUid()
    {
        var container = new ResultContainer();
        var tag = new ComponentTag(null, new PipelineTag(null, null, null), null, ComponentFamily.STEP);
        var instant = container.createdAt().plusSeconds(1);

        container.register("run", new ResultDescriptor<>("1", tag, instant, new TestResult("status", "ko"), "a"));
        container.register("run", new ResultDescriptor<>("2", tag, instant, new TestResult("status", "maybe"), "b"));
        container.register("run", new ResultDescriptor<>("3", tag, instant, new TestResult("status", "ok"), "a"));
        container.register("run", new ResultDescriptor<>("4", tag, instant, new TestResult("status", "no uid")));
        container.register("run", new ResultDescriptor<>("5", tag, instant, new TestResult("status", "no uid")));

        Assertions.assertEquals(List.of("3", "2", "4", "5"), container.descriptors().current().map(ResultDescriptor::uid).toList());
        Assertions.assertEquals(List.of("1", "2", "3", "4", "5"), container.descriptors().stream().map(ResultDescriptor::uid).toList());
    }

    private static Pipeline<Object> createPipeline(String name, Result... results)
    {
        var builder = Pipeline.of(name);
        for (Result result : results)
            builder.registerStep((input, view, context) -> result);
        return builder.registerStep(new Reader()).build();
    }

    private static List<String> documents(Stream<Result> results)
    {
        return results.filter(Document.class::isInstance).map(Document.class::cast).map(Document::print).toList();
    }

    private static String status(Result result)
    {
        return ((TestResult) result).status();
    }

    public static class Reader
    {
        @StepConfig(id = "reader")
        public Result read(
            @Current Document current,
            @Current Optional<Document> currentOptional,
            @Current Stream<Document> currentStream,
            @Latest Document latest,
            @Latest Optional<Document> latestOptional,
            @Latest Stream<Document> latestStream
        ) {
            return new TestResult("reader", "current=" + print(current, currentOptional, currentStream) + " latest=" + print(latest, latestOptional, latestStream));
        }

        private static String print(Document single, Optional<Document> optional, Stream<Document> stream)
        {
            return single.print() + "/" + optional.map(Document::print).orElse(null) + "/" + stream.map(Document::print).collect(Collectors.joining(","));
        }
    }

    public interface Document extends Indexable, Result
    {
        int version();

        default String print()
        {
            return this.uid() + this.version();
        }
    }

    private record Draft(
        String uid,
        int version
    ) implements Document {}

    private record SignedDraft(
        String uid,
        int version
    ) implements Document {}

    private record Recipient(
        String uid
    ) implements Indexable, Result {}
}
