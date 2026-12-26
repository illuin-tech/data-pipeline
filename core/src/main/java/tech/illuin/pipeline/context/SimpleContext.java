package tech.illuin.pipeline.context;

import tech.illuin.pipeline.output.Output;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public class SimpleContext implements Context
{
    private final Output parent;
    /* Several components can write to it at the same time, and null is a valid value */
    private final Map<String, Optional<Object>> metadata;

    public SimpleContext()
    {
        this(null);
    }

    public SimpleContext(Output parent)
    {
        this.parent = parent;
        this.metadata = new ConcurrentHashMap<>();
    }

    @Override
    public Optional<Output> parent()
    {
        return Optional.ofNullable(this.parent);
    }

    @Override
    public Context set(String key, Object value)
    {
        this.metadata.put(key, Optional.ofNullable(value));
        return this;
    }

    @Override
    public Context copyFrom(Context other)
    {
        for (String key : other.keys())
            this.set(key, other.get(key).orElse(null));
        return this;
    }

    @Override
    public boolean has(String key)
    {
        return this.metadata.containsKey(key);
    }

    @Override
    public Set<String> keys()
    {
        return this.metadata.keySet();
    }

    @Override
    public Optional<Object> get(String key)
    {
        return this.metadata.getOrDefault(key, Optional.empty());
    }

    @Override
    public <T> Optional<T> get(String key, Class<T> type)
    {
        return this.get(key).map(type::cast);
    }
}
