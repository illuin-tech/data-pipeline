# Pipelines

The core idea of pipelines is that they should act as a stateless pipe which behaviour is almost entirely determined through composition.
They accept an external input, each `Step` may produce a `Result`, and either it ends in one or several `Sink` or the caller can recover the pipeline's `Output`, which aggregates all produced step results.

The pipeline's input is considered immutable and the only expected state manipulations are the `Step` outputs.

## Configuration

A `Pipeline` is expected to be built through pipeline builders, which are created through the `Pipeline.of` family of methods.

First, we get a builder from one of the `of` methods:

```java
// A call to Pipeline.of(String) with type hinting is the most common scenario
// The type corresponds to the expected input type, the String argument is the pipeline name that will be tracked in tags, metering and logs  
var builder = Pipeline.<String>of("my-pipeline");
```

From there, we could make a basic pipeline out of lambdas, we register all the components needed:

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    .registerStep((in, results, ctx) -> new MyResult("Let's do this: " + in))
    .registerStep((in, results, ctx) -> new MyResult("On second thought, maybe not"))
    .registerSink((output, ctx) -> output.results().stream(MyResult.class).forEach(System.out::println))
    .build()
;
```

The pipeline builder is the place where you can specify which component to use:
* zero or more `Step` functions (more details [in the Steps section](/doc/steps.md))
* zero or more `Sink` functions (more details [in the Sinks section](/doc/sinks.md))

...but also global behaviours (as in, scoped to the pipeline as a whole, either) such as:
* the pipeline's identifier
* the [UID generation strategy](/doc/modifiers_and_hooks.md#uid-generators)
* the [author resolver](/doc/modifiers_and_hooks.md#author-resolvers)
* the [tag resolver](/doc/modifiers_and_hooks.md#tag-resolvers)
* the [executor](#executor), for what doesn't run on the calling thread
* the maximum parallelism of steps and sinks that run over [several results at the same time](/doc/steps.md#several-results-at-the-same-time)
* the `MeterRegistry` to be used for the [micrometer integration](/doc/integrations.md#micrometer) (and by extension, [prometheus](/doc/integrations.md#prometheus))
* the default [`ResultEvaluator` strategy](/doc/steps.md#result-evaluators)
* the default [`StepErrorHandler` strategy](/doc/steps.md#error-handlers)
* the default [`SinkErrorHandler` strategy](/doc/sinks.md#error-handlers)
* the `OutputFactory` to be used [for producing the pipeline's `Output`](#output)
* zero or more `OnCloseHandler` functions (see ["Shutting down"](#shutting-down))
* the pipeline close timeout duration (see ["Shutting down"](#shutting-down))

## Execution

From the outside, pipelines can accept a single `input` and produce a structured `Output` object aggregating `Step` results and other metadata. 

From the inside, pipeline executions are organized in sequentially executed phases, there are two phases:
* the `Step Phase` documented in the [steps section](/doc/steps.md)
* the `Sink Phase` documented in the [sinks sections](/doc/sinks.md)

```mermaid
flowchart LR

INPUT((input))
OUTPUT((output))

subgraph PIPELINE[Pipeline]
    direction LR

    STEP_PHASE[Step Phase]:::step
    SINK_PHASE[Sink Phase]:::sink
end

INPUT --> PIPELINE --> OUTPUT
STEP_PHASE --> SINK_PHASE

classDef optional stroke-dasharray: 6 6;
classDef step stroke:#0f0;
classDef sink stroke:#f00;
```

> 💡Phases share common properties through their `PipelinePhase` contract:
> * when they exit, they are expected to return a `PipelineStrategy` (`CONTINUE` or `EXIT`) which is used by the pipeline to determine whether to go onto the next phase or not
> * upon [closing down a `Pipeline`](#shutting-down), it will call on all its phases' `close()` methods, allowing them to wait for what they have started, such as asynchronous sinks

> 🔮 Although the current setup of phases is currently hardwired, `CompositePipeline` are structured in such a way that custom `PipelinePhase` are perfectly possible, this could come in a future update.

### Input

The input is the pipeline's main inbound interface with the outside world, they can be any Java type of your choosing.

From a design standpoint, inputs are considered immutable. While there is nothing to prevent you from altering the input as you go, the idiomatic way to design pipelines is to consider the input as immutable and use step function `Result` as a mean for producing information.  

```java
pipeline.run("some string");
```

Calling a `Pipeline` without input is equivalent to a `null` input, which is a perfectly valid pattern when only working with successions of `Step` and their results.  

```java
pipeline.run();
```

Quite often, the input only tells what the pipeline has to work on, such as an order number instead of the order itself.
In that case we can have the first step load the actual thing, which the next ones get like any other result:

```java
public class OrderLoader
{
    private final OrderRepository orders;

    public OrderLoader(OrderRepository orders)
    {
        this.orders = orders;
    }

    @StepConfig(id = "order-loader")
    public Order load(@Input String orderNumber)
    {
        return this.orders.find(orderNumber).orElseThrow();
    }
}

