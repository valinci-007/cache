# TTLCache

A lightweight, **thread-safe** in-memory cache for Java with **per-entry time-to-live (TTL)**. Zero dependencies — just the JDK.

```java
TTLCache<String, Integer> cache = new TTLCache<>();
cache.put("session", 42, 30, TimeUnit.SECONDS);
cache.get("session");   // Optional[42]  (until it expires, then Optional.empty)
```

## Features

- **Thread-safe** — backed by `ConcurrentHashMap`; `put`/`get` need no external locking.
- **Per-entry TTL** — each key expires independently.
- **Two-layer expiration**
  - *Passive:* expired entries are evicted the moment they're read, so `get` never returns stale data.
  - *Active:* a background daemon thread periodically sweeps expired entries, so write-and-forget keys don't leak memory.
- **Monotonic clock** — expiry uses `System.nanoTime()`, immune to wall-clock / NTP adjustments.
- **Race-safe refresh** — a concurrent `put` that refreshes a key is never clobbered by a stale eviction.
- **`AutoCloseable`** — stops the sweeper cleanly via try-with-resources.

## API

| Method | Description |
|--------|-------------|
| `void put(K key, V value, long ttl, TimeUnit unit)` | Insert/overwrite `key`; expires after `ttl`. Rejects null key/value and `ttl <= 0`. |
| `Optional<V> get(K key)` | Value if present and not expired, else `Optional.empty()`. |
| `void remove(K key)` | Remove a key regardless of expiry. |
| `int size()` | Approximate count of live (not-yet-swept) entries. |
| `void close()` | Stop the background sweeper. |

### Constructors

```java
new TTLCache<>();                          // sweeps every 1 second
new TTLCache<>(500, TimeUnit.MILLISECONDS); // custom sweep interval
```

## Usage

```java
import java.util.concurrent.TimeUnit;

try (TTLCache<String, String> cache = new TTLCache<>()) {
    cache.put("token", "abc123", 5, TimeUnit.MINUTES);

    cache.get("token").ifPresent(System.out::println); // abc123

    // ... 5 minutes later ...
    cache.get("token"); // Optional.empty
}
```

## Build & test

Requires JDK 8+ (developed and tested on JDK 21).

```bash
javac TTLCache.java TTLCacheTest.java
java TTLCacheTest
```

Expected output:

```
PASS [get before expiry]
PASS [expired after ttl]
PASS [overwrite refreshes value+ttl]
PASS [no errors under concurrency]   # 16 threads x 50,000 ops
ALL TESTS PASSED
```

## Design & trade-offs

- **No size bound / LRU eviction.** This is a *TTL* cache, not an LRU cache. If you need a maximum size with eviction, that's a separate policy layer.
- **Sweep granularity.** An expired entry lives at most `ttl + sweepInterval` before *active* removal, though `get` never returns it once expired. Shorten the interval for tighter memory bounds, lengthen it to save CPU.
- **For production at scale,** consider [Caffeine](https://github.com/ben-manes/caffeine), which adds size-based eviction, refresh-ahead, and statistics. This implementation is ideal when you want zero dependencies or a clear, auditable design.

## License

MIT
