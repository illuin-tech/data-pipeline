# Steps

`Step` functions are the place where most business logic happens. 
They are expected to have no side effect and only concern themselves of what their return value will be.

A `Step` is typically a class with a `public` method annotated with the `@StepConfig` annotation, and that method is expected to return a `Result` subtype.
Beside these properties, it can be pretty much anything you want.

In the `README` demonstration pipeline, we wrote the following:

```java
public class Tokenizer
{
    @StepConfig(id = "tokenizer")
    public TokenizedSentence tokenize(@Input String sentence)
    {
        return new TokenizedSentence(Stream.of(sentence.split("[^\\p{L}]+"))
            .map(String::toLowerCase)
            .toList()
        );
    }

    public record TokenizedSentence(
        List<String> tokens
    ) implements Result {}
}
```

This `Step` has an entrypoint, the `tokenize` method is annotated with the `@StepConfig`.
The `id` argument is optional, but if present it will be used in [tags](#componenttag), [metrics](/doc/integrations.md#micrometer), [logging](/doc/integrations.md#logback-loki), pretty much everywhere the step's identity is concerned.
The `@StepConfig` annotation accepts a few more optional parameters which we dive into in the ["Configuration" section](#configuration). 

It has an `@Input` argument that will be mapped to the pipeline's input.
You can add as many arguments as you need, check out available options in the ["Possible Inputs" section](#possible-inputs).

It returns a `TokenizedSentence` which type is an inner record, there is no single way to manage `Result` subtypes, but it's important to keep in mind that with `data-pipeline`'s [result data model](/doc/result_data_model.md) these types are used [for addressing](#by-type).
Here, the inner type is fine if it is closely tied to the `Step` logic, so it can make sense to simply declare the type alongside the `Step`.
In other circumstances, you might need a common result type being its own thing.
Together with a [`ResultEvaluator`](#result-evaluators) they can pull a lot of modeling weight.

A `Step` can return several results simultaneously by using the `MultiResult` wrapper.
Each `Result` in the wrapper will be indexed individually and considered as if they were produced by a sequence of steps.

Returning a collection of `Result` subtypes directly is also a possibility, in which case the `MultiResult` wrapper will be automatically created by `data-pipeline` and behave as if you returned one yourself.
Similarly, returning an `Optional` of result behaves as if you returned a collection of one (or empty).

So, this is valid:

```java
@StepConfig(id = "tokenizer")
public List<TokenizedSentence> tokenize(@Input String sentence) { /* ... */ }
```

And this is valid also:

```java
@StepConfig(id = "tokenizer")
public Optional<TokenizedSentence> tokenize(@Input String sentence) { /* ... */ }
```

Note however that `MultiResult` outputs are considered as a single entity by any registered `ResultEvaluator`, this is so you can implement your own logic for resolving the `StepStrategy` from the result collection.
For the same reason, if an `Interruption` is returned as part of a `MultiResult` it won't be picked up by `X_ON_INTERRUPT` default evaluator implementations. 

## Configuration

`Step` functions can be supplied to a pipeline builder "as-is", meaning you simply `registerStep` the step instance itself:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(new Tokenizer())
    /* ...and others */
    .build()
;
```

This is fine for simple setups and already gets you some of the `data-pipeline` feature-set (component architecture, various integrations, pipeline-level default behaviours, etc.).
But at some point you will want finer-grained configuration at the component level, and this is where the `StepAssembler` steps in.

The `StepAssembler` accepts a `Step` (the one you would be providing directly to the pipeline) and offers you a way to plug in as many modifiers as you need:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(builder -> builder
        .step(new Tokenizer())
        .withId("special-tokenizer")
        .withWrapper(new RetryWrapper<>(RetryConfig.custom().maxAttempts(3).build()))
        .withErrorHandler(mySpecialErrorHandler)
    )
    /* ...and others */
    .build()
;
```

In the snippet above, we added a [retry](/doc/integrations.md#retry) and an [error handler](/doc/modifiers_and_hooks.md#error-handlers) on the tokenizer.
This is the kind of thing you could be doing if your step has to interact with an unreliable database or external API, for instance.

As we will show in the following sections, some of these options can be set through the `@StepConfig` annotation. It should be noted that the `StepAssembler` options have precedence over the `@StepConfig`, so the latter is a good place to put your step defaults for instance.

## Function Modifiers

The `StepAssembler` accepts a variety of [function modifiers](/doc/modifiers_and_hooks.md) which will alter how the `Step` is executed, or how its output (whether on the successful or error path) is handled. 
All of these are optional, but can be very useful in implementing more sophisticated patterns.

### Conditions

The `StepCondition` is a predicate which role is to determine whether the `Step` will be executed based on two types of information:
* the `Context`, most likely for its metadata (see [the relevant documentation](/doc/pipelines.md#context)) 
* the `Indexable` being considered for execution: the result that a step with an [`@Each` argument](#each) is about to run over (see [Conditions and strategies](#conditions-and-strategies) for more on that), or the run's `PipelineTag` for any other step

In the example below, we leverage the generic `MetadataCondition` implementation for performing a check on the `"tokenizer"` key:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(builder -> builder
        .step(new Tokenizer())
        .withCondition(new MetadataCondition("tokenizer", BASIC))
    )
    .registerStep(builder -> builder
        .step(new SuperDuperTokenizer())
        .withCondition(new MetadataCondition("tokenizer", SUPER_DUPER))
    )
    /* ...and others */
    .build()
;

pipeline.run("This is a sentence.", ctx -> ctx.set("tokenizer", BASIC)); // this would match step 1
pipeline.run("This is a sentence.", ctx -> ctx.set("tokenizer", SUPER_DUPER)); // this would match step 2
```

A condition can also be applied via the `@StepConfig` annotation if the `StepCondition` has a default constructor:

```java
@StepConfig(condition = MyCondition.class)
public MyResult doStuff() { /**/ }
```

### Error Handlers

The `StepErrorHandler` is a wrapper which role is to act on exceptions thrown by the `Step` it is applied to.
There are two ways `StepErrorHandler` are typically used:
* as exception wrappers: their contract gives access to the original `Step` exception, you can wrap the exception in order to standardize their signature, or introduce an exception type that can encapsulate metadata
* as error recovery procedures: handlers can return a `Result`, this can be leveraged for running fallback code or convert an exception into an "error result", for instance if you want non-blocking errors  

💡 Error handlers also have a [dedicated documentation section](/doc/modifiers_and_hooks.md#error-handlers).

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(builder -> builder
        .step(new Tokenizer())
        .withErrorHandler((ex, in, results, ctx) -> new ErrorResult("This didn't go as planned: " + ex.getMessage(), ex))
    )
    /* If we register other steps after the above, they will get executed */
    .build()
;
```

We could imagine gathering all triggered errors for instance, within a `Sink`:

```java
public class ErrorGatherer
{
    @SinkConfig
    public void gatherErrors(@Current Stream<ErrorResult> errors)
    {
        errors.forEach(error -> System.out.println(error.message()));
    }
}
```

An error handler can be applied via the `@StepConfig` annotation if the `StepErrorHandler` has a default constructor:

```java
@StepConfig(errorHandler = MyErrorHandler.class)
public MyResult doStuff() { /**/ }
```

### Result Evaluators

A `ResultEvaluator` is a function that takes the step's return value as input, and can then inform the `Pipeline` about what to do next through a `StepStrategy`.

At the time of this writing a `StepStrategy` can be one of the following ; with `CONTINUE` being the default success strategy, and `EXIT` being the default exception strategy. 

| strategy                    | register result | retain item   | run remaining steps | run pinned steps | run sinks |
|-----------------------------|-----------------|---------------|---------------------|------------------|-----------|
| `CONTINUE`                  | yes             | yes           | yes                 | yes              | yes       |
| `SKIP`                      | no              | yes           | yes                 | yes              | yes       |
| `DISCARD_AND_CONTINUE`      | yes             | no            | yes                 | yes              | yes       |
| `STOP`                      | yes             | -             | no                  | yes              | yes       |
| `ABORT`                     | yes             | -             | no                  | no               | yes       |
| `EXIT` (or exception throw) | yes             | -             | no                  | no               | no        |

For a step with an [`@Each` argument](#each), the item is the result it is running over: if it isn't retained, later steps leave it out, while sinks still have it.
For any other step the item is the run as a whole, so `DISCARD_AND_CONTINUE` leaves nothing for the remaining steps and amounts to a `STOP`.

For instance, if we want a `ResultEvaluator` that will stop the pipeline as soon as a specific `Result` is found:

```java
public class MyResultEvaluator implements ResultEvaluator
{
    @Override
    public StepStrategy evaluate(Result result, Indexable object, Object input, Context ctx)
    {
        if (result instanceof MyStopConditionResult)
            return StepStrategy.STOP;
        return StepStrategy.CONTINUE;
    }
}
```

From there, we would likely apply it as the default evaluator on the whole pipeline:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .setDefaultEvaluator(new MyResultEvaluator())
    /* ...and others */
    .build()
;
```

...or on a single `Step`:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(builder -> builder
        .step(new Tokenizer())
        .withEvaluation(new MyResultEvaluator())
    )
    /* ...and others */
    .build()
;
```

A result evaluator can be applied via the `@StepConfig` annotation if the `ResultEvaluator` has a default constructor:

```java
@StepConfig(evaluator = MyResultEvaluator.class)
public MyResult doStuff() { /**/ }
```

### Wrappers

A `StepWrapper` is a function that takes a `Step` as input and returns a `Step` as output.
The main use for wrappers is to apply generic policies on your business logic, one such example is resilience patterns such as a [retry](/doc/integrations.md#retry) or [circuit-breaker](/doc/integrations.md#circuitbreaker).

> 💡 Wrappers also have a [dedicated documentation section](/doc/modifiers_and_hooks.md#wrappers).

A simple wrapper implementation can look like this:

```java
public static class MyWrapper<I> implements StepWrapper<I>
{
    @Override
    public Step<I> wrap(Step<I> step)
    {
        return (obj, in, res, ctx) -> {
            // do stuff
            return step.execute(obj, in, res, ctx);
        };
    }
}
```

Then, the wrapper can be applied as follows:

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(builder -> builder
        .step(new Tokenizer())
        .withWrapper(new MyWrapper<>())
    )
    /* ...and others */
    .build()
;
```

## Possible Inputs

`Step` functions accept a variety of inputs, which can be combined as needed.
Some will be mapped by type directly as they are related to `Pipeline` internals (e.g. `Results` or `Context`), others will need additional semantics via annotations.

### `@Input`

When an argument is annotated with `@Input`, the pipeline will attempt to map it to its own input:

```java
@StepConfig
public MyResult doStuff(@Input SomeType in) { /**/ }
```

If the requested input type do not match with the pipeline's input type, an `IllegalArgumentException` will be thrown at execution time.

### `@Current`

When an argument is annotated with `@Current`, the pipeline will attempt to map it to a ["current result"](/doc/result_data_model.md#result-container) in the `ResultContainer`.

#### By type

If the argument annotated is a `Result` subtype, the pipeline will attempt to recover the latest "current result" from the `ResultContainer` matching the specified type.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "current result" can be found for that type, the step will be skipped and the pipeline will go on without it.
With `@Current(required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

```java
@StepConfig
public MyResult doStuff(@Current SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@StepConfig
public MyResult doStuff(@Current Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that result type */
@StepConfig
public MyResult doStuff(@Current Stream<SomeResult> results) { /**/ }
```

#### By name

If the argument annotated has a specified name, the pipeline will attempt to recover the latest "current result" from the `ResultContainer` matching the specified name.
This can be most helpful in cases where you want to standardize `Result` types and reuse a single type for different semantics. 

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "current result" can be found for that name, the step will be skipped and the pipeline will go on without it.
With `@Current(name = "my_name", required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

If a "current result" can be found for that name, but the match has a type mismatch, an `IllegalArgumentException` will be thrown at execution time.

```java
@StepConfig
public MyResult doStuff(@Current(name = "my_name") SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@StepConfig
public MyResult doStuff(@Current(name = "my_name") Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that name */
@StepConfig
public MyResult doStuff(@Current(name = "my_name") Stream<SomeResult> results) { /**/ }
```

### `@Latest`

When an argument is annotated with `@Latest`, the pipeline will attempt to map it to a ["latest result"](/doc/result_data_model.md#result-container) in the `ResultContainer`.

#### By type

If the argument annotated is a `Result` subtype, the pipeline will attempt to recover the latest "latest result" from the `ResultContainer` matching the specified type.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "latest result" can be found for that type, the step will be skipped and the pipeline will go on without it.
With `@Latest(required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

```java
@StepConfig
public MyResult doStuff(@Latest SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@StepConfig
public MyResult doStuff(@Latest Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that name */
@StepConfig
public MyResult doStuff(@Latest Stream<SomeResult> results) { /**/ }
```

#### By name

If the argument annotated has a specified name, the pipeline will attempt to recover the latest "current result" from the `ResultContainer` matching the specified name.
This can be most helpful in cases where you want to standardize `Result` types and reuse a single type for different semantics.

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

If no "latest result" can be found for that name, the step will be skipped and the pipeline will go on without it.
With `@Latest(name = "my_name", required = true)`, a `NoSuchElementException` will be thrown at execution time instead.

If a "latest result" can be found for that name, but the match has a type mismatch, an `IllegalArgumentException` will be thrown at execution time.

```java
@StepConfig
public MyResult doStuff(@Latest(name = "my_name") SomeResult result) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@StepConfig
public MyResult doStuff(@Latest(name = "my_name") Optional<SomeResult> result) { /**/ }

/* The argument can be a `Stream`, in will contain all matches for that name */
@StepConfig
public MyResult doStuff(@Latest(name = "my_name") Stream<SomeResult> results) { /**/ }
```

### `@Each`

When an argument is annotated with `@Each`, the pipeline will run the step once for each result of that type, 💡 more information in the ["Running over Results" section](#running-over-results).

If the annotation is put on a non-Result argument type, the pipeline will throw an `IllegalStateException` at build time.

```java
@StepConfig
public MyResult doStuff(@Each SomeResult result) { /**/ }

/* By default the step runs over each "current result", it can also be each "latest result" */
@StepConfig
public MyResult doStuff(@Each @Latest SomeResult result) { /**/ }

/* Either scope can come with a name */
@StepConfig
public MyResult doStuff(@Each @Current(name = "my_name") SomeResult result) { /**/ }

/* The step can run over several results at the same time, if the pipeline allows it */
@StepConfig
public MyResult doStuff(@Each(parallel = true) SomeResult result) { /**/ }
```

### `Results` and `ResultView`

The `Results` and `ResultView` arguments give you access to the whole `ResultContainer`, 💡 more information on their respective feature sets in the ["Result Data Model" section](/doc/result_data_model.md#result-container).

They are mapped by type so no specific annotation is required:

```java
@StepConfig
public MyResult doStuff(Results results)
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
@StepConfig(id = "my-step")
public MyResult doStuff(PipelineTag tag)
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
@StepConfig(id = "my-step")
public MyResult doStuff(ComponentTag tag)
{
    /*
     * The following would print something along the lines of:
     * ComponentTag[uid=2zongm8nvgu7jrlc5tl0tbgcexk, pipelineTag=PipelineTag[uid=2zongloalw6vwnbrs7joqgf0cxh, pipeline=my-pipeline, author=anonymous], id=my-step, family=STEP]
     */
    System.out.println(tag);
}
```

### `Context`

The `Context` can be mapped by type, and gives you access to the pipeline's context:

```java
@StepConfig
public MyResult doStuff(Context context)
{
    //context.get("my_metadata_key", SomeType.class).orElseThrow();
}
```

💡 More info on the context [in the pipeline's section](/doc/pipelines.md#context).

Single entries in the context can be passed via the `@Context` annotation:

```java
@StepConfig
public MyResult doStuff(@Context("some_entry") String someEntry) { /**/ }

/* The argument can be an `Optional`, it will be empty if no match can be found */
@StepConfig
public MyResult doStuff(@Context("some_entry") Optional<String> someEntry) { /**/ }
```

### `UIDGenerator`

You can access the `UIDGenerator` [currently in use by the pipeline](/doc/modifiers_and_hooks.md#uid-generators) by requesting it as an argument:

```java
@StepConfig
public MyResult doStuff(UIDGenerator generator)
{
    //generator.generate();
}
```

This can be useful if you want to harmonize the generation of UIDs between `data-pipeline` managed data and more business-centric data.

Typically, if data-lineage is a concern, you might want to persist the [`PipelineTag`](#pipelinetag) or [`ComponentTag`](#componenttag) in some data store.
It may then be relevant to use the same UID generation strategy for other data models, as these UIDs can have properties such as being [time-stamped](https://github.com/twitter-archive/snowflake/tree/snowflake-2010) or [lexicographically sortable](https://github.com/ulid/spec).

## Running over Results

Some pipelines work on several things at once, such as the documents that match a query, or the products of an order.
We can have a first step return all of them, and use the `@Each` annotation for the next ones to run once per document:

```java
public class Librarian
{
    @StepConfig(id = "librarian")
    public List<Document> find(@Input Query query) { /**/ }
}

public class Translator
{
    @StepConfig(id = "translator")
    public Translation translate(@Each Document document) { /**/ }
}

public class Reviewer
{
    /* This is the translation of that document, not the one of another */
    @StepConfig(id = "reviewer")
    public Review review(@Each Document document, @Current Translation translation) { /**/ }
}
```

Each document has a run of its own: if we put a [retry](/doc/integrations.md#retry) on the `Translator` and a translation fails, it is the only one to be attempted again.

💡 Sinks can [do the same](/doc/sinks.md#running-over-results).

### What a step runs over

The step goes through the results that a `Stream` argument would have when it starts, in the order they were registered:
* `@Each Document` is about the "current results", whichever step, error handler or nested pipeline returned them
* `@Each @Latest Document` also covers the ones of [previous pipelines](/doc/result_data_model.md#pipeline-inheritance-and-result-continuity)
* `@Each @Current(name = "draft") Document` leaves out those that go by another name

When a document has [several versions](/doc/result_data_model.md#versions-of-a-result), only the most recent one counts.

If there isn't any document, the step doesn't run.
That's fine for a query that doesn't match anything, but it could also hide a step that is missing, so `@Each` expects a step registered before to be able to return a `Document`.
If there is none, the pipeline will throw an `IllegalStateException` at build time.
`@Each @Latest` is exempt from this check, as its results may come from a previous pipeline.

> 🚨 A step can only have a single `@Each` argument.
> If you need to work on combinations, have a step return them as results of their own: `@Each DocumentPair pair`.

### What a step has access to

During a run over a document, the other arguments of the step can be resolved to:
* what was returned for that document
* what was returned by steps that don't have an `@Each` argument, as it is for everyone

The other documents are left out, and so is what was returned for them.
If you want to compare documents with one another, go without `@Each` and ask for a `@Current Stream<Document>` instead.

What a step returns for a document can have steps running over it in turn, for instance if we cut our documents into pages:

```java
public class PageSplitter
{
    @StepConfig(id = "page-splitter")
    public List<Page> split(@Each Document document) { /**/ }
}

public class PageIndexer
{
    /* This is the document the page comes from */
    @StepConfig(id = "page-indexer")
    public IndexedPage index(@Each Page page, @Current Document document) { /**/ }
}
```

There is one thing that crosses these boundaries: a [new version](/doc/result_data_model.md#versions-of-a-result) replaces the previous one for everyone.
If the runs over each document take a `Summary` and return a more complete one with the same `uid`, each of them carries on from where the previous one left off.

### Conditions and strategies

[Conditions](#conditions) and [result evaluators](#result-evaluators) are evaluated for each document.
Their `Indexable` argument is the document itself if it implements that interface, or else its `ResultDescriptor`.

`DISCARD_AND_CONTINUE` only discards the document at hand, along with what was returned for it: with the steps above, its pages wouldn't be indexed, but the ones of other documents would.
The strategies that stop the pipeline do so for all documents.

> 💡 A `Result` has a `name()`, which is also a tag of the [`pipeline.step.result.total` metric](/doc/integrations.md#metrics).
> With a `record Document(String name)`, this name would be the one of each document, so you may prefer a `title`.

### Several results at the same time

A step runs over one document after the other.
This can take a while if each run spends its time waiting, like our `Translator` which calls a remote service, so we can let its runs overlap:

```java
public class Translator
{
    @StepConfig(id = "translator")
    public Translation translate(@Each(parallel = true) Document document) { /**/ }
}
```

...and tell the pipeline how far it can go, which is one document at a time by default:

```java
Pipeline<Query> pipeline = Pipeline.<Query>of("library")
    .registerStep(new Librarian())
    .registerStep(new Translator())
    .registerStep(new Reviewer())
    .setMaxParallelism(8)
    .build()
;
```

Here, up to 8 documents are translated at the same time.
Steps still come one after the other: the `Reviewer` starts once all documents are translated, and as it isn't marked as parallel, it goes through them one by one.

If the translation service can't take as many calls as the rest, the step can have a lower limit of its own with `@Each(parallel = true, maxParallelism = 2)`.
Both settings are also available on the `StepAssembler`, which has precedence over the annotation, and is the place for a limit that comes from your configuration:

```java
Pipeline<Query> pipeline = Pipeline.<Query>of("library")
    .registerStep(builder -> builder
        .step(new Translator())
        .setParallel(true)
        .setMaxParallelism(maxTranslations)
    )
    /* ...and others */
    .setMaxParallelism(8)
    .build()
;
```

> 💡 These limits are about a single run of the pipeline: if there are 10 runs at once, the service can get 10 times as many calls.
> To limit all of them together, have a pool of threads as the [executor of the pipeline](/doc/pipelines.md#executor): the runs share it, each one only has its own thread next to it.

Before marking a step as parallel, there are a few things to check:
* it is thread-safe, as all runs share the same instance, and so are its [modifiers](#function-modifiers)
* it doesn't rely on something that is bound to the calling thread, such as a transaction, as most runs are on other threads
* its runs don't depend on one another, as what they return is only registered once they are all over

The last one is about [new versions](/doc/result_data_model.md#versions-of-a-result) of a result that runs have in common.
Take the `Summary` [mentioned above](#what-a-step-has-access-to): in a parallel step, each run completes the one from before the step rather than carrying on from where another one left off, and the last version only has the last document.

If a run fails, or if its strategy stops the step, the outcome is the same as if documents were taken one by one: what was returned for the ones that come before is there, what comes after isn't.
The runs that had already started over the next documents are waited for, but what they return is left out.

## Results

All step functions' `Result` are tracked by the pipeline, and can be used by subsequent steps, sinks, or returned as part of [the final `Output`](/doc/pipelines.md#output).

The `Result` interface is a very simple contract with a single `name()` method, which has a default implementation simply returning the class name.
The value returned by `name()` can be used for addressing results within the `ResultContainer`, 💡 more information on that [in the dedicated section](/doc/result_data_model.md).
