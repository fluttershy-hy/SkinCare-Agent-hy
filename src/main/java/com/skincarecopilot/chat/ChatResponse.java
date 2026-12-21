package com.skincarecopilot.chat;

import java.util.List;

public record ChatResponse(String answer, ChatRoute route, List<Source> sources, List<String> quickReplies, ProductCandidate productCandidate, com.skincarecopilot.recommendation.Recommendation.Report recommendation) {
    public ChatResponse(String answer, ChatRoute route, List<Source> sources, List<String> quickReplies, ProductCandidate productCandidate) { this(answer, route, sources, quickReplies, productCandidate, null); }
    public ChatResponse(String answer, ChatRoute route, List<Source> sources, List<String> quickReplies) { this(answer, route, sources, quickReplies, null); }
    public ChatResponse(String answer, ChatRoute route, List<Source> sources) { this(answer, route, sources, List.of()); }
    public ChatResponse(String answer) {
        this(answer, null, List.of(), List.of());
    }

    public record Source(String id, String publisher, String title, String section, String url,
                         String verifiedOn, String excerpt) {
    }
    public record ProductCandidate(String name, List<String> ingredients, String sourceUrl, String market, String version) { }
}
