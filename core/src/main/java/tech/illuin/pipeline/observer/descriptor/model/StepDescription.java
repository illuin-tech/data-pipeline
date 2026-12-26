package tech.illuin.pipeline.observer.descriptor.model;

import java.util.Map;

/**
 * @param each what the step runs over, null if it runs once
 */
public record StepDescription(
    String id,
    Object step,
    String each,
    boolean isParallel,
    boolean pinned,
    Object executionWrapper,
    Object condition,
    Object resultEvaluator,
    Object errorHandler,
    Map<String, Metric> metrics
) {}
