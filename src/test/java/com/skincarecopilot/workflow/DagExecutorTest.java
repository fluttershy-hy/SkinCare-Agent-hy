package com.skincarecopilot.workflow;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DagExecutorTest {
    @Test void validatesCyclesDuplicatesEndpointsAndDisconnectedNodes() {
        assertThrows(IllegalArgumentException.class, () -> DagGraph.<List<String>>builder()
                .node("a", c -> {}).node("a", c -> {}));
        assertThrows(IllegalArgumentException.class, () -> DagGraph.<List<String>>builder()
                .node("a", c -> {}).node("b", c -> {}).edge("a", "b").edge("b", "a").build("a"));
        assertThrows(IllegalArgumentException.class, () -> DagGraph.<List<String>>builder()
                .node("a", c -> {}).edge("a", "missing").build("a"));
        assertThrows(IllegalArgumentException.class, () -> DagGraph.<List<String>>builder()
                .node("a", c -> {}).node("disconnected", c -> {}).build("a"));
    }

    @Test void skipsUnchosenDescendantsAndJoinsExactlyOnceInGraphOrder() {
        var graph = DagGraph.<List<String>>builder()
                .node("join", c -> c.add("join"))
                .node("rightChild", c -> c.add("bad"))
                .node("left", c -> c.add("left"))
                .node("right", c -> c.add("bad"))
                .node("start", c -> c.add("start"))
                .when("start", "left", c -> true).when("start", "right", c -> false)
                .edge("right", "rightChild").edge("rightChild", "join").edge("left", "join")
                .build("start");
        List<String> calls = new ArrayList<>();
        var result = new DagExecutor().execute(graph, calls, "join-test");
        assertEquals(List.of("start", "left", "join"), calls);
        assertEquals(DagExecutor.Status.SKIPPED, result.traces().stream().filter(t -> t.node().equals("rightChild")).findFirst().orElseThrow().status());
    }

    @Test void timeoutInterruptsNodeAndRunsOnlyForwardFallback() {
        AtomicInteger commits = new AtomicInteger();
        var graph = DagGraph.<List<String>>builder()
                .node("slow", c -> { Thread.sleep(5000); c.add("late"); }, Duration.ofMillis(20))
                .node("success", c -> c.add("bad"))
                .node("fallback", c -> c.add("fallback"))
                .node("save", c -> commits.incrementAndGet())
                .edge("slow", "success").onFailure("slow", "fallback")
                .edge("success", "save").edge("fallback", "save").build("slow");
        List<String> calls = new ArrayList<>();
        var result = new DagExecutor().execute(graph, calls, "timeout-test");
        assertEquals(DagExecutor.Status.TIMED_OUT, result.traces().get(0).status());
        assertTrue(result.traces().get(0).elapsedMs() < 2000);
        assertEquals(List.of("fallback"), calls);
        assertEquals(1, commits.get());
        assertFalse(Thread.currentThread().isInterrupted());
    }
}
