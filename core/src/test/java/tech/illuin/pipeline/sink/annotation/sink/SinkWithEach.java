package tech.illuin.pipeline.sink.annotation.sink;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.annotation.Latest;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.sink.annotation.SinkConfig;
import tech.illuin.pipeline.step.annotation.PipelineStepAnnotationTest.TestObject;

import java.util.List;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SinkWithEach
{
    private final List<String> received;

    private static final Logger logger = LoggerFactory.getLogger(SinkWithEach.class);

    public SinkWithEach(List<String> received)
    {
        this.received = received;
    }

    @SinkConfig(id = "sink-with_each")
    public void execute(@Each TestObject object)
    {
        logger.info("each: {}", object);
        this.received.add("each(" + object.uid() + ")");
    }

    public static class WithCurrent
    {
        private final List<String> received;

        public WithCurrent(List<String> received)
        {
            this.received = received;
        }

        @SinkConfig(id = "sink-with_each+current")
        public void execute(@Each TestObject object, @Current TestResult result)
        {
            logger.info("each: {} current: {}", object, result);
            this.received.add("each(" + object.uid() + ")->single(" + result.status() + ")");
        }
    }

    public static class LatestScope
    {
        private final List<String> received;

        public LatestScope(List<String> received)
        {
            this.received = received;
        }

        @SinkConfig(id = "sink-with_each+latest")
        public void execute(@Each @Latest TestObject object)
        {
            logger.info("each latest: {}", object);
            this.received.add("each(" + object.uid() + ")");
        }
    }

    public static class Named
    {
        private final List<String> received;

        public Named(List<String> received)
        {
            this.received = received;
        }

        @SinkConfig(id = "sink-with_each+named")
        public void execute(@Each @Current(name = "annotation-named") TestResult result)
        {
            logger.info("each named: {}", result);
            this.received.add("each(" + result.name() + ")");
        }
    }
}
