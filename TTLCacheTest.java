import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public class TTLCacheTest {
    public static void main(String[] args) throws Exception {
        try (TTLCache<String, Integer> cache = new TTLCache<>()) {

            // 1. Basic put/get
            cache.put("a", 1, 200, TimeUnit.MILLISECONDS);
            assertEq(cache.get("a").orElse(null), 1, "get before expiry");

            // 2. TTL expiry (passive)
            Thread.sleep(250);
            assertEq(cache.get("a").isPresent(), false, "expired after ttl");

            // 3. Overwrite refreshes TTL
            cache.put("b", 10, 100, TimeUnit.MILLISECONDS);
            cache.put("b", 20, 500, TimeUnit.MILLISECONDS);
            Thread.sleep(150);
            assertEq(cache.get("b").orElse(null), 20, "overwrite refreshes value+ttl");

            // 4. Concurrency: many threads hammering the cache without exceptions
            final int threads = 16, ops = 50_000;
            final CountDownLatch start = new CountDownLatch(1);
            final AtomicInteger errors = new AtomicInteger();
            Thread[] pool = new Thread[threads];
            for (int t = 0; t < threads; t++) {
                final int id = t;
                pool[t] = new Thread(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < ops; i++) {
                            String k = "k" + ((id + i) % 100);
                            cache.put(k, i, 50, TimeUnit.MILLISECONDS);
                            cache.get(k);
                        }
                    } catch (Throwable e) {
                        errors.incrementAndGet();
                    }
                });
                pool[t].start();
            }
            start.countDown();
            for (Thread th : pool) th.join();
            assertEq(errors.get(), 0, "no errors under concurrency");

            System.out.println("ALL TESTS PASSED");
        }
    }

    static void assertEq(Object actual, Object expected, String name) {
        if (actual == null ? expected != null : !actual.equals(expected)) {
            throw new AssertionError("FAIL [" + name + "] expected=" + expected + " actual=" + actual);
        }
        System.out.println("PASS [" + name + "]");
    }
}
