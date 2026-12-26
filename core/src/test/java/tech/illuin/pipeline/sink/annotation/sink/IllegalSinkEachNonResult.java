package tech.illuin.pipeline.sink.annotation.sink;

import tech.illuin.pipeline.annotation.Each;
import tech.illuin.pipeline.sink.annotation.SinkConfig;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class IllegalSinkEachNonResult
{
    @SinkConfig
    public void execute(@Each String data) {}
}
