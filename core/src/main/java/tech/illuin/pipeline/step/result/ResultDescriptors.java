package tech.illuin.pipeline.step.result;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public interface ResultDescriptors
{
    /**
     * @return the whole history in registration order, including what a more recent version has replaced
     */
    Stream<ResultDescriptor<?>> stream();

    Instant currentStart();

    @SuppressWarnings("unchecked")
    default <R extends Result> Stream<ResultDescriptor<R>> stream(Class<R> type)
    {
        return this.stream().filter(rd -> type.isInstance(rd.result())).map(rd -> (ResultDescriptor<R>) rd);
    }

    default <E extends Enum<E>> Stream<ResultDescriptor<?>> stream(E type)
    {
        return this.stream(type.name());
    }

    default Stream<ResultDescriptor<?>> stream(String name)
    {
        return this.stream().filter(rd -> Objects.equals(rd.result().name(), name));
    }

    @SuppressWarnings("unchecked")
    default <R extends Result> Optional<ResultDescriptor<R>> latest(Class<R> type)
    {
        return this.latest()
           .filter(rd -> type.isInstance(rd.result()))
           .reduce(ResultDescriptors::mostRecent)
           .map(rd -> (ResultDescriptor<R>) rd)
        ;
    }

    default <E extends Enum<E>> Optional<ResultDescriptor<?>> latest(E type)
    {
        return this.latest(type.name());
    }

    default Optional<ResultDescriptor<?>> latest(String name)
    {
        return this.latest()
           .filter(rd -> Objects.equals(rd.result().name(), name))
           .reduce(ResultDescriptors::mostRecent)
        ;
    }

    /**
     * @return what this run and the previous ones have produced. Of the results which share a {@link ResultDescriptor#resultUid()}, only the most recent one is part of it
     */
    default Stream<ResultDescriptor<?>> latest()
    {
        /* A newer version goes where the first one was, for things to keep their order */
        Map<Identity, ResultDescriptor<?>> versions = new LinkedHashMap<>();
        this.stream().forEach(rd -> versions.merge(Identity.of(rd), rd, ResultDescriptors::mostRecent));
        return versions.values().stream();
    }

    /**
     * @return the part of {@link #latest()} which comes from this run
     */
    default Stream<ResultDescriptor<?>> current()
    {
        return this.latest().filter(rd -> rd.createdAt().isAfter(this.currentStart()));
    }

    @SuppressWarnings("unchecked")
    default <R extends Result> Optional<ResultDescriptor<R>> current(Class<R> type)
    {
        return this.current()
            .filter(rd -> type.isInstance(rd.result()))
            .reduce(ResultDescriptors::mostRecent)
            .map(rd -> (ResultDescriptor<R>) rd)
        ;
    }

    default <E extends Enum<E>> Optional<ResultDescriptor<?>> current(E type)
    {
        return this.current(type.name());
    }

    default Optional<ResultDescriptor<?>> current(String name)
    {
        return this.current()
           .filter(rd -> Objects.equals(rd.result().name(), name))
           .reduce(ResultDescriptors::mostRecent)
        ;
    }

    /* On a tie the last one registered wins, whereas Stream.max would keep the first */
    private static ResultDescriptor<?> mostRecent(ResultDescriptor<?> previous, ResultDescriptor<?> next)
    {
        return next.createdAt().isBefore(previous.createdAt()) ? previous : next;
    }
}
