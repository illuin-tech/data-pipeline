package tech.illuin.pipeline.step.result;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Knows what each result was produced from, for a run over an {@link Item} to leave out the other items.
 * It goes by {@link Identity}: a run has access to all the versions of a result or to none, as it would otherwise take an outdated one for the most recent.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
final class ResultLineage
{
    private final Map<Identity, List<Registration>> versions;
    private final Map<String, Registration> owners;
    /* What was produced from an item */
    private final Map<Identity, Branch> offspring;
    /* The rest, by the uid it is filed under: the one of the run or, for what is registered by hand, of any result */
    private final Map<String, Branch> roots;

    ResultLineage()
    {
        this.versions = new HashMap<>();
        this.owners = new HashMap<>();
        this.offspring = new HashMap<>();
        this.roots = new HashMap<>();
    }

    void add(Registration registration)
    {
        this.versions.computeIfAbsent(registration.identity(), identity -> new ArrayList<>()).add(registration);
        if (registration.descriptor().resultUid() != null)
            this.owners.putIfAbsent(registration.descriptor().resultUid(), registration);

        Branch branch = registration.producer() == null
            ? this.roots.computeIfAbsent(registration.uid(), uid -> new Branch())
            : this.offspring.computeIfAbsent(registration.producer().identity(), identity -> new Branch())
        ;
        branch.add(registration);
    }

    /**
     * @return whether what the result was produced from is known here
     */
    boolean hasProducer(Registration registration)
    {
        if (registration.producer() == null)
            return this.owners.containsKey(registration.uid());
        return this.versions.containsKey(registration.producer().identity());
    }

    /**
     * @return the item, what it was produced from, and so on
     */
    Set<Item> of(Item item)
    {
        Set<Item> lineage = new LinkedHashSet<>();
        Item origin = item;
        /* Results registered by hand may be filed under one another */
        while (origin != null && lineage.add(origin))
            origin = this.producer(origin);
        return lineage;
    }

    /* An item comes from where its first version did, whichever step returned the next ones */
    private Item producer(Item item)
    {
        Registration first = this.versions(item).getFirst();
        if (first.producer() != null)
            return first.producer();
        return this.owners.containsKey(first.uid()) ? this.owners.get(first.uid()).asItem() : null;
    }

    private List<Registration> versions(Item item)
    {
        return this.versions.getOrDefault(item.identity(), List.of(item.registration()));
    }

    /**
     * @return everything but the other items of the types in the lineage, and what was only produced from them
     */
    Stream<Registration> visibleFrom(Item item)
    {
        Set<Item> lineage = this.of(item);
        Set<Identity> visible = new HashSet<>();
        this.roots.forEach((uid, branch) -> {
            if (!this.belongsToOther(uid, lineage))
                this.collect(branch, lineage, visible);
        });
        return visible.stream()
            .flatMap(identity -> this.versions.get(identity).stream())
            .sorted(Comparator.comparingInt(Registration::position))
        ;
    }

    private boolean belongsToOther(String uid, Set<Item> lineage)
    {
        Registration owner = this.owners.get(uid);
        return owner != null && this.of(owner.asItem()).stream().anyMatch(origin -> !lineage.contains(origin) && isOther(this.versions(origin), lineage));
    }

    /* Goes from the run down to the item rather than through all results, as each item would then have to go through all the others */
    private void collect(Branch branch, Set<Item> lineage, Set<Identity> visible)
    {
        Stream.concat(
            lineage.stream().map(Item::identity).filter(branch::contains),
            branch.outOf(lineage).filter(identity -> !isOther(this.versions.get(identity), lineage))
        )
            .filter(visible::add)
            .map(this.offspring::get)
            .filter(Objects::nonNull)
            .forEach(produced -> this.collect(produced, lineage, visible))
        ;
    }

    /* One version of the right type is enough: a draft that was signed isn't within reach of another signed one */
    private static boolean isOther(List<Registration> versions, Set<Item> lineage)
    {
        for (Registration version : versions)
        {
            if (isOfType(version.descriptor().result().getClass(), lineage))
                return true;
        }
        return false;
    }

    /* Loops, as this is run for each result of the run, for each item */
    private static boolean isOfType(Class<?> type, Set<Item> lineage)
    {
        for (Item item : lineage)
        {
            if (item.type().isAssignableFrom(type))
                return true;
        }
        return false;
    }

    /**
     * Results by class, to leave out the other items of a type without going through them.
     */
    private record Branch(
        Map<Class<?>, Set<Identity>> identities
    ) {
        Branch()
        {
            this(new LinkedHashMap<>());
        }

        void add(Registration registration)
        {
            this.identities
                .computeIfAbsent(registration.descriptor().result().getClass(), type -> new LinkedHashSet<>())
                .add(registration.identity())
            ;
        }

        boolean contains(Identity identity)
        {
            return this.identities.values().stream().anyMatch(identities -> identities.contains(identity));
        }

        Stream<Identity> outOf(Set<Item> lineage)
        {
            return this.identities.entrySet().stream()
                .filter(entry -> !isOfType(entry.getKey(), lineage))
                .flatMap(entry -> entry.getValue().stream())
            ;
        }
    }
}
