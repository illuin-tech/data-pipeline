package tech.illuin.pipeline.step.result;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tech.illuin.pipeline.input.indexer.Indexable;
import tech.illuin.pipeline.output.ComponentFamily;
import tech.illuin.pipeline.output.ComponentTag;
import tech.illuin.pipeline.output.PipelineTag;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class ResultLineageTest
{
    private static final List<Class<? extends Result>> TYPES = List.of(Shape.class, Circle.class, Square.class, Color.class, Label.class);
    private static final ComponentTag TAG = new ComponentTag("tag", new PipelineTag("run", "pipeline", "author"), "step", ComponentFamily.STEP);

    @Test
    public void testResultLineage_shouldProvideTheSameAsGoingThroughAllResults()
    {
        for (int seed = 0; seed < 500; seed++)
            assertSameVisibility(createHistory(new Random(seed)), "seed " + seed);
    }

    @Test
    public void testResultLineage_shouldFollowWhatIsRegisteredByHand()
    {
        /* Each product is registered after what belongs to it */
        var container = new ResultContainer();
        container.register("a", descriptor(new Label("on a")));
        container.register("b", descriptor(new Label("on b")));
        container.register("unknown", descriptor(new Label("on nothing known")));
        container.register("run", descriptor(new Color("a")));
        container.register("run", descriptor(new Color("b")));

        List<Item> items = container.items(new ItemSelector(Color.class, "", false));
        Assertions.assertEquals(List.of(new Label("on a"), new Label("on nothing known"), new Color("a")), container.view(items.get(0)).stream().toList());
        Assertions.assertEquals(List.of(new Label("on b"), new Label("on nothing known"), new Color("b")), container.view(items.get(1)).stream().toList());
    }

    @Test
    public void testResultLineage_shouldNotLoop_filedUnderOneAnother()
    {
        var container = new ResultContainer();
        container.register("b", descriptor(new Circle("a")));
        container.register("a", descriptor(new Color("b")));
        container.register("c", descriptor(new Color("c")));

        List<Item> items = container.items(new ItemSelector(Color.class, "", false));
        Assertions.assertEquals(List.of(new Circle("a"), new Color("b")), container.view(items.get(0)).stream().toList());
        Assertions.assertEquals(List.of(new Color("c")), container.view(items.get(1)).stream().toList());
    }

    private static History createHistory(Random random)
    {
        History history = new History(new ResultContainer(), new ArrayList<>());
        for (int i = 0; i < 25; i++)
        {
            String uid = "uid-" + random.nextInt(4);
            Result result = switch (random.nextInt(4)) {
                case 0 -> new Circle(uid);
                case 1 -> new Square(uid);
                case 2 -> new Color(uid);
                default -> new Label("label-" + i);
            };
            Class<? extends Result> type = TYPES.get(random.nextInt(TYPES.size()));
            List<Item> items = history.container().items(new ItemSelector(type, "", false));

            if (random.nextInt(5) == 0)
                history.register("uid-" + random.nextInt(4), result);
            else if (items.isEmpty() || random.nextInt(3) == 0)
                history.register("run", result);
            else
                history.register(items.get(random.nextInt(items.size())), result);
        }
        return history;
    }

    private static void assertSameVisibility(History history, String message)
    {
        for (Class<? extends Result> type : TYPES)
        {
            for (Item item : history.container().items(new ItemSelector(type, "", false)))
            {
                List<String> expected = history.visibleFrom(item).stream().map(entry -> entry.descriptor().uid()).toList();
                List<String> actual = history.container().view(item).descriptors().stream().map(ResultDescriptor::uid).toList();
                Assertions.assertEquals(expected, actual, message + ", over " + item.registration());
            }
        }
    }

    private static ResultDescriptor<?> descriptor(Result result)
    {
        var container = new ResultContainer();
        return new ResultDescriptor<>("descriptor", TAG, container.createdAt().plusSeconds(1), result);
    }

    /**
     * The same history as a container, which only knows how to go through all of it.
     */
    private record History(
        ResultContainer container,
        List<Entry> entries
    ) {
        void register(String uid, Result result)
        {
            ResultDescriptor<?> descriptor = this.descriptor(result);
            this.container.register(uid, descriptor);
            this.entries.add(new Entry(uid, null, null, descriptor));
        }

        void register(Item item, Result result)
        {
            ResultDescriptor<?> descriptor = this.descriptor(result);
            this.container.register(item, descriptor);
            this.entries.add(new Entry(item.uid(), item.type(), this.entryOf(item), descriptor));
        }

        private ResultDescriptor<?> descriptor(Result result)
        {
            return new ResultDescriptor<>("descriptor-" + this.entries.size(), TAG, this.container.createdAt().plusMillis(this.entries.size() + 1), result);
        }

        private Entry entryOf(Item item)
        {
            return this.entries.stream().filter(entry -> entry.descriptor() == item.registration().descriptor()).findFirst().orElseThrow();
        }

        List<Entry> visibleFrom(Item item)
        {
            List<Origin> lineage = this.lineage(new Origin(item.type(), this.entryOf(item)));
            Set<Entry> visible = new LinkedHashSet<>();
            int previous;
            do {
                previous = visible.size();
                for (Entry entry : this.entries)
                {
                    if (!this.isOther(entry, lineage) && this.versions(entry).stream().anyMatch(version -> this.isWithinReach(version, lineage, visible)))
                        visible.addAll(this.versions(entry));
                }
            }
            while (visible.size() > previous);
            return this.entries.stream().filter(visible::contains).toList();
        }

        private boolean isWithinReach(Entry entry, List<Origin> lineage, Set<Entry> visible)
        {
            if (entry.producer() != null)
                return visible.stream().anyMatch(entry.producer()::isSameAs);
            Entry owner = this.ownerOf(entry.uid());
            return owner == null || this.lineage(new Origin(owner.descriptor().result().getClass(), owner)).stream().noneMatch(origin -> this.isOther(origin.entry(), lineage));
        }

        private List<Origin> lineage(Origin origin)
        {
            List<Origin> lineage = new ArrayList<>();
            Origin next = origin;
            while (next != null && !isWithin(next.entry(), lineage))
            {
                lineage.add(next);
                Entry first = this.versions(next.entry()).getFirst();
                Entry owner = this.ownerOf(first.uid());
                if (first.producer() != null)
                    next = new Origin(first.producerType(), first.producer());
                else
                    next = owner == null ? null : new Origin(owner.descriptor().result().getClass(), owner);
            }
            return lineage;
        }

        private Entry ownerOf(String uid)
        {
            return this.entries.stream().filter(entry -> uid.equals(entry.descriptor().resultUid())).findFirst().orElse(null);
        }

        private List<Entry> versions(Entry entry)
        {
            return this.entries.stream().filter(entry::isSameAs).toList();
        }

        private boolean isOther(Entry entry, List<Origin> lineage)
        {
            return !isWithin(entry, lineage) && this.versions(entry).stream()
                .anyMatch(version -> lineage.stream().anyMatch(origin -> origin.type().isInstance(version.descriptor().result())))
            ;
        }

        private static boolean isWithin(Entry entry, List<Origin> lineage)
        {
            return lineage.stream().map(Origin::entry).anyMatch(entry::isSameAs);
        }
    }

    private record Origin(
        Class<?> type,
        Entry entry
    ) {}

    private record Entry(
        String uid,
        Class<?> producerType,
        Entry producer,
        ResultDescriptor<?> descriptor
    ) {
        boolean isSameAs(Entry other)
        {
            String uid = this.descriptor.resultUid();
            if (uid == null)
                return this == other;
            return Objects.equals(uid, other.descriptor().resultUid()) && (this.descriptor.result() instanceof Shape) == (other.descriptor().result() instanceof Shape);
        }
    }

    private interface Shape extends Indexable, Result {}

    private record Circle(
        String uid
    ) implements Shape {}

    private record Square(
        String uid
    ) implements Shape {}

    private record Color(
        String uid
    ) implements Indexable, Result {}

    private record Label(
        String value
    ) implements Result {}
}
