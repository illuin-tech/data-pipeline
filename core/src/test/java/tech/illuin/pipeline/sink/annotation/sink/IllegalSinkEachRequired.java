package tech.illuin.pipeline.sink.annotation.sink;

import tech.illuin.pipeline.annotation.Current;
import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.generic.pipeline.TestResult;
import tech.illuin.pipeline.sink.annotation.SinkConfig;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class IllegalSinkEachRequired
{
    @SinkConfig
    public void execute(@Each @Current(required = true) TestResult data) {}
}
