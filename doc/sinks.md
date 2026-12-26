# Sinks

`Sink` functions are the place where your pipeline interfaces with the outside world.
They are expected to use parts (or all) of the step results and impact external services: database, message queues, APIs, etc.

A `Sink` is implemented as a class with a `public` method annotated with the `@SinkConfig` annotation, that method is expected to have a `void` return type.
Beside these properties, it can be pretty much anything you want.

A typical example of a `Sink` could look like this:

```java
public class MessagePublisher
{
    private final String topic;
    private final Producer<String, SomeRecordData> producer;
    
    public MessagePublisher(String topic, Producer<String, SomeRecordData> producer)
    {
        this.topic = topic;
        this.producer = producer;
    }

    @SinkConfig(id = "message-publisher")
    public void produce(@Current SomeResult result)
    {
        var record = new ProducerRecord<>(this.topic, map(result));
        this.producer.produce(record);
    }
    
    private static SomeRecordData map(SomeResult result)
    {
        return SomeRecordData.newBuilder()
            //.setSomeValue(result.getSomeValue())
            .build()
        ;
    }
}
```

## Configuration

Much the same way as steps, `Sink` functions can be supplied to a pipeline builder "as-is", meaning you simply `registerSink` over the sink instance itself:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(new Tokenizer())
    /* ...and others */
    .build()
;
```

For finer-grained configuration, the `SinkAssembler` accepts a `Sink` (the one you would be providing directly to the pipeline) and offers you a way to plug in as many modifiers as you need:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerSink(builder -> builder
        .sink(new MessagePublisher(topicName, producer))
        .withId("special-publisher")
        .withWrapper(new RetryWrapper<>(RetryConfig.custom().maxAttempts(3).build()))
        .withErrorHandler(mySpecialErrorHandler)
    )
    /* ...and others */
    .build()
;
```

