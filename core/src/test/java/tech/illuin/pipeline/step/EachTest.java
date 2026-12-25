package tech.illuin.pipeline.step;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.PipelineResult;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.builder.SimplePipelineBuilder;
import tech.illuin.pipeline.context.Context;
import tech.illuin.pipeline.context.SimpleContext;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.output.PipelineTag;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.execution.evaluator.StepStrategy;
import tech.illuin.pipeline.step.execution.wrapper.StepWrapper;
import tech.illuin.pipeline.step.result.MultiResult;
import tech.illuin.pipeline.step.result.Result;
import tech.illuin.pipeline.step.result.ResultDescriptor;
import tech.illuin.pipeline.step.result.ResultView;
import tech.illuin.pipeline.step.variant.InputStep;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class EachTest
{
    @Test
    public void testPipeline_shouldOnlyProvideWhatRelatesToTheItem()
    {
        PageReader reader = new PageReader();
        run("test-each", builder -> builder
            .registerStep(returns(new TestResult("title", "T")))
            .registerStep(returns(new Document("a"), new Document("b")))
            .registerStep(new LanguageStep())
            .registerStep(new SplitStep())
            .registerStep(reader)
        );

        Assertions.assertEquals(List.of(
            "a1: document=a language=lang-a title=T pages=a1",
            "a2: document=a language=lang-a title=T pages=a2",
            "b1: document=b language=null title=T pages=b1",
            "b2: document=b language=null title=T pages=b2"
        ), reader.reads);
    }

    @Test
    public void testPipeline_shouldOnlyProvideWhatRelatesToTheItem_resultView()
    {
        ViewReader reader = new ViewReader();
        run("test-each-view", builder -> builder
            .registerStep(returns(new TestResult("title", "T")))
            .registerStep(returns(new Product("a", 1), new Product("b", 1)))
            .registerStep(new RenewStep())
            .registerStep(reader)
        );

        Assertions.assertEquals(List.of(
            "a2: current=[T, a2] history=[T, a1, a2] self=[a2] other=[b2]",
            "b2: current=[T, b2] history=[T, b1, b2] self=[b2] other=[a2]"
        ), reader.reads);
    }

    @Test
    public void testPipeline_shouldRunOverMostRecentVersion()
    {
        Output output = run("test-each-version", builder -> builder
            .registerStep(returns(new Product("a", 1), new Product("b", 1)))
            .registerStep(new RenewStep())
            .registerStep(new RenewStep())
        );

        Assertions.assertEquals(List.of("a1", "b1", "a2", "b2", "a3", "b3"), print(output.results().stream()));
        Assertions.assertEquals(List.of("a3", "b3"), print(output.results().current()));
        Assertions.assertEquals(List.of("a2", "a3"), print(output.results().of("a").stream()));
    }

    @Test
    public void testPipeline_shouldProvideMostRecentVersion_returnedOverAnotherItem()
    {
        Output output = run("test-each-shared", builder -> builder
            .registerStep(returns(new Product("total", 0)))
            .registerStep(returns(new Supplier("a"), new Supplier("b"), new Supplier("c")))
            .registerStep(new CountStep())
        );

        Assertions.assertEquals(List.of("total0", "total1", "total2", "total3"), print(output.results().stream(Product.class).map(Result.class::cast)));
        Assertions.assertEquals(3, output.results().current(Product.class).map(Product::version).orElse(null));
    }

    @Test
    public void testPipeline_shouldNotProvideReplacedVersion_ofAnotherItem()
    {
        List<String> reads = new ArrayList<>();
        run("test-each-states", builder -> builder
            .registerStep(returns(new Draft("a"), new Draft("b"), new Draft("c")))
            .registerStep(b -> b.step(new SignStep()).withCondition((object, context) -> !((Invoice) object).uid().equals("c")))
            .registerStep(new SignedReader(reads))
        );

        /* The third one is still a draft, the two others are no longer ones */
        Assertions.assertEquals(List.of("a: signed=[a] drafts=[c]", "b: signed=[b] drafts=[c]"), reads);
    }

    @Test
    public void testPipeline_shouldNotReachPreviousRuns_current()
    {
        Output previous = run("test-each-previous", builder -> builder.registerStep(returns(new Product("a", 1), new Product("b", 1))));
        Output output = run("test-each-current", previous, builder -> builder
            .registerStep(returns(new Product("a", 5)))
            .registerStep(new RenewStep())
        );

        Assertions.assertEquals(List.of("a6"), print(output.results().current()));
        Assertions.assertEquals(List.of("a6", "b1"), print(output.results().latest()));
    }

    @Test
    public void testPipeline_shouldReachPreviousRuns_latest()
    {
        NoteStep step = new NoteStep();
        Output first = run("test-each-first", builder -> builder.registerStep(returns(new Document("a"), new Document("b"))).registerStep(new LanguageStep()));
        Output second = run("test-each-second", first, builder -> builder.registerStep(step));
        Output third = run("test-each-third", second, builder -> builder.registerStep(step));

        /* The history of a document carries on without having to return it again */
        Assertions.assertEquals(List.of("a: lang-a", "b: null", "a: note(lang-a)", "b: note(null)"), step.reads);
        Assertions.assertEquals(2, third.results().stream(Document.class).count());
        Assertions.assertEquals(0, third.results().current().filter(Document.class::isInstance).count());
    }

    @Test
    public void testPipeline_shouldTellTypesApart_sameUid()
    {
        List<String> reads = new ArrayList<>();
        run("test-each-same-uid", builder -> builder
            .registerStep(returns(new Product("x", 1), new Supplier("x"), new Supplier("y")))
            .registerStep(new SupplierStep())
            .registerStep(b -> b.step(new RenewStep()).withEvaluation((result, object, input, context) -> StepStrategy.DISCARD_AND_CONTINUE))
            .registerStep(new RatingReader(reads))
        );

        Assertions.assertEquals(List.of("x: rating-x", "y: rating-y"), reads);
    }

    @Test
    public void testPipeline_shouldTellTypesApart_producedFromSameUid()
    {
        List<String> reads = new ArrayList<>();
        run("test-each-nested-same-uid", builder -> builder
            .registerStep(returns(new Product("x", 1), new Product("y", 1)))
            .registerStep(new SupplierOfProductStep())
            .registerStep(new SupplierStep())
            .registerStep(new RatingReader(reads))
        );

        Assertions.assertEquals(List.of("x: rating-x", "y: rating-y"), reads);
    }

    @Test
    public void testPipeline_shouldDiscardWhatWasProducedFromTheItem()
    {
        PageReader reader = new PageReader();
        PageReader pinned = new PageReader();
        run("test-each-discard", builder -> builder
            .registerStep(returns(new TestResult("title", "T")))
            .registerStep(returns(new Document("a"), new Document("b")))
            .registerStep(new SplitStep())
            .registerStep(b -> b
                .step(new LanguageStep())
                .withEvaluation((result, object, input, context) -> result instanceof MultiResult multi && multi.results().isEmpty() ? StepStrategy.CONTINUE : StepStrategy.DISCARD_AND_CONTINUE)
            )
            .registerStep(reader)
            .registerStep(b -> b.step(pinned).setPinned(true))
        );

        Assertions.assertEquals(List.of("b1", "b2"), reader.items());
        Assertions.assertEquals(List.of("a1", "a2", "b1", "b2"), pinned.items());
    }

    @Test
    public void testPipeline_shouldOnlyRunPinned_stop()
    {
        PageReader reader = new PageReader();
        PageReader pinned = new PageReader();
        Output output = run("test-each-stop", builder -> builder
            .registerStep(returns(new TestResult("title", "T")))
            .registerStep(returns(new Document("a"), new Document("b")))
            .registerStep(new SplitStep())
            .registerStep(b -> b.step(new LanguageStep()).withEvaluation((result, object, input, context) -> StepStrategy.STOP))
            .registerStep(reader)
            .registerStep(b -> b.step(pinned).setPinned(true))
        );

        Assertions.assertEquals(1, output.results().stream(TestResult.class).filter(r -> r.name().equals("language")).count());
        Assertions.assertEquals(List.of(), reader.items());
        Assertions.assertEquals(List.of("a1", "a2", "b1", "b2"), pinned.items());
    }

    @Test
    public void testPipeline_shouldProvideComponentsWithTheResult()
    {
        List<Indexable> objects = new ArrayList<>();
        Document document = new Document("a");
        Product product = new Product("b", 1);
        StepWrapper<Indexable, Object> recorder = step -> (object, input, payload, results, context) -> {
            objects.add(object);
            return step.execute(object, input, payload, results, context);
        };

        Output output = run("test-each-components", builder -> builder
            .registerStep(returns(document, product))
            .registerStep(b -> b
                .step(new LanguageStep())
                .withWrapper(recorder)
                .withCondition((object, context) -> objects.add(object))
                .withEvaluation((result, object, input, context) -> objects.add(object) ? StepStrategy.CONTINUE : null)
            )
            .registerStep(b -> b
                .step(new RenewStep())
                .withWrapper(recorder)
                .withCondition((object, context) -> objects.add(object))
                .withEvaluation((result, object, input, context) -> objects.add(object) ? StepStrategy.CONTINUE : null)
            )
        );

        ResultDescriptor<?> descriptor = output.results().descriptors().stream(Document.class).findFirst().orElseThrow();
        Assertions.assertEquals(List.of(descriptor, descriptor, descriptor, product, product, product), objects);
    }

    @Test
    public void testPipeline_shouldRunOverResults_whicheverComponentReturnsThem()
    {
        Pipeline<Object> nested = Pipeline.of("test-each-source-nested").registerStep(returns(new Product("a", 1))).build();
        Output output = run("test-each-source", builder -> builder
            .registerStep(nested.asStep())
            .registerStep(b -> b
                .step((InputStep<Object>) (input, results, context) -> { throw new IllegalStateException("interrupted"); })
                .withErrorHandler((exception, input, payload, results, context) -> new Product("b", 1))
            )
            .registerStep(new RenewStep())
        );
        Assertions.assertDoesNotThrow(nested::close);

        Assertions.assertEquals(List.of("a2", "b2"), print(output.results().current()));
    }

    @Test
    public void testPipeline_shouldKeepLinks_throughNestedPipeline()
    {
        PageReader nestedReader = new PageReader();
        PageReader reader = new PageReader();
        Pipeline<Object> nested = Pipeline.of("test-each-nested")
            .registerStep(new LatestSplitStep())
            .registerStep(nestedReader)
            .build();

        Output previous = run("test-each-nested-previous", builder -> builder
            .registerStep(returns(new Document("a"), new Document("b")))
            .registerStep(returns(new TestResult("title", "T")))
        );
        Output output = run("test-each-nested-enclosing", previous, builder -> builder
            .registerStep(new LatestLanguageStep())
            .registerStep(nested.asStep())
            .registerStep(reader)
        );
        Assertions.assertDoesNotThrow(nested::close);

        List<String> expected = List.of(
            "a1: document=a language=lang-a title=T pages=a1",
            "a2: document=a language=lang-a title=T pages=a2",
            "b1: document=b language=null title=T pages=b1",
            "b2: document=b language=null title=T pages=b2"
        );
        Assertions.assertEquals(expected, nestedReader.reads);
        Assertions.assertEquals(expected, reader.reads);
        /* Nothing is there twice, as what the nested run starts from comes both from its context and from the enclosing run */
        Assertions.assertEquals(2, output.results().stream(Document.class).count());
        Assertions.assertEquals(4, output.results().stream(Page.class).count());
    }

    @Test
    public void testPipeline_shouldRunNestedPipeline_overEachItem()
    {
        PageReader reader = new PageReader();
        Pipeline<Object> nested = Pipeline.of("test-each-nested-item").registerStep(new LatestSplitStep()).build();
        run("test-each-nested-items", builder -> builder
            .registerStep(returns(new TestResult("title", "T")))
            .registerStep(returns(new Document("a"), new Document("b")))
            .registerStep(new LanguageStep())
            .registerStep(new NestedStep(nested))
            .registerStep(reader)
        );
        Assertions.assertDoesNotThrow(nested::close);

        Assertions.assertEquals(List.of(
            "a1: document=a language=lang-a title=T pages=a1",
            "a2: document=a language=lang-a title=T pages=a2",
            "b1: document=b language=null title=T pages=b1",
            "b2: document=b language=null title=T pages=b2"
        ), reader.reads);
    }

    @Test
    public void testPipeline_shouldSkip_noItem()
    {
        RenewStep step = new RenewStep();
        Output output = run("test-each-empty", builder -> builder
            .registerStep(returns())
            .registerStep(step)
        );

        Assertions.assertEquals(0, output.results().stream().count());
    }

    @Test
    public void testPipeline_shouldNotCompile_nothingReturnsTheItems()
    {
        assertNotCompiling(builder -> builder.registerStep(new RenewStep()));
        assertNotCompiling(builder -> builder.registerStep(new SplitStep()).registerStep(returns(new Document("a"))));
        assertNotCompiling(builder -> builder.registerStep(new LatestSplitStep()).registerStep(new RenewStep()));

        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class, () -> Pipeline.of("test-each-missing").registerStep(new RenewStep()).build());
        Assertions.assertEquals("Step renew runs over each Product, a step registered before it is expected to return some", exception.getMessage());
    }

    @Test
    public void testPipeline_shouldCompile_somethingMayReturnTheItems()
    {
        assertCompiling(builder -> builder.registerStep(new LatestSplitStep()));
        assertCompiling(builder -> builder.registerStep(returns()).registerStep(new RenewStep()));
        assertCompiling(builder -> builder.registerStep(new AnyStep()).registerStep(new RenewStep()));
        assertCompiling(builder -> builder.registerStep(new AnyMultiStep()).registerStep(new RenewStep()));
        assertCompiling(builder -> builder.registerStep(new NestedStep(null)).registerStep(new RenewStep()));
        assertCompiling(builder -> builder.registerStep(new AnyCollectionStep<>()).registerStep(new RenewStep()));
    }

    private static Output run(String name, Consumer<SimplePipelineBuilder<Object>> steps)
    {
        return run(name, null, steps);
    }

    private static Output run(String name, Output previous, Consumer<SimplePipelineBuilder<Object>> steps)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of(name);
        steps.accept(builder);
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(builder::build);
        Output output = Assertions.assertDoesNotThrow(() -> pipeline.run(null, new SimpleContext(previous)));
        Assertions.assertDoesNotThrow(pipeline::close);
        return output;
    }

    private static void assertCompiling(Consumer<SimplePipelineBuilder<Object>> steps)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of("test-each-compiling");
        steps.accept(builder);
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(builder::build);
        Assertions.assertDoesNotThrow(pipeline::close);
    }

    private static void assertNotCompiling(Consumer<SimplePipelineBuilder<Object>> steps)
    {
        SimplePipelineBuilder<Object> builder = Pipeline.of("test-each-not-compiling");
        steps.accept(builder);
        Assertions.assertThrows(IllegalStateException.class, builder::build);
    }

    private static InputStep<Object> returns(Result... results)
    {
        return (input, view, context) -> MultiResult.of(results);
    }

    private static List<String> print(Stream<Result> results)
    {
        return results.map(EachTest::print).toList();
    }

    private static String print(Result result)
    {
        return switch (result) {
            case Product product -> product.uid() + product.version();
            case TestResult other -> other.status();
            default -> result.toString();
        };
    }

    public static class SplitStep
    {
        @StepConfig(id = "split")
        public List<Page> split(@Each Document document)
        {
            return List.of(new Page(document.title() + "1"), new Page(document.title() + "2"));
        }
    }

    public static class LatestSplitStep
    {
        @StepConfig(id = "split")
        public List<Page> split(@Each @Latest Document document)
        {
            return new SplitStep().split(document);
        }
    }

    /* Only the first document has a language */
    public static class LanguageStep
    {
        @StepConfig(id = "language")
        public Optional<TestResult> detect(@Each Document document)
        {
            return Optional.of(new TestResult("language", "lang-" + document.title())).filter(result -> document.title().equals("a"));
        }
    }

    public static class LatestLanguageStep
    {
        @StepConfig(id = "language")
        public Optional<TestResult> detect(@Each @Latest Document document)
        {
            return new LanguageStep().detect(document);
        }
    }

    public static class PageReader
    {
        private final List<String> reads = new ArrayList<>();

        @StepConfig(id = "read")
        public Result read(
            @Each Page page,
            @Latest Document document,
            @Latest(name = "language") Optional<TestResult> language,
            @Latest(name = "title") TestResult title,
            @Current Stream<Page> pages
        ) {
            this.reads.add(
                page.title() + ": document=" + document.title()
                + " language=" + language.map(TestResult::status).orElse(null)
                + " title=" + title.status()
                + " pages=" + pages.map(Page::title).collect(Collectors.joining(","))
            );
            return new TestResult("read", page.title());
        }

        private List<String> items()
        {
            return this.reads.stream().map(read -> read.substring(0, read.indexOf(':'))).toList();
        }
    }

    public static class ViewReader
    {
        private final List<String> reads = new ArrayList<>();

        @StepConfig(id = "read-view")
        public MultiResult read(@Each Product product, ResultView results)
        {
            this.reads.add(
                print(product) + ": current=" + print(results.current())
                + " history=" + print(results.stream())
                + " self=" + print(results.self().stream())
                + " other=" + print(results.of(product.uid().equals("a") ? "b" : "a").stream())
            );
            return MultiResult.empty();
        }
    }

    public static class NoteStep
    {
        private final List<String> reads = new ArrayList<>();

        @StepConfig(id = "note")
        public Result note(@Each @Latest Document document, @Latest Optional<TestResult> last)
        {
            String status = last.map(TestResult::status).orElse(null);
            this.reads.add(document.title() + ": " + status);
            return new TestResult("note", "note(" + status + ")");
        }
    }

    public static class RenewStep
    {
        @StepConfig(id = "renew")
        public Product renew(@Each Product product)
        {
            return new Product(product.uid(), product.version() + 1);
        }
    }

    public static class CountStep
    {
        @StepConfig(id = "count")
        public Product count(@Each Supplier supplier, @Current Product total)
        {
            return new Product(total.uid(), total.version() + 1);
        }
    }

    public static class SignStep
    {
        @StepConfig(id = "sign")
        public Signed sign(@Each Draft draft)
        {
            return new Signed(draft.uid());
        }
    }

    public record SignedReader(
        List<String> reads
    ) {
        @StepConfig(id = "read-signed")
        public Result read(@Each Signed invoice, @Current Stream<Signed> signed, @Current Stream<Draft> drafts)
        {
            this.reads.add(invoice.uid() + ": signed=" + signed.map(Invoice::uid).toList() + " drafts=" + drafts.map(Invoice::uid).toList());
            return new TestResult("read", invoice.uid());
        }
    }

    public static class SupplierStep
    {
        @StepConfig(id = "rate")
        public Result rate(@Each Supplier supplier)
        {
            return new TestResult("rating", "rating-" + supplier.uid());
        }
    }

    public static class SupplierOfProductStep
    {
        @StepConfig(id = "supplier")
        public Supplier find(@Each Product product)
        {
            return new Supplier(product.uid());
        }
    }

    public record RatingReader(
        List<String> reads
    ) {
        @StepConfig(id = "read-rating")
        public Result read(@Each Supplier supplier, @Current TestResult rating)
        {
            this.reads.add(supplier.uid() + ": " + rating.status());
            return new TestResult("read", supplier.uid());
        }
    }

    public record NestedStep(
        Pipeline<Object> nested
    ) {
        @StepConfig(id = "nested")
        public PipelineResult run(@Each @Latest Document document, ResultView results, PipelineTag tag, Context context) throws Exception
        {
            Output enclosing = new Output(tag, null, context);
            enclosing.results().register(results);
            return new PipelineResult(this.nested.run(null, new SimpleContext(enclosing)));
        }
    }

    public static class AnyStep
    {
        @StepConfig(id = "any")
        public Result run()
        {
            return new Product("a", 1);
        }
    }

    public static class AnyMultiStep
    {
        @StepConfig(id = "any-multi")
        public MultiResult run()
        {
            return MultiResult.of(new Product("a", 1));
        }
    }

    public static class AnyCollectionStep<R extends Result>
    {
        @StepConfig(id = "any-collection")
        public List<? extends R> run()
        {
            return List.of();
        }
    }

    public record Document(
        String title
    ) implements Result {}

    public record Page(
        String title
    ) implements Result {}

    public record Product(
        String uid,
        int version
    ) implements Indexable, Result {}

    public record Supplier(
        String uid
    ) implements Indexable, Result {}

    public sealed interface Invoice extends Indexable, Result {}

    public record Draft(
        String uid
    ) implements Invoice {}

    public record Signed(
        String uid
    ) implements Invoice {}
}
