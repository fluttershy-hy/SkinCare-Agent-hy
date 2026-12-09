package com.skincarecopilot.workflow;

import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 顺序执行。定时器只中断当前节点，不在后台执行业务；网络客户端同时使用自身超时。 */
public final class DagExecutor {
    private static final Logger log = LoggerFactory.getLogger(DagExecutor.class);
    private static final java.util.concurrent.ScheduledThreadPoolExecutor TIMER =
            new java.util.concurrent.ScheduledThreadPoolExecutor(1, task -> {
                Thread thread = new Thread(task, "dag-deadline");
                thread.setDaemon(true);
                return thread;
            });
    static { TIMER.setRemoveOnCancelPolicy(true); }
    public enum Status { RUNNING, SUCCEEDED, SKIPPED, FAILED, TIMED_OUT }
    public record Trace(String node, Status status, long elapsedMs, String errorType, String skipReason) { }
    public record Result(List<Trace> traces) { }

    public <C> Result execute(DagGraph<C> graph, C context, String runId) {
        String version = context instanceof DagDiagnostics diagnostic ? diagnostic.workflowVersion() : "service-dag-v1";
        List<Trace> traces = new ArrayList<>();
        Set<String> activated = new HashSet<>();
        activated.add(graph.entry());
        for (String id : graph.order()) {
            var node = graph.nodes().get(id);
            Status status = Status.SKIPPED;
            Exception failure = null;
            long start = System.nanoTime();
            if (activated.contains(id)) {
                log.debug("dag traceId={} workflowVersion={} node={} status=RUNNING", runId, version, id);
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
            String skipReason = status == Status.SKIPPED ? "NO_SELECTED_INCOMING_EDGE" : "";
            traces.add(new Trace(id, status, elapsed, failure == null ? "" : failure.getClass().getSimpleName(), skipReason));
            log.debug("dag traceId={} workflowVersion={} node={} status={} elapsedMs={} skipReason={} branch={}",
                    runId, version, id, status, elapsed, skipReason,
                    context instanceof DagDiagnostics diagnostic ? diagnostic.branch() : "SERVICE");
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
        log.info("dag traceId={} workflowVersion={} branch={} nodes={}", runId, version,
                context instanceof DagDiagnostics diagnostic ? diagnostic.branch() : "SERVICE", traces);
        return new Result(List.copyOf(traces));
    }
}
