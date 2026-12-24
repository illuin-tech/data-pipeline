/**
 * Toolkit for describing data transformation pipelines by compositing simple reusable components.
 *
 * @see tech.illuin.pipeline.Pipeline
 */
@SuppressWarnings("requires-transitive-automatic")
module tech.illuin.pipeline
{
    /* Only the annotations use it, for their @Label */
    requires static jdk.jfr;

    /* Most of these are automatic modules, but their names come from their manifests and don't depend on a file name */
    requires transitive com.github.f4b6a3.ksuid;
    requires transitive com.github.f4b6a3.tsid;
    requires transitive com.github.f4b6a3.ulid;
    requires transitive com.github.f4b6a3.uuid;
    requires transitive micrometer.core;
    requires transitive micrometer.tracing;
    requires transitive org.slf4j;

    exports tech.illuin.pipeline;
    exports tech.illuin.pipeline.annotation;
    exports tech.illuin.pipeline.builder;
    exports tech.illuin.pipeline.builder.runner_compiler;
    exports tech.illuin.pipeline.builder.runner_compiler.argument_resolver;
    exports tech.illuin.pipeline.builder.runner_compiler.argument_resolver.mapper_factory;
    exports tech.illuin.pipeline.builder.runner_compiler.argument_resolver.method_arguments;
    exports tech.illuin.pipeline.close;
    exports tech.illuin.pipeline.context;
    exports tech.illuin.pipeline.execution.error;
    exports tech.illuin.pipeline.input.author_resolver;
    exports tech.illuin.pipeline.input.indexer;
    exports tech.illuin.pipeline.input.initializer;
    exports tech.illuin.pipeline.input.initializer.annotation;
    exports tech.illuin.pipeline.input.initializer.builder;
    exports tech.illuin.pipeline.input.initializer.execution.error;
    exports tech.illuin.pipeline.input.initializer.runner;
    exports tech.illuin.pipeline.input.uid_generator;
    exports tech.illuin.pipeline.metering;
    exports tech.illuin.pipeline.metering.manager;
    exports tech.illuin.pipeline.metering.mdc;
    exports tech.illuin.pipeline.metering.tag;
    exports tech.illuin.pipeline.observer;
    exports tech.illuin.pipeline.observer.descriptor;
    exports tech.illuin.pipeline.observer.descriptor.describable;
    exports tech.illuin.pipeline.observer.descriptor.model;
    exports tech.illuin.pipeline.output;
    exports tech.illuin.pipeline.output.factory;
    exports tech.illuin.pipeline.sink;
    exports tech.illuin.pipeline.sink.annotation;
    exports tech.illuin.pipeline.sink.builder;
    exports tech.illuin.pipeline.sink.execution.error;
    exports tech.illuin.pipeline.sink.execution.wrapper;
    exports tech.illuin.pipeline.sink.runner;
    exports tech.illuin.pipeline.step;
    exports tech.illuin.pipeline.step.annotation;
    exports tech.illuin.pipeline.step.builder;
    exports tech.illuin.pipeline.step.execution.condition;
    exports tech.illuin.pipeline.step.execution.error;
    exports tech.illuin.pipeline.step.execution.evaluator;
    exports tech.illuin.pipeline.step.execution.interruption;
    exports tech.illuin.pipeline.step.execution.wrapper;
    exports tech.illuin.pipeline.step.result;
    exports tech.illuin.pipeline.step.runner;
    exports tech.illuin.pipeline.step.variant;
}