public class StockChecker
{
    @StepConfig(id = "stock-checker")
    public StockLevel check(@Current Order order) { /**/ }
}
```

If there are several of them, like all the orders of a customer, the loader can return a list and the next steps [run once for each order](/doc/steps.md#running-over-results).

> 💡 If the loader fails, so does the run, unless the pipeline has a default [error handler](/doc/steps.md#error-handlers) that turns exceptions into results.
> In that case the run goes on, and the steps that ask for the order are skipped.
> If you'd rather have it fail, give the loader a handler of its own: `withErrorHandler(StepErrorHandler.RETHROW_ALL)`.

### Context

The Pipeline `Context` is a structure for holding:
* custom metadata that can influence the pipeline's behaviour (header data from a kafka payload, feature flags, etc.)
* an optional reference to a previous pipeline run's `Output`, enabling [pipeline inheritance](/doc/result_data_model.md#pipeline-inheritance-and-result-continuity)  

By default, the pipeline will create an empty `Context` instance that you can enrich with your metadata upon calling on the pipeline:

```java
pipeline.run("some string", ctx -> ctx.set("my_key", "abcde"));
```

...and then, in a step function, you can ask for the `Context` to be passed as an argument:

```java
@StepConfig
public MyResult doStuff(Context ctx)
{
    // Context getters return optionals, here myValue should contain "abcde"
    Optional<String> myValue = ctx.get("my_key", String.class);
}
```

Inheriting from a previous pipeline is done by initializing the `Context` with the previous pipeline's output.
Pipeline inheritance is covered in more details in the ["Result Data Model documentation"](/doc/result_data_model.md#pipeline-inheritance-and-result-continuity)

```java
//Output output;
pipeline.run("some string", new SimpleContext(output));
```

`Context` is an interface, and you can create alternate implementations if needed.
Asynchronous sinks, as well as parallel steps and sinks, can access it from several threads at the same time, so yours should support it if you use them.
If you do that, you can instantiate your context and pass it directly as an argument:

```java
pipeline.run("some string", new MySpecialContext().set("my_key", "abcde"));
```

### Output

The `Output` is the final byproduct of a `Pipeline`, most use-cases for `data-pipeline` do not involve using the output at all, most typically the pipeline would simply end in one or several sinks, but if you need to use a pipeline as a function, this is how.  

The `Output` object aggregates:
* all produced step results 
* the context that was produced for the run

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    .registerStep((in, results, ctx) -> new MyResult("Let's do this: " + in))
    .registerStep((in, results, ctx) -> new MyResult("On second thought, maybe not"))
    .build()
;

var out = pipeline.run("my input");

// Results getters return optionals
// the result below should contain the string "On second thought, maybe not"
Optional<MyResult> result = out.results().latest(MyResult.class);

// result at results.get(0) below should contain the string "Let's do this: my input"
// result at results.get(1) below should be the same as above
List<MyResult> results = out.results().stream(MyResult.class).toList();
```

The actual implementation of `Output` can be customized by changing the pipeline's `OutputFactory`.

A custom factory looks something like this:

```java
public class MyFactory<I> implements OutputFactory<I>
{
    @Override
    public Output create(PipelineTag tag, I input, Context context)
    {
        return new MyCustomOutput(tag, context);
    }
}
```

Then, on the pipeline builder:

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    //register steps, etc.
    .setOutputFactory(myFactory)
    .build()
;
```

### Executor

A pipeline runs on the thread that calls it, and its components run there one after the other.
There are two exceptions, which run on the executor of the pipeline:
* [asynchronous sinks](/doc/sinks.md#parallel-asynchronous-sinks)
* steps and sinks that run over [several results at the same time](/doc/steps.md#several-results-at-the-same-time), which also use the calling thread

By default this executor starts a [virtual thread](https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html) for each task, so none of them has to wait for its turn.
That's a good fit for what is mostly remote calls, but if you need a limit for all the runs of a pipeline together, you can have a pool of threads instead:

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    //register steps, etc.
    .setExecutorProvider(() -> Executors.newFixedThreadPool(8))
    .build()
;
```

This executor belongs to the pipeline, which only asks for it if there is something to run on it, and closes it [when shutting down](#shutting-down).
If you already have one that the rest of your application uses as well, give it to `setExecutor` and the pipeline will leave it open:

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    //register steps, etc.
    .setExecutor(applicationExecutor)
    .build()
;
```

> 💡 Before Java 24, a virtual thread that waits inside a `synchronized` block holds on to one of the few threads that they all share.
> If a library you rely on does that, a pool of threads is a better choice.

## Shutting Down

Pipelines may leverage resources that need to be properly cleaned-up when the `Pipeline` is no longer in use.
They implement `AutoCloseable` and as such can be used in `try-with` patterns or their `close()` method manually called.

When closing a `Pipeline`, it will internally delegate to its phase implementations, which close down as well.
For instance, the sink phase waits for the [asynchronous sinks](/doc/sinks.md#parallel-asynchronous-sinks) that are still running.
It then closes its [executor](#executor), unless it was given with `setExecutor`: others may still be using that one, so closing it is up to you.

You can configure the close timeout period from the pipeline builder:

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    //register steps, etc.
    .setCloseTimeout(15) //in seconds
    .build()
;
```

Past that delay, the pipeline doesn't wait for its asynchronous sinks any longer.
They may still go on in the background, but on virtual threads, which is the default, they stop there if the program ends.

If you need to perform custom cleanup logic, you can register one or more `OnCloseHandler`, they are ran in the same order they were registered, just before closing down `PipelinePhase` instances:

```java
var pipeline = Pipeline.<String>of("my-pipeline")
    //register steps, etc.
    .registerOnCloseHandler(() -> System.out.println("We're closing"))
    .registerOnCloseHandler(someExternalService::close)
    .build()
;
```
