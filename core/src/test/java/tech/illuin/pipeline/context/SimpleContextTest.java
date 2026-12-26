package tech.illuin.pipeline.context;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.IntStream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SimpleContextTest
{
    @Test
    public void set__shouldAcceptNull()
    {
        Context context = new SimpleContext().set("a", null);

        Assertions.assertTrue(context.has("a"));
        Assertions.assertEquals(Set.of("a"), context.keys());
        Assertions.assertTrue(context.get("a").isEmpty());
        Assertions.assertTrue(context.get("a", String.class).isEmpty());
    }

    @Test
    public void set__shouldSupportSeveralThreads()
    {
        Context context = new SimpleContext();
        IntStream.range(0, 10_000).parallel().forEach(i -> context.set("key-" + i, i));

        Assertions.assertEquals(10_000, context.keys().size());
        Assertions.assertEquals(1234, context.get("key-1234", Integer.class).orElse(null));
    }

    @Test
    public void copyFrom__shouldSupportSeveralThreads()
    {
        Context source = new SimpleContext();
        Thread writer = Thread.ofPlatform().start(() -> IntStream.range(0, 10_000).forEach(i -> source.set("key-" + i, i)));
        do {
            Assertions.assertDoesNotThrow(() -> new SimpleContext().copyFrom(source));
        }
        while (writer.isAlive());

        Assertions.assertEquals(10_000, new SimpleContext().copyFrom(source).keys().size());
    }

    @Test
    public void copyFrom()
    {
        Context contextA = new SimpleContext().set("a", true).set("b", false);
        Context contextB = new SimpleContext();

        contextB.copyFrom(contextA);

        Assertions.assertEquals(true, contextB.get("a").orElse(null));
        Assertions.assertEquals(false, contextB.get("b").orElse(null));
    }

    @Test
    public void copyFrom__shouldCombine()
    {
        Context contextA = new SimpleContext().set("a", true).set("b", false);
        Context contextB = new SimpleContext().set("c", "abcde").set("d", 123);

        contextB.copyFrom(contextA);

        Assertions.assertEquals(true, contextB.get("a").orElse(null));
        Assertions.assertEquals(false, contextB.get("b").orElse(null));
        Assertions.assertEquals("abcde", contextB.get("c").orElse(null));
        Assertions.assertEquals(123, contextB.get("d").orElse(null));
    }

    @Test
    public void copyFrom__shouldOverwrite()
    {
        Context contextA = new SimpleContext().set("a", true).set("b", true);
        Context contextB = new SimpleContext().set("a", false);

        contextB.copyFrom(contextA);

        Assertions.assertEquals(true, contextB.get("a").orElse(null));
        Assertions.assertEquals(true, contextB.get("b").orElse(null));
    }
}
