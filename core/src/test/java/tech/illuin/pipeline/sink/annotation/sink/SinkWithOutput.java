package tech.illuin.pipeline.sink.annotation.sink;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.output.Output;
import tech.illuin.pipeline.sink.annotation.PipelineSinkAnnotationTest.StringCollector;
import tech.illuin.pipeline.sink.annotation.SinkConfig;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SinkWithOutput
{
    private final StringCollector collector;

    private static final Logger logger = LoggerFactory.getLogger(SinkWithOutput.class);

    public SinkWithOutput(StringCollector collector)
    {
        this.collector = collector;
    }

    @SinkConfig(id = "sink-with_output")
    public void execute(Output output)
    {
        logger.info("output: {}", output);
        this.collector.update(output.tag().uid());
    }
}
