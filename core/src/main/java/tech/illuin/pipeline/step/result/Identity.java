package tech.illuin.pipeline.step.result;

import tech.illuin.pipeline.input.indexer.Indexable;

import java.util.Arrays;
import java.util.stream.Stream;

/**
 * What a result is a version of: its uid only counts within the type that declares it, which is the most general one to be {@link Indexable}.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
record Identity(
    Class<?> type,
    String uid
) {
    private static final ClassValue<Class<?>> DECLARING_TYPES = new ClassValue<>() {
        @Override
        protected Class<?> computeValue(Class<?> type)
        {
            return Stream.concat(Stream.ofNullable(type.getSuperclass()), Arrays.stream(type.getInterfaces()))
                .filter(parent -> parent != Indexable.class && Indexable.class.isAssignableFrom(parent))
                .findFirst()
                .<Class<?>>map(this::get)
                .orElse(type)
            ;
        }
    };

    static Object of(ResultDescriptor<?> descriptor)
    {
        /* Without an uid, a result is only a version of itself */
        if (descriptor.resultUid() == null)
            return new Object();
        return new Identity(DECLARING_TYPES.get(descriptor.result().getClass()), descriptor.resultUid());
    }
}
