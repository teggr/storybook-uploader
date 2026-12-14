package io.github.teggr.storybook.utils.jobs.internal;

import io.github.teggr.storybook.utils.Values;
import io.github.teggr.storybook.utils.jobs.Job;
import io.github.teggr.storybook.utils.jobs.JobRecovery;
import io.github.teggr.storybook.utils.jobs.Jobs;
import io.github.teggr.storybook.utils.jobs.Protocol;
import io.github.teggr.storybook.utils.problems.Problem;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

@Service
class JobsService implements Jobs, AutoCloseable {
    private final JobStore store;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Map<String, Object> active;
    private Job running;
    private long lastSaved;
    private boolean closed;

    JobsService(JobStore store, JobRecovery recovery) throws Exception {
        this.store = store;
        for (var job : jobs()) {
            if (!Protocol.terminal(Values.text(job, "stage"))) {
                job.put("stage", "INTERRUPTED");
                job.put("error", recovery.interruptionMessage(job));
                job.put("percent", -1);
                store.saveJob(job);
            }
        }
    }

    @Override
    public synchronized boolean busy() {
        return active != null;
    }

    @Override
    public synchronized Map<String, Object> start(Job job) throws Exception {
        if (busy()) throw new Problem(409, "Another audio job is active. Wait for it to finish.");
        if (closed) throw new IllegalStateException("Job service is closed.");
        job.validate();
        Map<String, Object> record = new LinkedHashMap<>(job.metadata());
        record.put("id", UUID.randomUUID().toString());
        record.put("stage", "QUEUED");
        record.put("percent", -1);
        record.put("created", Instant.now().toString());
        record.put("error", "");
        store.saveJob(record);
        active = record;
        running = job;
        executor.submit(() -> execute(job));
        return new LinkedHashMap<>(record);
    }

    private void execute(Job job) {
        try {
            job.execute(new Job.Context() {
                @Override public void update(String stage, int percent) {
                    JobsService.this.update(stage, percent);
                }
                @Override public void put(String key, Object value) throws Exception {
                    synchronized (JobsService.this) {
                        active.put(key, value);
                        store.saveJob(active);
                    }
                }
            });
            update("COMPLETE", 100);
        } catch (Exception e) {
            System.err.println("Job failed: " + e.getClass().getSimpleName());
            synchronized (this) {
                String stage = Values.text(active, "stage");
                active.put("error", e instanceof JobStore.Failure
                        ? "The operation failed. Check the backend log." : job.failureMessage(e, stage));
            }
            try {
                update("FAILED", -1);
            } catch (RuntimeException failure) {
                System.err.println("Could not persist failed job status: " + failure.getMessage());
            }
        } finally {
            synchronized (this) {
                active = null;
                running = null;
            }
        }
    }

    private synchronized void update(String stage, int percent) {
        boolean changed = !stage.equals(active.get("stage"));
        active.put("stage", stage);
        active.put("percent", percent);
        long now = System.currentTimeMillis();
        if (changed || now - lastSaved > 500) {
            active.put("updated", Instant.now().toString());
            try {
                store.saveJob(active);
                lastSaved = now;
            } catch (Exception e) {
                throw new IllegalStateException("Could not persist job status", e);
            }
        }
    }

    @Override
    public synchronized List<Map<String, Object>> list() throws Exception {
        List<Map<String, Object>> result = jobs();
        if (active != null) {
            result.removeIf(job -> Objects.equals(job.get("id"), active.get("id")));
            result.add(0, new LinkedHashMap<>(active));
        }
        return result;
    }

    private List<Map<String, Object>> jobs() throws Exception {
        List<Map<String, Object>> result = new ArrayList<>();
        for (JobStore.StoredJob job : store.jobs().stream().limit(50).toList()) result.add(job.job());
        return result;
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            if (running != null) running.cancel();
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS))
                System.err.println("Job worker did not stop within 10 seconds.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
