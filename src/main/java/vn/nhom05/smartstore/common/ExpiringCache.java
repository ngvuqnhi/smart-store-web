package vn.nhom05.smartstore.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Bộ nhớ tạm trong RAM: mục không được dùng quá {@code idle} thì bỏ, vượt {@code maxEntries} thì bỏ mục cũ nhất. Mất khi
 * khởi động lại server.
 */
public final class ExpiringCache<K, V> {
    private record Entry<V>(V value, Instant lastUsed) {}

    private final Duration idle;
    private final int maxEntries;
    private final Clock clock;
    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(16, 0.75f, true);

    public ExpiringCache(Duration idle, int maxEntries) {
        this(idle, maxEntries, Clock.systemUTC());
    }

    public ExpiringCache(Duration idle, int maxEntries, Clock clock) {
        this.idle = idle;
        this.maxEntries = maxEntries;
        this.clock = clock;
    }

    public synchronized V get(K key) {
        evictExpired();
        Entry<V> entry = entries.get(key);
        if (entry == null) return null;
        entries.put(key, new Entry<>(entry.value(), clock.instant()));
        return entry.value();
    }

    public synchronized V computeIfAbsent(K key, Function<K, V> create) {
        V value = get(key);
        if (value != null) return value;
        value = create.apply(key);
        put(key, value);
        return value;
    }

    public synchronized void put(K key, V value) {
        evictExpired();
        entries.put(key, new Entry<>(value, clock.instant()));
        Iterator<Map.Entry<K, Entry<V>>> oldest = entries.entrySet().iterator();
        while (entries.size() > maxEntries && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }

    public synchronized int size() {
        evictExpired();
        return entries.size();
    }

    private void evictExpired() {
        Instant limit = clock.instant().minus(idle);
        entries.values().removeIf(entry -> entry.lastUsed().isBefore(limit));
    }
}
