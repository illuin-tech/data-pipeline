# data-pipeline

[![Maven Build](https://github.com/illuin-tech/data-pipeline/actions/workflows/maven-build.yml/badge.svg?branch=master)](https://github.com/illuin/data-pipeline/actions/workflows/maven-build.yml)
[![Maven Central Version](https://img.shields.io/maven-central/v/tech.illuin/data-pipeline)](https://central.sonatype.com/artifact/tech.illuin/data-pipeline)
[![javadoc](https://javadoc.io/badge2/tech.illuin/data-pipeline/javadoc.svg)](https://javadoc.io/doc/tech.illuin/data-pipeline)
[![codecov](https://codecov.io/gh/illuin-tech/data-pipeline/graph/badge.svg?token=T141JE2VMY)](https://codecov.io/gh/illuin-tech/data-pipeline)
![GitHub](https://img.shields.io/github/license/illuin-tech/data-pipeline)

This library is a toolkit for describing data transformation pipelines by compositing simple reusable components.

A typical `data-pipeline` use-case can be:
* a system aggregating results from several external services: pipelines are modular, easily rearranged and each individual step can be padded with safety nets and error handling without affecting business logic
* a system performing iterative analysis on an input: the `data-pipeline` data model retains intermediate results from all steps, and each result is tagged with lineage metadata

On top of its core feature-set, complying to the `data-pipeline` model comes with rather nice benefits:
* out-of-the-box support for [micrometer](https://micrometer.io) based [metrics](doc/integrations.md#metrics) (success/failure rates, error tracking, etc.) and [tracing](doc/integrations.md#tracing)
* out-of-the-box support for [slf4j](https://www.slf4j.org) log markers (pipeline id, component id, etc.)
* easily pluggable [resilience4j](https://resilience4j.readme.io) based [resilience features](doc/integrations.md#resilience4j) (retries, time-limiter, etc.)

## I. Installation

The library requires Java 21+, in order to use it, add the following in your `pom.xml`:

```xml
<dependency>
    <groupId>tech.illuin</groupId>
    <artifactId>data-pipeline</artifactId>
    <version>0.33.2</version>
</dependency>
```

Additionally, some optional extension libraries can be added, at the time of this writing this includes:
* `data-pipeline-resilience4j` (for the [`resilience4j` integration](doc/integrations.md#resilience4j))
* `data-pipeline-admin` (for the [admin interface](doc/admin.md))
  * `data-pipeline-admin-micronaut` (for the [micronaut integration to the admin interface](doc/admin_micronaut.md))
  * `data-pipeline-admin-quarkus` (for the [quarkus integration to the admin interface](doc/admin_quarkus.md))
  * `data-pipeline-admin-spring-boot` (for the [springboot integration to the admin interface](doc/admin_spring_boot.md))

## II. Core Principles

The main goals behind its design were:
1. having a fairly straightforward API and overall design: pipelines are made from compositing user-defined functions executed in a linear fashion
2. leveraging this design to introduce useful features: data-model with lineage features, parallel execution, resilience features (retry, time-limiter, etc.), systematic performance metrics, error tracking, etc.

A simplified high-level view of a `data-pipeline` pipeline looks like the following diagram:
* the main phase is composed of `Step` functions, they return a `Result` and are expected to have no side effect (think of them as almost-pure functions)
* the end phase is composed of `Sink` functions, they return `void` and are expected to induce side effects (e.g. database persistence, message queue push, etc.)

```mermaid
flowchart LR

INPUT((input))
OUTPUT((output))

subgraph PIPELINE[Pipeline]
    direction LR

    subgraph STEP_PHASE[Steps]
        direction LR
        STEP_1(Step 1):::step
        STEP_2(Step 2):::step
        STEP_N(...):::step
    end

    subgraph SINK_PHASE[Sinks]
        direction LR
        SINK_1(Sink 1):::sink
        SINK_N(...):::sink
    end
end

INPUT --> PIPELINE --> OUTPUT
STEP_PHASE --> SINK_PHASE 
STEP_1 --> STEP_2 --> STEP_N

classDef optional stroke-dasharray: 6 6;
classDef step stroke:#0f0;
classDef sink stroke:#f00;
```

## III. Basic Usage

We'll go through a quick example in order to demonstrate what `data-pipeline` looks like in action.   

The goal of this example is to have a simple pipeline for:
* performing a basic tokenization of a sentence
* looking for things to report in said tokens, each step having its own idea of what that is
* gathering what they found and logging it out

```mermaid
flowchart LR

INPUT((sentence))

subgraph PIPELINE[Pipeline]
    direction LR

    subgraph STEP_PHASE[Steps]
        direction LR
        TOKENIZER(Tokenizer):::step
        MATCHER(Matcher):::step
        LENGTH_CHECKER(Length Checker):::step
    end

    subgraph SINK_PHASE[Sinks]
        direction LR
        MATCH_LOGGER(Match Logger):::sink
    end
end

INPUT --> PIPELINE
STEP_PHASE --> SINK_PHASE
TOKENIZER --> MATCHER --> LENGTH_CHECKER

classDef optional stroke-dasharray: 6 6;
classDef step stroke:#0f0;
classDef sink stroke:#f00;
```

### Defining steps and sinks

First, we'll design the `Tokenizer` step, with a basic regex split.

Three things to note here, which will remain true for the following pieces:
* The step's entrypoint is annotated with `@StepConfig`, it will be identified at the pipeline build time
* Some component inputs have to be annotated in order to narrow down their identity, the pipeline input can be supplied with the `@Input` annotation
* The step output are expected to be a `Result` subtype, here we chose to go with a dedicated `record`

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

Next up, the `Matcher` step, with a blacklist specified upon instantiation.

It will recover the tokenizer's output, and produce a `Match` for each blacklisted token.
Returning a collection is all it takes for a step to have several results, and the next ones could even [run once for each of them](doc/steps.md#running-over-results).

Note the `@Current` annotation for requesting the currently known value for tokenized sentence.
There is more to be said about the semantics of this annotation, which we'll cover in details in the [documentation](doc/result_data_model.md) section.

```java
public record Match(
    String rule,
    String detail
) implements Result {}

public class Matcher
{
    private final Set<String> blacklist;

    public Matcher(String... blacklist)
    {
        this.blacklist = Set.of(blacklist);
    }

    @StepConfig(id = "matcher")
    public List<Match> match(@Current TokenizedSentence tokenized)
    {
        return tokenized.tokens().stream()
            .filter(this.blacklist::contains)
            .map(token -> new Match("blacklist", token))
            .toList()
        ;
    }
}
```

The `LengthChecker` step has a single thing to say, and only when a sentence is too long.
It is a `Match` as well, so nothing downstream has to know that there is more than one kind of check:

```java
public class LengthChecker
{
    private final int limit;

    public LengthChecker(int limit)
    {
        this.limit = limit;
    }

    @StepConfig(id = "length-checker")
    public Optional<Match> check(@Current TokenizedSentence tokenized)
    {
        int length = tokenized.tokens().size();
        if (length <= this.limit)
            return Optional.empty();
        return Optional.of(new Match("length", length + " words"));
    }
}
```

Finally, our `MatchLogger` sink works very similarly, except we need the `@SinkConfig` annotation.
By asking for a `Stream`, it gets every `Match` of the run, whichever step they come from:

```java
public class MatchLogger
{
    private static final Logger logger = LoggerFactory.getLogger(MatchLogger.class);

    @SinkConfig(id = "logger")
    public void log(@Current TokenizedSentence tokenized, @Current Stream<Match> matches)
    {
        logger.info("Found {} in {}", matches.toList(), tokenized.tokens());
    }
}
```

### Setting-up the pipeline

Now that we have all our building blocks, creating a `Pipeline` is simply a matter of combining them.

The `Pipeline` interface offers a builder initialization method, we'll start from there.

```java
Pipeline<String> pipeline = Pipeline.<String>of("string-processor")
    .registerStep(new Tokenizer())
    .registerStep(new Matcher("mostly", "relatively"))
    .registerStep(new LengthChecker(20))
    .registerSink(new MatchLogger())
    .build()
;
```

Now, calling the pipeline with some sentences:

```java
pipeline.run("This is a relatively short and mostly meaningless sentence.");
pipeline.run("This is a much longer sentence that should go through the blacklist unscathed.");
pipeline.run("Relatively cool objects (temperatures less than several thousand degrees) emit their radiation primarily in the infrared, as described by Planck's law.");
pipeline.run("The principles were deliberately non dogmatic, since the brotherhood wished to emphasise the personal responsibility of individual artists to determine their own ideas and methods of depiction.");
pipeline.run("The Mystical Nativity, a relatively small and very personal painting, perhaps for his own use, appears to be dated to the end of 1500.");
```

We should get the following output (given a `simplelogger` or somesuch properly configured):

```
[main] INFO MatchLogger - Found [Match[rule=blacklist, detail=relatively], Match[rule=blacklist, detail=mostly]] in [this, is, a, relatively, short, and, mostly, meaningless, sentence]
[main] INFO MatchLogger - Found [] in [this, is, a, much, longer, sentence, that, should, go, through, the, blacklist, unscathed]
[main] INFO MatchLogger - Found [Match[rule=blacklist, detail=relatively], Match[rule=length, detail=22 words]] in [relatively, cool, objects, temperatures, less, than, several, thousand, degrees, emit, their, radiation, primarily, in, the, infrared, as, described, by, planck, s, law]
[main] INFO MatchLogger - Found [Match[rule=length, detail=27 words]] in [the, principles, were, deliberately, non, dogmatic, since, the, brotherhood, wished, to, emphasise, the, personal, responsibility, of, individual, artists, to, determine, their, own, ideas, and, methods, of, depiction]
[main] INFO MatchLogger - Found [Match[rule=blacklist, detail=relatively], Match[rule=length, detail=23 words]] in [the, mystical, nativity, a, relatively, small, and, very, personal, painting, perhaps, for, his, own, use, appears, to, be, dated, to, the, end, of]
```

As pipelines may use resources (notably an executor for the —optional— async sinks and parallel components), it is best to close it down when you are done using it (or consider using a `try-with` pattern):

```java
pipeline.close();
```

## IV. Documentation

* [Pipelines](doc/pipelines.md)
  * [Configuration](doc/pipelines.md#configuration)
  * [Execution](doc/pipelines.md#execution)
  * [Shutting Down](doc/pipelines.md#shutting-down)
* [Result Data Model](doc/result_data_model.md)
* [Steps](doc/steps.md)
  * [Running over Results](doc/steps.md#running-over-results)
* [Sinks](doc/sinks.md)
  * [Running over Results](doc/sinks.md#running-over-results)
* [Function Modifiers & Hooks](doc/modifiers_and_hooks.md)
  * [Error Handlers](doc/modifiers_and_hooks.md#error-handlers)
  * [Wrappers](doc/modifiers_and_hooks.md#wrappers)
  * [UID Generators](doc/modifiers_and_hooks.md#uid-generators)
  * [Author Resolvers](doc/modifiers_and_hooks.md#author-resolvers)
  * [Tag Resolvers](doc/modifiers_and_hooks.md#tag-resolvers)
* [Integrations](doc/integrations.md)
  * [Micrometer](doc/integrations.md#micrometer)
  * [Prometheus](doc/integrations.md#prometheus)
  * [Grafana](doc/integrations.md#grafana)
  * [Logback Loki](doc/integrations.md#logback-loki)
  * [Resilience4j](doc/integrations.md#resilience4j)
  * [Java Modules](doc/integrations.md#java-modules)
* [Admin](doc/admin.md)
  * [Core Admin](doc/admin_core.md)
  * [Spring Boot Admin](doc/admin_spring_boot.md)
  * [Micronaut Admin](doc/admin_micronaut.md)
  * [Quarkus Admin](doc/admin_quarkus.md)

## V. Dev Installation

This project will require you to have the following:

* Java 21+
* Git (versioning)
* Maven (dependency resolving, publishing and packaging) 
