package com.skincarecopilot.workflow;

import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;

/** 不可变图定义。边条件在前驱完成时求值，汇合节点等待所有前驱终结。 */
public final class DagGraph<C> {
    public record Node<C>(String id, DagNode<C> action, Duration timeout) { }
    public record Edge<C>(String from, String to, Predicate<C> condition, boolean failure) { }
    private final Map<String, Node<C>> nodes;
    private final List<Edge<C>> edges;
    private final List<String> order;
    private final String entry;

    private DagGraph(Builder<C> builder, String entry) {
        this.nodes = Collections.unmodifiableMap(new LinkedHashMap<>(builder.nodes));
        this.edges = List.copyOf(builder.edges);
        this.entry = entry;
        if (!nodes.containsKey(entry)) throw new IllegalArgumentException("Missing entry " + entry);
        Map<String, Integer> degree = new LinkedHashMap<>();
        nodes.keySet().forEach(id -> degree.put(id, 0));
        Set<String> pairs = new HashSet<>();
        for (var edge : edges) {
            if (!nodes.containsKey(edge.from()) || !nodes.containsKey(edge.to()))
                throw new IllegalArgumentException("Unknown edge endpoint");
            if (!pairs.add(edge.from() + "->" + edge.to() + ":" + edge.failure()))
                throw new IllegalArgumentException("Duplicate edge");
            degree.compute(edge.to(), (id, count) -> count + 1);
        }
        if (degree.get(entry) != 0) throw new IllegalArgumentException("Entry has predecessors");
        var ready = new ArrayDeque<String>();
        degree.forEach((id, count) -> { if (count == 0) ready.add(id); });
        List<String> sorted = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.remove();
            sorted.add(id);
            for (var edge : edges) if (edge.from().equals(id)
                    && degree.compute(edge.to(), (key, count) -> count - 1) == 0) ready.add(edge.to());
        }
        if (sorted.size() != nodes.size()) throw new IllegalArgumentException("Cycle in DAG");
        Set<String> reachable = new HashSet<>();
        reachable.add(entry);
        for (String id : sorted) if (reachable.contains(id))
            edges.stream().filter(e -> e.from().equals(id)).forEach(e -> reachable.add(e.to()));
        if (reachable.size() != nodes.size()) throw new IllegalArgumentException("Unreachable node");
        order = List.copyOf(sorted);
    }
    public Map<String, Node<C>> nodes() { return nodes; }
    public List<Edge<C>> edges() { return edges; }
    public List<String> order() { return order; }
    public String entry() { return entry; }

    public static <C> Builder<C> builder() { return new Builder<>(); }
    public static final class Builder<C> {
        private final Map<String, Node<C>> nodes = new LinkedHashMap<>();
        private final List<Edge<C>> edges = new ArrayList<>();
        public Builder<C> node(String id, DagNode<C> action) { return node(id, action, Duration.ofSeconds(60)); }
        public Builder<C> node(String id, DagNode<C> action, Duration timeout) {
            if (id == null || id.isBlank() || action == null || timeout.isNegative() || timeout.isZero())
                throw new IllegalArgumentException("Invalid node");
            if (nodes.putIfAbsent(id, new Node<>(id, action, timeout)) != null)
                throw new IllegalArgumentException("Duplicate node " + id);
            return this;
        }
        public Builder<C> edge(String from, String to) { return when(from, to, c -> true); }
        public Builder<C> when(String from, String to, Predicate<C> condition) {
            edges.add(new Edge<>(from, to, Objects.requireNonNull(condition), false)); return this;
        }
        public Builder<C> onFailure(String from, String to) {
            return onFailure(from, to, c -> true);
        }
        public Builder<C> onFailure(String from, String to, Predicate<C> condition) {
            edges.add(new Edge<>(from, to, Objects.requireNonNull(condition), true)); return this;
        }
        public DagGraph<C> build(String entry) { return new DagGraph<>(this, entry); }
    }
}
