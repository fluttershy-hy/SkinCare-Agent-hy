package com.skincarecopilot.context;

import java.util.List;
import java.util.Map;

/** Historical data, never an authoritative profile, current requirement, or reusable product proof. */
public record ConversationSummary(long version,long coveredThrough,List<Statement> userStatements,
                                  Map<String,List<Quote>> sections) {
    public record Statement(long turnId,String text){}
    public record Quote(long turnId,String role,String text){}
    public record Candidate(long expectedVersion,long expectedCoveredThrough,ConversationSummary value){}
    public static final List<String> FIELDS=List.of("goals","constraints","candidates","corrections",
            "conclusions","changes","unknowns","position","nextActions");
}
