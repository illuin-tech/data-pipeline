package tech.illuin.pipeline.sink.annotation.sink;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Input;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.sink.annotation.SinkConfig;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class IllegalSinkMultipleAnnotations
{
    private static final Logger logger = LoggerFactory.getLogger(IllegalSinkMultipleAnnotations.class);

    @SinkConfig
    public void execute(@Input @Current TestResult data)
    {
        logger.info("input-current: {}", data);
    }
}
