package tech.illuin.pipeline.observer;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.Pipeline;
import tech.illuin.pipeline.close.OnCloseHandler;
import tech.illuin.pipeline.execution.error.PipelineErrorHandler;
import tech.illuin.pipeline.execution.phase.PipelinePhaseTest.Counters;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.observer.PipelineTest.StepWithDescription.MyStepDescription;
import tech.illuin.pipeline.observer.descriptor.DescriptionNotAvailableException;
import tech.illuin.pipeline.observer.descriptor.describable.Describable;
import tech.illuin.pipeline.observer.descriptor.describable.Description;
import tech.illuin.pipeline.observer.descriptor.model.PipelineDescription;
import tech.illuin.pipeline.observer.descriptor.model.StepDescription;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.output.PipelineTag;
import tech.illuin.pipeline.sink.EachSinkTest.ParallelSink;
import tech.illuin.pipeline.sink.EachSinkTest.SequentialSink;
import tech.illuin.pipeline.sink.builder.SinkDescriptor;
import tech.illuin.pipeline.step.ParallelEachTest.Document;
import tech.illuin.pipeline.step.ParallelEachTest.DocumentLoader;
import tech.illuin.pipeline.step.ParallelEachTest.ParallelStep;
import tech.illuin.pipeline.step.ParallelEachTest.SequentialStep;
import tech.illuin.pipeline.step.Step;
import tech.illuin.pipeline.step.annotation.PipelineStepAnnotationTest.TestObject;
import tech.illuin.pipeline.step.annotation.StepConfig;
import tech.illuin.pipeline.step.builder.StepDescriptor;
import tech.illuin.pipeline.step.result.Result;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static tech.illuin.pipeline.execution.phase.PipelinePhaseTest.createPipeline;
import static tech.illuin.pipeline.metering.MeterRegistryKey.PIPELINE_RUN_SUCCESS_KEY;
import static tech.illuin.pipeline.step.annotation.PipelineStepAnnotationTest.*;
import static tech.illuin.pipeline.step.execution.evaluator.ResultEvaluator.ALWAYS_CONTINUE;

public class PipelineTest
{
    @Test
    public void test__shouldDescribeCompositePipeline()
    {
        var meterRegistry = new SimpleMeterRegistry();
        var pipeline = createPipeline(
            "composite-describe",
            ALWAYS_CONTINUE,
            new Counters(),
            builder -> builder.addObservabilityComponent(meterRegistry)
        );

        Assertions.assertDoesNotThrow(() -> pipeline.run());
        PipelineDescription description = Assertions.assertDoesNotThrow(pipeline::describe);

        Assertions.assertEquals("composite-describe", description.id());
        Counter counter = Assertions.assertInstanceOf(Counter.class, meterRegistry.getMeters().stream()
            .filter(m -> m.getId().getName().equals(PIPELINE_RUN_SUCCESS_KEY.id()))
            .findFirst().orElse(null));
        Assertions.assertEquals(
            counter.count(),
            description.metrics().get(PIPELINE_RUN_SUCCESS_KEY.id()).values().get(counter.getId()).doubleValue()
        );

        Assertions.assertEquals(3, description.steps().size());
        String stepDesc = Assertions.assertInstanceOf(String.class, description.steps().get(0).step());
        Assertions.assertTrue(stepDesc.startsWith("tech.illuin.pipeline.execution.phase.PipelinePhaseTest$$Lambda"));
        String stepConditionDesc = Assertions.assertInstanceOf(String.class, description.steps().get(0).condition());
        Assertions.assertTrue(stepConditionDesc.startsWith("tech.illuin.pipeline.step.execution.condition.StepCondition$$Lambda"));
        String stepEvaluatorDesc = Assertions.assertInstanceOf(String.class, description.steps().get(0).resultEvaluator());
        Assertions.assertTrue(stepEvaluatorDesc.startsWith("tech.illuin.pipeline.step.execution.evaluator.ResultEvaluator$$Lambda"));
        String stepWrapperDesc = Assertions.assertInstanceOf(String.class, description.steps().get(0).executionWrapper());
        Assertions.assertTrue(stepWrapperDesc.startsWith("tech.illuin.pipeline.step.builder.StepBuilder$$Lambda"));
        String stepErrorHandlerDesc = Assertions.assertInstanceOf(String.class, description.steps().get(0).errorHandler());
        Assertions.assertTrue(stepErrorHandlerDesc.startsWith("tech.illuin.pipeline.step.execution.error.StepErrorHandler$$Lambda"));
        Assertions.assertFalse(description.steps().get(0).pinned());

        Assertions.assertEquals(2, description.sinks().size());
        String sinkDesc = Assertions.assertInstanceOf(String.class, description.sinks().get(0).sink());
        Assertions.assertTrue(sinkDesc.startsWith("tech.illuin.pipeline.execution.phase.PipelinePhaseTest$$Lambda"));
        String sinkWrapperDesc = Assertions.assertInstanceOf(String.class, description.sinks().get(0).executionWrapper());
        Assertions.assertTrue(sinkWrapperDesc.startsWith("tech.illuin.pipeline.sink.builder.SinkBuilder$$Lambda"));
        String sinkErrorHandlerDesc = Assertions.assertInstanceOf(String.class, description.sinks().get(0).errorHandler());
        Assertions.assertTrue(sinkErrorHandlerDesc.startsWith("tech.illuin.pipeline.sink.execution.error.SinkErrorHandler$$Lambda"));
        Assertions.assertFalse(description.sinks().get(0).isAsync());

        Assertions.assertDoesNotThrow(pipeline::close);
    }

