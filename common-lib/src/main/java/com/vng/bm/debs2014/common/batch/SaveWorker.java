package com.vng.bm.debs2014.common.batch;

import org.apache.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Periodically flushes buffered items in parallel every 15 seconds, matching original SaveWorker semantics.
 */
public abstract class SaveWorker<D> {

    private static final Logger LOG = Logger.getLogger(SaveWorker.class);
    private static final ScheduledExecutorService SCHEDULER = Executors.newScheduledThreadPool(4);
    private static final ExecutorService FLUSH_POOL = Executors.newFixedThreadPool(16);

    private final String name;
    private volatile ConcurrentHashMap<String, D> buffer = new ConcurrentHashMap<>();

    protected SaveWorker(String name) {
        this.name = name;
    }

    protected abstract long persist(D data);

    public void put(String key, D data) {
        buffer.put(key, data);
    }

    public void start(long initialDelay, long period, TimeUnit unit) {
        SCHEDULER.scheduleAtFixedRate(this::flush, initialDelay, period, unit);
    }

    public void flush() {
        ConcurrentHashMap<String, D> snapshot = buffer;
        if (snapshot.isEmpty()) {
            return;
        }
        buffer = new ConcurrentHashMap<>();

        List<Callable<Void>> tasks = new ArrayList<>(snapshot.size());
        for (D item : snapshot.values()) {
            tasks.add(() -> {
                try {
                    long affected = persist(item);
                    if (affected < 0) {
                        LOG.warn(name + " persist returned error status for item");
                    }
                } catch (Exception e) {
                    LOG.error(name + " persist failed: " + e.getMessage(), e);
                }
                return null;
            });
        }
        try {
            FLUSH_POOL.invokeAll(tasks);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error(name + " flush interrupted", e);
        }
    }
}