In the snippet above, we added a [retry](/doc/integrations.md#retry) and an [error handler](/doc/modifiers_and_hooks.md#error-handlers) on the publisher.
This is the kind of thing you could be doing if your sink has to interact with an unreliable database or external API, for instance.

As we will show in the following sections, some of these options can be set through the `@SinkConfig` annotation. It should be noted that the `SinkAssembler` options have precedence over the `@SinkConfig`, so the latter is a good place to put your step defaults for instance.

### Parallel Asynchronous Sinks

By default `Sink` functions are executed serially and synchronously with the `Pipeline`, the order in which they are executed is the order in which they were registered (same as steps).

But, for some situations (e.g. long blocking calls) it can be handy to offload the `Sink` execution in order to increase the pipeline throughput.
This makes it possible to run part (or all) of the sinks in a parallel asynchronous fashion.

The `Pipeline` sink phase will segregate synchronous and asynchronous sinks based on the `async` property, which can be set either via the `@SinkConfig` annotation:

```java
@SinkConfig(id = "message-publisher", async = true)
public void produce(@Current SomeResult result) { /**/ }
```

...or via the `SinkAssembler`:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerSink(builder -> builder
        .sink(new MessagePublisher(topicName, producer))
        .setAsync(true)
    )
    /* ...and others */
    .build()
;
```

Asynchronous sinks run on the [executor of the pipeline](/doc/pipelines.md#executor), where each of them has a virtual thread by default.
This also means that nothing limits how many of them run at the same time: if what is at the other end can only take so much, you can have the pipeline use a pool of threads instead.

💡 This is about sinks that run alongside one another. For a single sink that works on several results at once, see ["Several results at the same time"](#several-results-at-the-same-time).

## Function Modifiers

The `SinkAssembler` accepts a variety of [function modifiers](/doc/modifiers_and_hooks.md) which will alter how the `Sink` is executed.
All of these are optional, but can be very useful in implementing more sophisticated patterns.

### Error Handlers

The `SinkErrorHandler` is a wrapper which role is to act on exceptions thrown by the `Sink` it is applied to.
These handlers are useful:
* as exception wrappers: their contract gives access to the original `Sink` exception, you can wrap the exception in order to standardize their signature, or introduce an exception type that can encapsulate metadata
* as error recovery procedures: they can be leveraged for running fallback code

💡 Error handlers also have a [dedicated documentation section](/doc/modifiers_and_hooks.md#error-handlers).

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerSink(builder -> builder
        .sink(new MessagePublisher(topicName, producer))
        .withErrorHandler((ex, out, ctx) -> logger.error("Error: {}", ex.getMessage()))
    )
    /* If we register other sinks after the above, they will get executed */
    .build()
;
```

An error handler can be applied via the `@SinkConfig` annotation if the `SinkErrorHandler` has a default constructor:

```java
@SinkConfig(errorHandler = MyErrorHandler.class)
public void doStuff() { /**/ }
```

### Wrappers

A `SinkWrapper` is a function that takes a `Sink` as input and returns a `Sink` as output.
The main use for wrappers is to apply generic policies on your business logic, one such example is resilience patterns such as a [retry](/doc/integrations.md#retry) or [circuit-breaker](/doc/integrations.md#circuitbreaker).

💡 Wrappers also have a [dedicated documentation section](/doc/modifiers_and_hooks.md#wrappers).

A simple wrapper implementation can look like this:

```java
public static class MyWrapper implements SinkWrapper
{
    @Override
    public Sink wrap(Sink sink)
    {
        return (out, ctx) -> {
            // do stuff
            sink.execute(out, ctx);
        };
    }
}
```

Then, the wrapper can be applied as follows:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerSink(builder -> builder
        .sink(new MessagePublisher(topicName, producer))
        .withWrapper(new MyWrapper<>())
    )
    /* ...and others */
    .build()
;
```

## Possible Inputs

`Sink` functions accept a variety of inputs, which can be combined as needed.
Some will be mapped by type directly as they are related to `Pipeline` internals (e.g. `Results` or `Context`), others will need additional semantics via annotations.

### `@Input`

When an argument is annotated with `@Input`, the pipeline will attempt to map it to its own input:

```java
@SinkConfig
public void doStuff(@Input SomeType in) { /**/ }
```

If the requested input type do not match with the pipeline's input type, an `IllegalArgumentException` will be thrown at execution time.

### `@Current`

When an argument is annotated with `@Current`, the pipeline will attempt to map it to a ["current result"](/doc/result_data_model.md#result-container) in the `ResultContainer`.

#### By type

If the argument annotated is a `Result` subtype, the pipeline will attempt to recover the latest "current result" from the `ResultContainer` matching the specified type.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "current result" can be found for that type, the sink will be skipped and the pipeline will go on without it.
With `@Current(required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

```java
@SinkConfig
public void doStuff(@Current SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@SinkConfig
public void doStuff(@Current Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that result type */
@SinkConfig
public void doStuff(@Current Stream<SomeResult> results) { /**/ }
```

#### By name

If the argument annotated has a specified name, the pipeline will attempt to recover the latest "current result" from the `ResultContainer` matching the specified name.
This can be most helpful in cases where you want to standardize `Result` types and reuse a single type for different semantics.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "current result" can be found for that name, the sink will be skipped and the pipeline will go on without it.
With `@Current(name = "my_name", required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

If a "current result" can be found for that name, but the match has a type mismatch, an `IllegalArgumentException` will be thrown at execution time.

```java
@SinkConfig
public void doStuff(@Current(name = "my_name") SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@SinkConfig
public void doStuff(@Current(name = "my_name") Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that name */
@SinkConfig
public void doStuff(@Current(name = "my_name") Stream<SomeResult> results) { /**/ }
```

### `@Latest`

When an argument is annotated with `@Latest`, the pipeline will attempt to map it to a ["latest result"](/doc/result_data_model.md#result-container) in the `ResultContainer`.

#### By type

If the argument annotated is a `Result` subtype, the pipeline will attempt to recover the latest "latest result" from the `ResultContainer` matching the specified type.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "latest result" can be found for that type, the sink will be skipped and the pipeline will go on without it.
With `@Latest(required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

```java
@SinkConfig
public void doStuff(@Latest SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@SinkConfig
public void doStuff(@Latest Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that name */
@SinkConfig
public void doStuff(@Latest Stream<SomeResult> results) { /**/ }
```

#### By name

If the argument annotated has a specified name, the pipeline will attempt to recover the latest "current result" from the `ResultContainer` matching the specified name.
This can be most helpful in cases where you want to standardize `Result` types and reuse a single type for different semantics.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "latest result" can be found for that name, the sink will be skipped and the pipeline will go on without it.
With `@Latest(name = "my_name", required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

If a "latest result" can be found for that name, but the match has a type mismatch, an `IllegalArgumentException` will be thrown at execution time.

```java
@SinkConfig
public void doStuff(@Latest(name = "my_name") SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@SinkConfig
public void doStuff(@Latest(name = "my_name") Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that name */
@SinkConfig
public void doStuff(@Latest(name = "my_name") Stream<SomeResult> results) { /**/ }
```

### `@Each`

When an argument is annotated with `@Each`, the pipeline will run the sink once for each result of that type, 💡 more information in the ["Running over Results" section](#running-over-results).

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

```java
@SinkConfig
public void doStuff(@Each SomeResult result) { /**/ }

/* By default the sink runs over each "current result", it can also be each "latest result" */
@SinkConfig
public void doStuff(@Each @Latest SomeResult result) { /**/ }

/* Either scope can come with a name */
@SinkConfig
public void doStuff(@Each @Current(name = "my_name") SomeResult result) { /**/ }

/* The sink can run over several results at the same time, if the pipeline allows it */
@SinkConfig
public void doStuff(@Each(parallel = true) SomeResult result) { /**/ }
```

### `Results`

The `Results` argument gives you access to the whole `ResultContainer`, 💡 more information on its feature set in the ["Result Data Model" section](/doc/result_data_model.md#result-container).

It is mapped by type so no specific annotation is required:

```java
@SinkConfig
public void doStuff(Results results)
{
    //results.current(SomeResult.class).orElseThrow();
}
```

### `PipelineTag`

The `PipelineTag` can be passed as argument, they are mapped by type so no specific annotation is required.

Pipeline tags are generated at the very start of the pipeline and contain the following properties:
* a `uid` as generated [by the `UIDGenerator`](/doc/modifiers_and_hooks.md#uid-generators)
* a `pipeline` name as defined [by its configuration](/doc/pipelines.md#configuration)
* an `author` name as extracted [by the `AuthorResolver`](/doc/modifiers_and_hooks.md#author-resolvers)

```java
@SinkConfig(id = "my-sink")
public void doStuff(PipelineTag tag)
{
    /*
     * The following would print something along the lines of:
     * PipelineTag[uid=2zongloalw6vwnbrs7joqgf0cxh, pipeline=my-pipeline, author=anonymous]
     */
    System.out.println(tag);
}
```

### `ComponentTag`

The `ComponentTag` can be passed as argument, they are mapped by type so no specific annotation is required.

Component tags are generated at the start of each component run and contain the following properties:
* a `uid` as generated [by the `UIDGenerator`](/doc/modifiers_and_hooks.md#uid-generators)
* an `id` name as defined [by its configuration](#configuration)
* a `family` name depending on the type of component (`STEP` or `SINK`)
* a `pipelineTag` reference to [current pipeline's `PipelineTag`](#pipelinetag)

```java
@SinkConfig(id = "my-sink")
public void doStuff(ComponentTag tag)
{
    /*
     * The following would print something along the lines of:
     * ComponentTag[uid=2zongm8nvgu7jrlc5tl0tbgcexk, pipelineTag=PipelineTag[uid=2zongloalw6vwnbrs7joqgf0cxh, pipeline=my-pipeline, author=anonymous], id=my-sink, family=SINK]
     */
    System.out.println(tag);
}
```

### `Output`

The `Output` can be mapped by type, it gives you access to the pipeline run's output as it is right after all step functions are executed.

```java
@SinkConfig
public void doStuff(Output output)
{
    //output.tag()
    //output.results()
}
```

> 🚨 This is a bit of a catch-all argument, so definitely not a first-pick, but it can be relevant especially [when combined to a custom `OutputFactory`](/doc/pipelines.md#output) for certain use-cases.

### `Context`

The `Context` can be mapped by type, it gives you access to the pipeline's context:

```java
@SinkConfig
public void doStuff(Context context)
{
    //context.get("my_metadata_key", SomeType.class).orElseThrow();
}
```

💡 More info on the context [in the pipeline's section](/doc/pipelines.md#context).

Single entries in the context can be passed via the `@Context` annotation:

```java
@SinkConfig
public void doStuff(@Context("some_entry") String someEntry) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@SinkConfig
public void doStuff(@Context("some_entry") Optional<String> someEntry) { /**/ }
```

### `UIDGenerator`

You can access the `UIDGenerator` [currently in use by the pipeline](/doc/modifiers_and_hooks.md#uid-generators) by requesting it as an argument:

```java
@SinkConfig
public void doStuff(UIDGenerator generator)
{
    //generator.generate();
}
```

This can be useful if you want to harmonize the generation of UIDs between `data-pipeline` managed data and more business-centric data.

Typically, if data-lineage is a concern, you might want to persist the [`PipelineTag`](#pipelinetag) or [`ComponentTag`](#componenttag) in some data store.
It may then be relevant to use the same UID generation strategy for other data models, as these UIDs can have properties such as being [time-stamped](https://github.com/twitter-archive/snowflake/tree/snowflake-2010) or [lexicographically sortable](https://github.com/ulid/spec).

## Running over Results

A sink often does the same thing for several results, such as sending a notification about each document that was found.
We can use the `@Each` annotation for it to run once per document, [like a step would](/doc/steps.md#running-over-results):

```java
public class Notifier
{
    /* This is the translation of that document, not the one of another */
    @SinkConfig(id = "notifier")
    public void send(@Each Document document, @Current Translation translation) { /**/ }
}
```

Each document has a run of its own: if we put a [retry](/doc/integrations.md#retry) on the `Notifier` and a notification can't be sent, it is the only one to be attempted again.
With a `@Current Stream<Document>` argument, the sink would start over from the first document, and send some of the notifications twice.
That argument remains the one to go for if your sink needs all documents at once, for instance to write them as a single batch.

What a sink [runs over](/doc/steps.md#what-a-step-runs-over) and what its other arguments [have access to](/doc/steps.md#what-a-step-has-access-to) are the same as for a step, except for a few things:
* the documents that a step has [discarded](/doc/steps.md#result-evaluators) are part of it, as they are for any sink
* the step that returns the documents doesn't have to be registered before the sink, as all steps come first
* an [`Output`](#output) argument is about the whole run, so it has all documents

### When a run fails

The sink stops there and the pipeline fails, unless its [error handler](#error-handlers) takes care of it, in which case the sink goes on with the next document.
The failures of an [asynchronous sink](#parallel-asynchronous-sinks) never reach the pipeline, so it goes through all documents either way.

> 💡 An error handler isn't told which document it is about.
> If it needs to know, have the exception say so.

### Several results at the same time

The runs of a sink can overlap, if it is marked as parallel and if [the pipeline allows it](/doc/steps.md#several-results-at-the-same-time):

```java
public class Notifier
{
    @SinkConfig(id = "notifier")
    public void send(@Each(parallel = true) Document document) { /**/ }
}
```

```java
Pipeline<Query> pipeline = Pipeline.<Query>of("library")
    .registerStep(new Librarian())
    .registerSink(new Notifier())
    .setMaxParallelism(8)
    .build()
;
```

Here, up to 8 notifications are sent at the same time.
The settings are the ones of a step: a sink can have a lower limit with `maxParallelism`, and both are available on the `SinkAssembler`, which has precedence over the annotation.
So are the things to check beforehand: the sink and its [modifiers](#function-modifiers) have to be thread-safe, and can't rely on something that is bound to the calling thread, such as a transaction.

This is a separate matter from being [asynchronous](#parallel-asynchronous-sinks), which is about whether the pipeline waits for the sink:
* a parallel sink sends several notifications at the same time, and the pipeline returns once they are all sent
* an asynchronous sink sends them one after the other, and the pipeline returns without waiting for them
* a sink can be both, and send several notifications at the same time in the background

> 🚨 If a run fails, the ones that had already started over the next documents are waited for, and there is no taking back what they have sent.
