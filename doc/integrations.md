# Integrations

## Micrometer

### Metrics

`data-pipeline` automatically manages a number of micrometer meters in order to give insights into the performance and reliability of a pipeline and its components.

In order to enable activity tracking through micrometer, pass a `io.micrometer.core.instrument.MeterRegistry` to the pipeline builder:

```java
var pipeline = Pipeline.of("my-pipeline")
    // register steps, sinks, etc.
    .addObservabilityComponent(meterRegistry)
    //.build()
;
```

In order to enable [a custom `TagResolver`](/doc/modifiers_and_hooks.md#tag-resolvers) for additional tags, pass it to the pipeline builder:

```java
var pipeline = Pipeline.of("my-pipeline")
    // register steps, sinks, etc.
    .setTagResolver(myTagResolver)
    //.build()
;
```

Here is a list of meters managed out-of-the-box by `data-pipeline`.
Each of these have a number of predefined tags like the `pipeline` name, or a `result` type.

| scope          | meter                                     | type      | tags                             | description                                |
|----------------|-------------------------------------------|-----------|----------------------------------|--------------------------------------------|
| pipeline       | `pipeline.run`                            | `timer`   | `pipeline`                       | Pipeline execution timer                   |
| pipeline       | `pipeline.run.total`                      | `counter` | `pipeline`                       | Total count of pipeline runs               |
| pipeline       | `pipeline.run.success`                    | `counter` | `pipeline`                       | Total count of successful pipeline runs    |
| pipeline       | `pipeline.run.failure`                    | `counter` | `pipeline`                       | Total count of failed pipeline runs        |
| pipeline       | `pipeline.run.error.total`                | `counter` | `pipeline` `error`               | Total count of pipeline exceptions         |
| initialization | `pipeline.initialization.run`             | `timer`   | `pipeline` `initializer`         | Initializer execution timer                |
| initialization | `pipeline.initialization.run.total`       | `counter` | `pipeline` `initializer`         | Total count of initializer runs            |
| initialization | `pipeline.initialization.run.success`     | `counter` | `pipeline` `initializer`         | Total count of successful initializer runs |
| initialization | `pipeline.initialization.run.failure`     | `counter` | `pipeline` `initializer`         | Total count of failed initializer runs     |
| initialization | `pipeline.initialization.error.total`     | `counter` | `pipeline` `initializer` `error` | Total count of initializer exceptions      |
| step           | `pipeline.step.run`                       | `timer`   | `pipeline` `step`                | Step execution timer                       |
| step           | `pipeline.step.run.total`                 | `counter` | `pipeline` `step`                | Total count of step runs                   |
| step           | `pipeline.step.run.success`               | `counter` | `pipeline` `step`                | Total count of successful step runs        |
| step           | `pipeline.step.run.failure`               | `counter` | `pipeline` `step`                | Total count of failed step runs            |
| step           | `pipeline.step.result.total`              | `counter` | `pipeline` `step` `result`       | Total count of step results                |
| step           | `pipeline.step.error.total`               | `counter` | `pipeline` `step` `error`        | Total count of step exceptions             |
| sink           | `pipeline.sink.run`                       | `timer`   | `pipeline` `sink`                | Sink execution timer                       |
| sink           | `pipeline.sink.run.total`                 | `counter` | `pipeline` `sink`                | Total count of sink runs                   |
| sink           | `pipeline.sink.run.success`               | `counter` | `pipeline` `sink`                | Total count of successful sink runs        |
| sink           | `pipeline.sink.run.failure`               | `counter` | `pipeline` `sink`                | Total count of failed sink runs            |
| sink           | `pipeline.sink.error.total`               | `counter` | `pipeline` `sink` `error`        | Total count of sink exceptions             |

### Tracing

`data-pipeline` also manages tracing spans via `micrometer-tracing` on core components:
* pipeline execution
* pipeline phases: initialization, steps and sinks

In order to enable tracing through micrometer, pass a `io.micrometer.tracing.Tracer` to the pipeline builder:

```java
var pipeline = Pipeline.of("my-pipeline")
    // register steps, sinks, etc.
    .addObservabilityComponent(tracer)
    //.build()
;
```

## Prometheus

Given the micrometer integration [above](#metrics), existing meters are trivially converted to prometheus metrics:
* through `micrometer-registry-prometheus`: [Prometheus integration](https://micrometer.io/docs/registry/prometheus) ; note that there are many alternatives such as [OTLP, Influx, Graphite or Datadog](https://micrometer.io/docs)
* or in a spring-boot application for instance: [Production-ready Features - Prometheus](https://docs.spring.io/spring-boot/docs/current/reference/html/actuator.html#actuator.metrics.export.prometheus)

In which case, the following metrics should become available:

| metric                                      | micrometer meter                      | type      | tags                                | description                                        |
|---------------------------------------------|---------------------------------------|-----------|-------------------------------------|----------------------------------------------------|
| `pipeline_run_seconds_count`                | `pipeline.run`                        | `counter` | `pipeline`                          | Total count of pipeline runs (micrometer Timer)    |
| `pipeline_run_seconds_sum`                  | `pipeline.run`                        | `counter` | `pipeline`                          | Total seconds spent in pipeline runs               |
| `pipeline_run_seconds_max`                  | `pipeline.run`                        | `gauge`   | `pipeline`                          | Max. seconds spent in a pipeline run               |
| `pipeline_run_total`                        | `pipeline.run.total`                  | `counter` | `pipeline`                          | Total count of pipeline runs                       |
| `pipeline_run_success_total`                | `pipeline.run.success`                | `counter` | `pipeline`                          | Total count of successful pipeline runs            |
| `pipeline_run_failure_total`                | `pipeline.run.failure`                | `counter` | `pipeline`                          | Total count of failed pipeline runs                |
| `pipeline_run_error_total`                  | `pipeline.run.error.total`            | `counter` | `pipeline` `error`                  | Total count of pipeline exceptions                 |
| `pipeline_initialization_run_seconds_count` | `pipeline.initialization.run`         | `counter` | `pipeline` `initializer`            | Total count of initializer runs (micrometer Timer) |
| `pipeline_initialization_run_seconds_sum`   | `pipeline.initialization.run`         | `counter` | `pipeline` `initializer`            | Total seconds spent in initializer runs            |
| `pipeline_initialization_run_seconds_max`   | `pipeline.initialization.run`         | `gauge`   | `pipeline` `initializer`            | Max. seconds spent in an initializer run           |
| `pipeline_initialization_run_total`         | `pipeline.initialization.run.total`   | `counter` | `pipeline` `initializer`            | Total count of initializer runs                    |
| `pipeline_initialization_run_success_total` | `pipeline.initialization.run.success` | `counter` | `pipeline` `initializer`            | Total count of initializer pipeline runs           |
| `pipeline_initialization_run_failure_total` | `pipeline.initialization.run.failure` | `counter` | `pipeline` `initializer`            | Total count of failed initializer runs             |
| `pipeline_initialization_error_total`       | `pipeline.initialization.error.total` | `counter` | `pipeline` `initializer` `error`    | Total count of initializer exceptions              |
| `pipeline_step_run_seconds_count`           | `pipeline.step.run`                   | `counter` | `pipeline` `step`                   | Total count of step runs (micrometer Timer)        |
| `pipeline_step_run_seconds_sum`             | `pipeline.step.run`                   | `counter` | `pipeline` `step`                   | Total seconds spent in step runs                   |
| `pipeline_step_run_seconds_max`             | `pipeline.step.run`                   | `gauge`   | `pipeline` `step`                   | Max. seconds spent in an step run                  |
| `pipeline_step_run_total`                   | `pipeline.step.run.total`             | `counter` | `pipeline` `step`                   | Total count of step runs                           |
| `pipeline_step_run_success_total`           | `pipeline.step.run.success`           | `counter` | `pipeline` `step`                   | Total count of step pipeline runs                  |
| `pipeline_step_run_failure_total`           | `pipeline.step.run.failure`           | `counter` | `pipeline` `step`                   | Total count of failed step runs                    |
| `pipeline_step_result_total`                | `pipeline.step.result.total`          | `counter` | `pipeline` `step` `result`          | Total count of step results                        |
| `pipeline_step_error_total`                 | `pipeline.step.error.total`           | `counter` | `pipeline` `step` `error`           | Total count of step exceptions                     |
| `pipeline_sink_run_seconds_count`           | `pipeline.sink.run`                   | `counter` | `pipeline` `sink`                   | Total count of sink runs (micrometer Timer)        |
| `pipeline_sink_run_seconds_sum`             | `pipeline.sink.run`                   | `counter` | `pipeline` `sink`                   | Total seconds spent in sink runs                   |
| `pipeline_sink_run_seconds_max`             | `pipeline.sink.run`                   | `gauge`   | `pipeline` `sink`                   | Max. seconds spent in an sink run                  |
| `pipeline_sink_run_total`                   | `pipeline.sink.run.total`             | `counter` | `pipeline` `sink`                   | Total count of sink runs                           |
| `pipeline_sink_run_success_total`           | `pipeline.sink.run.success`           | `counter` | `pipeline` `sink`                   | Total count of sink pipeline runs                  |
| `pipeline_sink_run_failure_total`           | `pipeline.sink.run.failure`           | `counter` | `pipeline` `sink`                   | Total count of failed sink runs                    |
| `pipeline_sink_error_total`                 | `pipeline.sink.error.total`           | `counter` | `pipeline` `sink` `error`           | Total count of sink exceptions                     |

## MDC Logging

`data-pipeline` leverages MDC [through slf4j](https://www.slf4j.org/manual.html#mdc) for labelling logs with contextual information such as [pipeline](/doc/result_data_model.md#pipelinetag) and [component](/doc/result_data_model.md#componenttag) tags.
For instance, using [logback](https://logback.qos.ch) with [Loki4jAppender](https://github.com/loki4j/loki-logback-appender), doing a simple tweak in your `logback.xml` enables log marker processing:

```xml
<configuration>
    <appender name="LOKI" class="com.github.loki4j.logback.Loki4jAppender">
        <http>
            <url>${LOKI_HOST}${LOKI_ENDPOINT}</url>
        </http>
        <format>
            <label>
                <!-- if you add %mdc all tags will be passed as labels -->
                <!-- you can also require specific keys, see https://logback.qos.ch/manual/layouts.html#mdc for more info -->
                <pattern>app=my-app,level=%level,%mdc</pattern>
                <readMarkers>true</readMarkers> 
            </label>
            <!-- ...along with the rest of your configuration -->
        </format>
    </appender>
    <!-- ...along with the rest of your configuration -->
</configuration>
```

As a result, this is the kind of label that you will get on marked logs:

![](resources/loki-logback.png)

## Grafana

With standardized prometheus metrics available, offering a grafana dashboard template becomes accessible.

Here is an example of one such dashboard in action:

![](resources/data-pipeline-grafana.png)

## Resilience4j

`data-pipeline` comes with several implementations of [component wrappers](/doc/modifiers_and_hooks.md#wrappers), they enable typical resilience use-cases such as retrying a component in case of error, or limiting the time spent in a component. 

> 🚨 These functionalities require the `data-pipeline-resilience4j` extension
> 
> It can be added to your `pom.xml` as follows:

```xml
<dependency>
    <groupId>tech.illuin</groupId>
    <artifactId>data-pipeline-resilience4j</artifactId>
    <version>0.33.2</version>
</dependency>
```

### CircuitBreaker

The CircuitBreaker wrapper can be applied on `Step` or `Sink` functions, and enables circuit-breaking capabilities for the component.
The implementation leverages the [circuit-breaker `resilience4j` component](https://resilience4j.readme.io/docs/circuitbreaker), see their documentation for more information on use-cases and configuration.

![](https://files.readme.io/39cdd54-state_machine.jpg)

A circuit-breaker can be added on a `StepAssembler` with its `withWrapper` function, it is configured using the resilience4j `CircuitBreakerConfig` class:

```java
var config = CircuitBreakerConfig.custom()
    .failureRateThreshold(50)
    .slowCallRateThreshold(50)
    .waitDurationInOpenState(Duration.of(1, SECONDS))
    .slowCallDurationThreshold(Duration.of(2, SECONDS))
    .build()
;

var pipeline = Pipeline.of("my-pipeline")
    .registerStep(builder -> builder
        .step(new MyStep())
        .withWrapper(new CircuitBreakerWrapper<>(config))
    )
    //.build()
;
```

### Retry

The Retry wrapper can be applied on `Step` or `Sink` functions, and enables retry capabilities for the component.
The implementation leverages the [retry `resilience4j` component](https://resilience4j.readme.io/docs/retry), 💡 see their documentation for more information on use-cases and configuration.

A retry can be added on a `StepAssembler` with its `withWrapper` function, it is configured using the resilience4j `RetryConfig` class:

```java
var config = RetryConfig.custom()
    .maxAttempts(2)
    .waitDuration(Duration.of(100, MILLISECONDS))
    .build()
;

var pipeline = Pipeline.of("my-pipeline")
    .registerStep(builder -> builder
        .step(new MyStep())
        .withWrapper(new RetryWrapper<>(config))
    )
    .build()
;
```

### TimeLimiter

The TimeLimiter wrapper can be applied on `Step` or `Sink` functions, and enables timeout capabilities for the component.
The implementation leverages the [time-limiter `resilience4j` component](https://resilience4j.readme.io/docs/timeout), 💡 see their documentation for more information on use-cases and configuration.

A timeout can be added on a `StepAssembler` with its `withWrapper` function, it is configured using the resilience4j `TimeLimiterConfig` class:

```java
var config = TimeLimiterConfig.custom()
    .cancelRunningFuture(true)
    .timeoutDuration(Duration.of(500, MILLISECONDS))
    .build()
;

var pipeline = Pipeline.of("my-pipeline")
    .registerStep(builder -> builder
        .step(new MyStep())
        .withWrapper(new TimeLimiterWrapper<>(config))
    )
    //.build()
;
```

## Java Modules

Each `data-pipeline` artifact is a named Java module, so that an application with a `module-info.java` can require the ones it uses.
If your application runs on the classpath there is nothing to set up, and you can skip this section.

| artifact                          | module                                 |
|-----------------------------------|----------------------------------------|
| `data-pipeline`                   | `tech.illuin.pipeline`                 |
| `data-pipeline-resilience4j`      | `tech.illuin.pipeline.resilience4j`    |
| `data-pipeline-admin`             | `tech.illuin.pipeline.admin`           |
| `data-pipeline-admin-spring-boot` | `tech.illuin.pipeline.admin.spring`    |
| `data-pipeline-admin-micronaut`   | `tech.illuin.pipeline.admin.micronaut` |
| `data-pipeline-admin-quarkus`     | `tech.illuin.pipeline.admin.quarkus`   |

Pipelines call [annotated components](/doc/steps.md) through reflection, which means the packages that contain them have to be opened to the `tech.illuin.pipeline` module:

```java
module my.app
{
    requires tech.illuin.pipeline;
    requires tech.illuin.pipeline.resilience4j;

    // Tokenizer, Matcher and MatchLogger live in there
    opens my.app.component to tech.illuin.pipeline;
}
```

If you forget one, running the pipeline will fail with an `IllegalAccessException` as its root cause, and its message names the package to open.

The same goes for the error handlers, conditions and evaluators you reference in an annotation, such as `@StepConfig(evaluator = MyResultEvaluator.class)`.
On the other hand, lambdas and components that directly implement `Step`, `Sink` or `Initializer` have no such requirement.

If a component describes itself to the [admin](/doc/admin.md) with its own `Description` type, open the package of that type to `tools.jackson.databind` too, otherwise the REST API can't return it.

> 💡 Quarkus applications run on the classpath, so `data-pipeline-admin-quarkus` only comes with a module name and has no descriptor of its own.
