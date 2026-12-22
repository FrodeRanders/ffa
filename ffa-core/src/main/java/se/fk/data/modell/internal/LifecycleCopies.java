package se.fk.data.modell.internal;

import com.fasterxml.jackson.annotation.JsonIgnore;
import se.fk.data.modell.base.Livscykelhanterad;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/** Kopierar PoC:ens interna ändringsreferenser även för genererade modellhierarkier. */
public final class LifecycleCopies {
    private LifecycleCopies() {
    }

    public static void copy(Livscykelhanterad source, Livscykelhanterad target) {
        var originals = index(source);
        var copies = index(target);
        if (!originals.keySet().equals(copies.keySet()))
            throw new IllegalArgumentException("Arbetskopians identiteter avviker från originalet");
        copies.forEach((id, state) -> state.copyLifecycleFrom(originals.get(id)));
    }

    /** Identiteter är unika inom ett dokument, även i förmånens egna inbäddade objekt. */
    public static Map<String, LifecycleState> index(Object root) {
        var result = new LinkedHashMap<String, LifecycleState>();
        visit(root, result, Collections.newSetFromMap(new IdentityHashMap<>()));
        return result;
    }

    private static void visit(Object value, Map<String, LifecycleState> result, Set<Object> path) {
        if (value == null || value.getClass().isEnum()) return;
        if (!path.add(value)) throw new IllegalArgumentException("Modellen innehåller en objektcykel");
        try {
            if (value instanceof LifecycleState state) {
                if (state.getId() == null || state.getId().isBlank() || state.getVersion() < 0)
                    throw new IllegalArgumentException("Objektets identitet eller version är ogiltig");
                if (result.putIfAbsent(state.getId(), state) != null)
                    throw new IllegalArgumentException("Dubblerad objektidentitet: " + state.getId());
            }
            if (value instanceof Iterable<?> collection) {
                for (Object child : collection) visit(child, result, path);
            } else if (value instanceof Map<?, ?> map) {
                for (Object child : map.values()) visit(child, result, path);
            } else if (value instanceof Object[] array) {
                for (Object child : array) visit(child, result, path);
            } else if (!value.getClass().getPackageName().startsWith("java.")) {
                for (Class<?> type = value.getClass(); type != null && type != LifecycleState.class; type = type.getSuperclass()) {
                    for (Field field : type.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic() || field.isAnnotationPresent(JsonIgnore.class)) continue;
                        visit(read(field, value), result, path);
                    }
                }
            }
        } finally {
            path.remove(value);
        }
    }

    private static Object read(Field field, Object bean) {
        try {
            if (field.canAccess(bean) || field.trySetAccessible()) return field.get(bean);
            String name = field.getName();
            return bean.getClass().getMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1)).invoke(bean);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Kan inte läsa modellfält " + field, e);
        }
    }
}