    @Test
    public void test__shouldFailOnLambdaPipeline()
    {
        Pipeline<String> pipeline = (input, ctx) -> new Output(
            new PipelineTag("abc", "def", "ghi"),
            ctx
        );

        Assertions.assertThrows(DescriptionNotAvailableException.class, pipeline::describe);
    }

    @Test
    public void test__shouldCloseObservers()
    {
        var observer = new OpenClosedObserver();
        Assertions.assertFalse(observer.isOpen());

        var pipeline = createPipeline(
            "composite-close",
            ALWAYS_CONTINUE,
            new Counters(),
            builder -> builder.registerObserver(observer)
        );
        Assertions.assertTrue(observer.isOpen());

        Assertions.assertDoesNotThrow(pipeline::close);
        Assertions.assertFalse(observer.isOpen());
    }

    @Test
    public void test__shouldHandleRecursiveDescription()
    {
        var pipeline = Assertions.assertDoesNotThrow(
            () -> createPipeline_latest(
                "recursive-describe",
                builder -> builder.registerStep(new StepWithDescription())
            )
        );

        Assertions.assertDoesNotThrow(() -> pipeline.run("input"));
        PipelineDescription description = Assertions.assertDoesNotThrow(pipeline::describe);

        Assertions.assertEquals(5, description.steps().size());
        Assertions.assertEquals("tech.illuin.pipeline.step.annotation.step.StepWithInput", description.steps().get(0).step());
        Assertions.assertEquals("tech.illuin.pipeline.step.annotation.step.StepWithInputAndLatest", description.steps().get(1).step());
        Assertions.assertEquals("tech.illuin.pipeline.step.annotation.step.StepWithInputAndLatestOptional", description.steps().get(2).step());
        Assertions.assertEquals("tech.illuin.pipeline.step.annotation.step.StepWithInputAndLatestStream", description.steps().get(3).step());
        Assertions.assertEquals(new MyStepDescription("StepWithDescription", 12), description.steps().get(4).step());
    }

    @Test
    public void test__shouldDescribeWhatAStepRunsOver()
    {
        String type = TestObject.class.getName();
        String namedType = TestResult.class.getName();

        Assertions.assertEquals(Arrays.asList(null, type), describeEach(createPipeline_each("each-describe")));
        Assertions.assertEquals(List.of("@Latest " + type), describeEach(createPipeline_eachLatest("each-latest-describe")));
        Assertions.assertEquals(Arrays.asList(null, null, "@Current(name = \"annotation-named\") " + namedType), describeEach(createPipeline_eachNamed("each-named-describe")));
    }

    @Test
    public void test__shouldDescribeParallelSteps()
    {
        Assertions.assertEquals(List.of(false, true, false, false), describeParallel(8));
        Assertions.assertEquals(List.of(false, false, false, false), describeParallel(1));
    }

    @Test
    public void test__shouldDescribeSinksOverResults()
    {
        String type = Document.class.getName();
        Assertions.assertEquals(List.of("null false", type + " true", type + " false", type + " false"), describeSinks(8));
        Assertions.assertEquals(List.of("null false", type + " false", type + " false", type + " false"), describeSinks(1));
    }

