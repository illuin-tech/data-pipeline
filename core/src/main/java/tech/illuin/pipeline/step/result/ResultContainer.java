package tech.illuin.pipeline.step.result;

import tech.illuin.pipeline.input.indexer.Indexable;

import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class ResultContainer implements Results
{
    private final Instant createdAt;
    /* In registration order, which the maps do not preserve */
    private final List<Registration> registrations;
    private final Map<String, List<Registration>> registrationsByUid;
    private final ResultLineage lineage;

    public ResultContainer()
    {
        this.createdAt = Instant.now();
        this.registrations = new ArrayList<>();
        this.registrationsByUid = new HashMap<>();
        this.lineage = new ResultLineage();
    }

    public Instant createdAt()
    {
        return this.createdAt;
    }

    public ResultContainer register(String uid, ResultDescriptor<?> result)
    {
        this.register(uid, null, Identity.of(result), result);
        return this;
    }

    /**
     * Register what was produced from an {@link Item}, or for anything else that has an uid.
     */
    public ResultContainer register(Indexable indexed, ResultDescriptor<?> result)
    {
        this.register(indexed.uid(), asItem(indexed), Identity.of(result), result);
        return this;
    }

    public void register(ResultContainer results)
    {
        results.registrations.forEach(this::register);
    }

    /**
     * Register what a run has access to, for a nested one to start from.
     */
    public void register(ResultView view)
    {
        /* The results of previous runs may already be here, as a nested run also gets them from its context */
        Set<ResultDescriptor<?>> known = Collections.newSetFromMap(new IdentityHashMap<>());
        this.descriptorStream().forEach(known::add);
        Set<ResultDescriptor<?>> missing = Collections.newSetFromMap(new IdentityHashMap<>());
        view.descriptors().stream().filter(rd -> !known.contains(rd)).forEach(missing::add);

        view.self().container().registrations.stream()
            .filter(registration -> missing.contains(registration.descriptor()))
            .forEach(this::register)
        ;
    }

    /**
     * Register what a nested run has produced, including what a more recent version has replaced.
     */
    public void register(Indexable indexed, ResultContainer nested)
    {
        nested.registrations.stream()
            .filter(registration -> registration.descriptor().createdAt().isAfter(nested.createdAt))
            .forEach(registration -> {
                if (this.lineage.hasProducer(registration))
                    this.register(registration);
                else
                    this.register(indexed.uid(), asItem(indexed), registration.identity(), registration.descriptor());
            })
        ;
    }

    private void register(Registration registration)
    {
        this.register(registration.uid(), registration.producer(), registration.identity(), registration.descriptor());
    }

    private void register(String uid, Item producer, Identity identity, ResultDescriptor<?> result)
    {
        Registration registration = new Registration(this.registrations.size(), uid, producer, identity, result);
        this.registrations.add(registration);
        this.registrationsByUid.computeIfAbsent(uid, u -> new ArrayList<>()).add(registration);
        this.lineage.add(registration);
    }

    private static Item asItem(Indexable indexed)
    {
        return indexed instanceof Item item ? item : null;
    }

    /**
     * Select the results a step runs over, which are those a {@link Stream} argument of the same type, name and scope would have.
     */
    public List<Item> items(ItemSelector selector)
    {
        Map<ResultDescriptor<?>, Registration> byDescriptor = new IdentityHashMap<>();
        this.registrations.forEach(registration -> byDescriptor.put(registration.descriptor(), registration));

        return selector.select(this.descriptors())
            .map(rd -> new Item(selector.type(), byDescriptor.get(rd)))
            .toList()
        ;
    }

    /**
     * @return the object itself and, for an {@link Item}, what it was produced from at any level
     */
    public Set<? extends Indexable> lineage(Indexable indexed)
    {
        return indexed instanceof Item item ? this.lineage.of(item) : Set.of(indexed);
    }

    @Override
    public ResultDescriptors descriptors()
    {
        return new GlobalResultDescriptors(this);
    }

    Stream<ResultDescriptor<?>> descriptorStream()
    {
        return this.registrations.stream().map(Registration::descriptor);
    }

    Stream<ResultDescriptor<?>> descriptorStream(String uid)
    {
        return this.registrationsByUid.getOrDefault(uid, List.of()).stream().map(Registration::descriptor);
    }

    Stream<ResultDescriptor<?>> descriptorStream(Item item)
    {
        return this.lineage.visibleFrom(item).map(Registration::descriptor);
    }

    @Override
    public Instant currentStart()
    {
        return this.createdAt;
    }

    public int size()
    {
        return this.registrationsByUid.size();
    }

    public ResultView view(Indexable indexable)
    {
        if (indexable instanceof Item item)
            return new ItemResultView(item, this);
        return new GlobalResultView(indexable.uid(), this);
    }

    public ResultView view(String uid)
    {
        return new GlobalResultView(uid, this);
    }

    public Results of(Indexable indexable)
    {
        return new ScopedResults(indexable.uid(), this);
    }

    public Results of(String uid)
    {
        return new ScopedResults(uid, this);
    }
}
