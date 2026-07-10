import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadFactory;
import java.util.Optional;

/**
 * A thread-safe cache with per-entry time-to-live (TTL) support.
 *
 * Design notes:
 *  - Backed by {@link ConcurrentHashMap}, so put/get are lock-free for the common
 *    path and safe under concurrent access.
 *  - Each entry stores an absolute expiry timestamp (nanoTime based, immune to
 *    wall-clock adjustments).
 *  - Expiry is enforced lazily on read ("passive expiration") AND proactively by a
 *    single background sweeper ("active expiration") so that entries which are never
 *    read again don't leak memory forever.
 *
 * @param <K> key type
 * @param <V> value type
 */
public class TTLCache<K, V> implements AutoCloseable {

    /** Immutable holder for a value plus its absolute expiry time. */
    private static final class Entry<V> {
        final V value;
        final long expiryNanos; // absolute deadline on System.nanoTime()

        Entry(V value, long expiryNanos) {
            this.value = value;
            this.expiryNanos = expiryNanos;
        }

        boolean isExpired(long nowNanos) {
            return nowNanos - expiryNanos >= 0; // overflow-safe comparison
        }
    }

    private final ConcurrentHashMap<K, Entry<V>> map = new ConcurrentHashMap<>();
    private final ScheduledExecutorService sweeper;

    /**
     * @param sweepInterval how often the background sweeper removes expired entries
     * @param unit          time unit for {@code sweepInterval}
     */
    public TTLCache(long sweepInterval, TimeUnit unit) {
        ThreadFactory daemonFactory = r -> {
            Thread t = new Thread(r, "ttl-cache-sweeper");
            t.setDaemon(true); // don't block JVM shutdown
            return t;
        };
        this.sweeper = Executors.newSingleThreadScheduledExecutor(daemonFactory);
        this.sweeper.scheduleAtFixedRate(this::evictExpired,
                sweepInterval, sweepInterval, unit);
    }

    /** Convenience constructor: sweep once per second. */
    public TTLCache() {
        this(1, TimeUnit.SECONDS);
    }

    /**
     * Inserts (or overwrites) a value that expires after {@code ttl}.
     *
     * @param ttl  time-to-live; must be > 0
     * @param unit time unit for {@code ttl}
     * @throws NullPointerException     if key or value is null
     * @throws IllegalArgumentException if ttl <= 0
     */
    public void put(K key, V value, long ttl, TimeUnit unit) {
        if (key == null || value == null) {
            throw new NullPointerException("key and value must be non-null");
        }
        if (ttl <= 0) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        long expiry = System.nanoTime() + unit.toNanos(ttl);
        map.put(key, new Entry<>(value, expiry));
    }

    /**
     * Returns the value if present and not expired.
     * Expired entries are removed on access (passive expiration).
     *
     * @return the value, or empty if absent/expired
     */
    public Optional<V> get(K key) {
        if (key == null) {
            return Optional.empty();
        }
        Entry<V> entry = map.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.isExpired(System.nanoTime())) {
            // Remove only if the mapping is still the expired one we saw, so we
            // don't clobber a concurrent put() that refreshed the key.
            map.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.value);
    }

    /** Removes a key regardless of expiry. */
    public void remove(K key) {
        if (key != null) {
            map.remove(key);
        }
    }

    /** Approximate number of live (possibly not-yet-swept) entries. */
    public int size() {
        return map.size();
    }

    /** Background sweep: drop every entry whose deadline has passed. */
    private void evictExpired() {
        long now = System.nanoTime();
        // entrySet iteration over ConcurrentHashMap is safe and weakly consistent.
        map.forEach((k, e) -> {
            if (e.isExpired(now)) {
                map.remove(k, e);
            }
        });
    }

    /** Stops the background sweeper. Call when the cache is no longer needed. */
    @Override
    public void close() {
        sweeper.shutdownNow();
    }
}