    private static List<String> describeSinks(int maxParallelism)
    {
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("parallel-sinks-describe")
            .registerStep(new DocumentLoader(1))
            .registerSink((output, context) -> {})
            .registerSink(new ParallelSink(document -> {}))
            .registerSink(new SequentialSink(document -> {}))
            .registerSink(builder -> builder.sink(new ParallelSink(document -> {})).withId("one-at-a-time").setMaxParallelism(1))
            .setMaxParallelism(maxParallelism)
            .build()
        );
        PipelineDescription description = Assertions.assertDoesNotThrow(pipeline::describe);
        Assertions.assertDoesNotThrow(pipeline::close);
        return description.sinks().stream().map(sink -> sink.each() + " " + sink.isParallel()).toList();
    }

    private static List<Boolean> describeParallel(int maxParallelism)
    {
        Pipeline<Object> pipeline = Assertions.assertDoesNotThrow(() -> Pipeline.of("parallel-describe")
            .registerStep(new DocumentLoader(1))
            .registerStep(new ParallelStep(document -> {}))
            .registerStep(new SequentialStep(document -> {}))
            .registerStep(builder -> builder.step(new ParallelStep(document -> {})).withId("one-at-a-time").setMaxParallelism(1))
            .setMaxParallelism(maxParallelism)
            .build()
        );
        PipelineDescription description = Assertions.assertDoesNotThrow(pipeline::describe);
        Assertions.assertDoesNotThrow(pipeline::close);
        return description.steps().stream().map(StepDescription::isParallel).toList();
    }

    private static List<String> describeEach(Pipeline<?> pipeline)
    {
        PipelineDescription description = Assertions.assertDoesNotThrow(pipeline::describe);
        Assertions.assertDoesNotThrow(pipeline::close);
        return description.steps().stream().map(StepDescription::each).toList();
    }

    @Test
    public void test__shouldDescribePipelineWithDynamicTags()
    {
        var meterRegistry = new SimpleMeterRegistry();
        var pipeline = Pipeline.<String>of("multi-tag-pipeline")
            .setTagResolver((metricTags, input, context) -> {
                if (input != null) {
                    metricTags.put("bu", input);
                }
            })
            .registerStep((Step<String>) (obj, input, results, context) -> new TestResult("tag-res", "done"))
            .registerSink((results, context) -> {})
            .addObservabilityComponent(meterRegistry)
            .build();

        Assertions.assertDoesNotThrow(() -> pipeline.run("finance"));
        Assertions.assertDoesNotThrow(() -> pipeline.run("marketing"));
        Assertions.assertDoesNotThrow(() -> pipeline.run("marketing"));

        PipelineDescription description = Assertions.assertDoesNotThrow(pipeline::describe);
        Assertions.assertEquals("multi-tag-pipeline", description.id());
        Assertions.assertNotNull(description.metrics());

        var totalMetric = description.metrics().get("pipeline.run.total");
        Assertions.assertNotNull(totalMetric);
        Assertions.assertEquals(2, totalMetric.values().size());

        double financeCount = totalMetric.values().entrySet().stream()
            .filter(e -> "finance".equals(e.getKey().getTag("bu")))
            .mapToDouble(e -> e.getValue().doubleValue())
            .sum();
        double marketingCount = totalMetric.values().entrySet().stream()
            .filter(e -> "marketing".equals(e.getKey().getTag("bu")))
            .mapToDouble(e -> e.getValue().doubleValue())
            .sum();

        Assertions.assertEquals(1.0, financeCount);
        Assertions.assertEquals(2.0, marketingCount);

        Assertions.assertEquals(1, description.steps().size());
        var stepResultMetric = description.steps().get(0).metrics().get("pipeline.step.result.total");
        Assertions.assertNotNull(stepResultMetric);
        Assertions.assertEquals(2, stepResultMetric.values().size());

        Assertions.assertDoesNotThrow(pipeline::close);
    }

    @Test
    public void test__shouldScaleDescriptorObserverPerformance() throws Exception
    {
        var meterRegistry = new SimpleMeterRegistry();
        var pipeline = Pipeline.<Integer>of("scale-test-pipeline")
            .setTagResolver((metricTags, input, context) -> {
                metricTags.put("bu", String.valueOf(input));
            })
            .registerStep((Step<Integer>) (obj, input, results, context) -> new TestResult("res", "ok"))
            .addObservabilityComponent(meterRegistry)
            .build();

        for (int i = 0; i < 50; i++)
        {
            pipeline.run(i % 10);
        }

        // Register thousands of noise meters simulating large multi-tenant metrics
        for (int i = 0; i < 5000; i++)
        {
            meterRegistry.counter("unrelated.metric", "bu", "bu-" + i, "pipeline", "other-" + (i % 20)).increment();
        }

        long start = System.currentTimeMillis();
        for (int i = 0; i < 100; i++)
        {
            PipelineDescription desc = pipeline.describe();
            Assertions.assertEquals("scale-test-pipeline", desc.id());
        }
        long duration = System.currentTimeMillis() - start;
        // Verify fast execution of 100 describe() calls over 5,000+ meters
        Assertions.assertTrue(duration < 2000, "describe() took too long: " + duration + "ms");

        Assertions.assertDoesNotThrow(pipeline::close);
    }

    private static class OpenClosedObserver implements Observer
    {
        private final AtomicBoolean state = new AtomicBoolean(false);

        @Override
        public <I> void init(
            String id,
            List<StepDescriptor<I>> steps,
            List<SinkDescriptor> sinks,
            PipelineErrorHandler errorHandler,
            List<OnCloseHandler> onCloseHandlers,
            MeterRegistry meterRegistry
        ) {
            this.state.set(true);
        }

        @Override
        public void close()
        {
            this.state.set(false);
        }

        public boolean isOpen()
        {
            return this.state.get();
        }
    }

    public static class StepWithDescription implements Describable
    {
        @StepConfig(id = "step-with_description")
        public Result execute()
        {
            return new TestResult("annotation-test", "whatever");
        }

        @Override
        public Description describe()
        {
            return new MyStepDescription(this.getClass().getSimpleName(), 12);
        }

        public record MyStepDescription(
            String name,
            int value
        ) implements Description {}
    }
}
