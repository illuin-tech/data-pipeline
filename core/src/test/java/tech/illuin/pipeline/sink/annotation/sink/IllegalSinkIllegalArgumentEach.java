package tech.illuin.pipeline.sink.annotation.sink;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.sink.annotation.SinkConfig;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class IllegalSinkIllegalArgumentEach
{
    private static final Logger logger = LoggerFactory.getLogger(IllegalSinkIllegalArgumentEach.class);

    @SinkConfig
    public void execute(@Each TestResult data)
    {
        logger.info("each: {}", data);
    }
}
