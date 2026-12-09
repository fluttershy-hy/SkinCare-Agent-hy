package com.skincarecopilot.workflow;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RequestModelMetricsTest {
    @Test void nestedScopesRestoreAndRemoveTheRequestBinding() {
        var first = new CallMetrics();
        var second = new CallMetrics();
        RequestModelMetrics.within(first, () -> {
            RequestModelMetrics.LISTENER.onRequest(null);
            RequestModelMetrics.within(second, () -> { RequestModelMetrics.LISTENER.onRequest(null); return null; });
            RequestModelMetrics.LISTENER.onRequest(null);
            return null;
        });
        RequestModelMetrics.LISTENER.onRequest(null);
        assertEquals(2, first.snapshot().modelCalls());
        assertEquals(1, second.snapshot().modelCalls());
        assertFalse(first.snapshot().usageComplete());
    }

    @Test void simultaneousRequestsDoNotMixTheirCallCounters() throws Exception {
        var pool = Executors.newFixedThreadPool(10);
        try {
            List<Callable<CallMetrics.Snapshot>> tasks = new ArrayList<>();
            for (int i = 0; i < 50; i++) tasks.add(() -> {
                var metrics = new CallMetrics();
                return RequestModelMetrics.within(metrics, () -> {
                    for (int n = 0; n < 3; n++) RequestModelMetrics.LISTENER.onRequest(null);
                    return metrics.snapshot();
                });
            });
            for (var result : pool.invokeAll(tasks)) assertEquals(3, result.get().modelCalls());
        } finally { pool.shutdownNow(); }
    }
}
