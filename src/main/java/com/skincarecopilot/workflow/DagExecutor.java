package com.skincarecopilot.workflow;

import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 顺序执行。定时器只中断当前节点，不在后台执行业务；网络客户端同时使用自身超时。 */
public final class DagExecutor {
    private static final Logger log = LoggerFactory.getLogger(DagExecutor.class);
    private static final java.util.concurrent.ScheduledExecutorService TIMER =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "dag-deadline");
                thread.setDaemon(true);
                return thread;
            });
    public enum Status { RUNNING, SUCCEEDED, SKIPPED, FAILED, TIMED_OUT }
    public record Trace(String node, Status status, long elapsedMs, String errorType) { }
    public record Result(List<Trace> traces) { }

    public <C> Result execute(DagGraph<C> graph, C context, String runId) {
        List<Trace> traces = new ArrayList<>();
        Set<String> activated = new HashSet<>();
        activated.add(graph.entry());
        for (String id : graph.order()) {
            var node = graph.nodes().get(id);
            Status status = Status.SKIPPED;
            Exception failure = null;
            long start = System.nanoTime();
            if (activated.contains(id)) {
                log.info("dag run={} node={} status=RUNNING", runId, id);
                Thread owner = Thread.currentThread();
                Object gate = new Object();
                boolean[] active = {true};
                boolean[] expired = {false};
                var alarm = TIMER.schedule(() -> {
                    synchronized (gate) {
                        if (active[0]) {
                            expired[0] = true;
                            owner.interrupt();
                        }
                    }
                }, node.timeout().toNanos(), java.util.concurrent.TimeUnit.NANOSECONDS);
                try {
                    node.action().execute(context);
                    status = Status.SUCCEEDED;
                } catch (Exception exception) {
                    failure = exception;
                    status = exception instanceof java.net.http.HttpTimeoutException
                            || exception instanceof java.util.concurrent.TimeoutException ? Status.TIMED_OUT : Status.FAILED;
                } finally {
                    synchronized (gate) {
                        active[0] = false;
                        alarm.cancel(false);
                        if (expired[0] || System.nanoTime() - start > node.timeout().toNanos()) {
                            status = Status.TIMED_OUT;
                            if (expired[0]) Thread.interrupted();
                        }
                    }
                }
            }
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            traces.add(new Trace(id, status, elapsed, failure == null ? "" : failure.getClass().getSimpleName()));
            log.info("dag run={} node={} status={} elapsedMs={}", runId, id, status, elapsed);
            boolean failed = status == Status.FAILED || status == Status.TIMED_OUT;
            boolean recovered = false;
            for (var edge : graph.edges()) if (edge.from().equals(id)
                    && (status == Status.SUCCEEDED && !edge.failure() || failed && edge.failure())
                    && edge.condition().test(context)) {
                activated.add(edge.to());
                if (edge.failure()) recovered = true;
            }
            if (failed && !recovered) {
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("DAG node failed: " + id, failure);
            }
        }
        return new Result(List.copyOf(traces));
    }
}
