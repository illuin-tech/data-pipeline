package tech.illuin.pipeline.commons;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class Reflection
{
    private static final Map<Class<?>, Class<?>> PRIMITIVE_MAP = Map.of(
        byte.class, Byte.class,
        short.class, Short.class,
        int.class, Integer.class,
        long.class, Long.class,
        float.class, Float.class,
        double.class, Double.class,
        char.class, Character.class,
        boolean.class, Boolean.class,
        void.class, Void.class
    );

    private Reflection() {}

    public static boolean isAnonymousImplementation(Class<?> c)
    {
        if (c.isAnonymousClass())
            return true;
        Class<?>[] interfaces = c.getInterfaces();
        return (c.isSynthetic() && interfaces.length > 0 && !interfaces[0].isSynthetic());
    }

    public static String getMethodSignature(Method method)
    {
        StringBuilder builder = new StringBuilder();
        builder.append(method.getName());
        builder.append("(");
        builder.append(Stream.of(method.getParameters())
            .map(p -> p.getType().getSimpleName() + " " + p.getName())
            .collect(Collectors.joining(", "))
        );
        builder.append(") -> ");
        builder.append(method.getReturnType().getSimpleName());
        return builder.toString();
    }

    public static <C extends Class<?>> Optional<C> getOptionalParameter(Parameter parameter, C expectedSuperclass)
    {
        if (!parameter.getType().equals(Optional.class))
            return Optional.empty();

        Type[] typeParams = ((ParameterizedType) parameter.getParameterizedType()).getActualTypeArguments();
        if (typeParams.length != 1)
            throw new IllegalStateException("Argument of type Optional of a " + expectedSuperclass.getSimpleName() + " subtype are expected to be declared with a single explicit bound");

        Type typeParam = typeParams[0];
        Optional<Class<?>> typeParamClass = asClass(typeParam);
        if (typeParamClass.isEmpty())
            throw new IllegalStateException("Argument of type Optional uses an unexpected type " + typeParam.getClass());

        //noinspection unchecked
        return typeParamClass
            .filter(expectedSuperclass::isAssignableFrom)
            .map(c -> (C) c);
    }

    public static <C extends Class<?>> Optional<C> getStreamParameter(Parameter parameter, C expectedSuperclass)
    {
        if (!parameter.getType().equals(Stream.class))
            return Optional.empty();

        Type[] typeParams = ((ParameterizedType) parameter.getParameterizedType()).getActualTypeArguments();
        if (typeParams.length != 1)
            throw new IllegalStateException("Argument of type Stream of a " + expectedSuperclass.getSimpleName() + " subtype are expected to be declared with a single explicit bound");

        Type typeParam = typeParams[0];
        Optional<Class<?>> typeParamClass = asClass(typeParam);
        if (typeParamClass.isEmpty())
            throw new IllegalStateException("Argument of type Stream uses an unexpected type " + typeParam.getClass());

        //noinspection unchecked
        return typeParamClass
            .filter(expectedSuperclass::isAssignableFrom)
            .map(c -> (C) c);
    }

    public static Class<?> getWrapperType(Class<?> primitiveType)
    {
        if (!primitiveType.isPrimitive())
            throw new IllegalArgumentException("The provided type is not a primitive type");

        return PRIMITIVE_MAP.get(primitiveType);
    }

    /**
     * @return the type an Optional or a Collection holds, or else the type itself
     */
    public static Type getElementType(Type type)
    {
        if (type instanceof ParameterizedType p && p.getRawType() instanceof Class<?> raw && (raw == Optional.class || Collection.class.isAssignableFrom(raw)))
            return p.getActualTypeArguments()[0];
        return type;
    }

    public static Optional<Class<?>> asClass(Type type)
    {
        return switch (type) {
            case Class<?> c -> Optional.of(c);
            case ParameterizedType p -> asClass(p.getRawType());
            case WildcardType w -> asClass(w.getUpperBounds()[0]);
            case TypeVariable<?> v -> asClass(v.getBounds()[0]);
            default -> Optional.empty();
        };
    }
}
