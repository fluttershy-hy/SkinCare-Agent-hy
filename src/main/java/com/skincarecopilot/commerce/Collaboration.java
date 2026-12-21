package com.skincarecopilot.commerce;

import java.util.List;
import java.util.Map;

public final class Collaboration {
    private Collaboration() { }
    public enum Status { SUCCESS, NEEDS_INPUT, NO_RESULTS, FAILED }
    public record Task(String taskId, String traceId, int requirementVersion, String role, String query,
            List<String> productIds, Map<String,String> conditions, String returns) { }
    public record Result(Task task, Status status, List<CatalogStore.Product> products, List<DemoCommerce.Quote> quotes,
            List<String> evidenceRefs, List<String> unconfirmed, int modelCalls, int toolCalls,
            long elapsedMs, int inputTokens, int outputTokens, boolean usageComplete) { }
    public record Report(String mode, int requirementVersion, List<Result> tasks,
            List<DemoCommerce.Quote> quotes, List<CatalogStore.Product> products, String narrative, int modelCalls, int toolCalls,
            int inputTokens, int outputTokens, boolean usageComplete, List<String> issues,
            List<DispatchPolicy.Decision> dispatches,List<ExpertHandoff.Transfer> handoffs) { }
}
