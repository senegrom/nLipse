package nlipse.render;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToLongFunction;

/** Keeps the most recently used values, as many as fit into a budget of estimated bytes. */
final class SizedCache<K, V> {
    private final long budgetBytes;
    private final ToLongFunction<V> sizeOf;
    private final Map<K, V> values = new LinkedHashMap<>(8, 0.75f, true);
    private long bytes;

    SizedCache(final long budgetBytes, final ToLongFunction<V> sizeOf) {
        this.budgetBytes = budgetBytes;
        this.sizeOf = sizeOf;
    }

    synchronized V get(final K key) {
        return values.get(key);
    }

    /** A value bigger than the whole budget is not kept. */
    synchronized void put(final K key, final V value) {
        final long size = sizeOf.applyAsLong(value);
        if (size > budgetBytes) {
            return;
        }
        final V replaced = values.put(key, value);
        bytes += replaced == null ? size : size - sizeOf.applyAsLong(replaced);
        final Iterator<V> oldest = values.values().iterator();
        while (bytes > budgetBytes) {
            bytes -= sizeOf.applyAsLong(oldest.next());
            oldest.remove();
        }
    }

    synchronized long bytes() {
        return bytes;
    }
}
