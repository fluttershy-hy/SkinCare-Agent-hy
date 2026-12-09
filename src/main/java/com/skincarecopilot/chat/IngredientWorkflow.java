package com.skincarecopilot.chat;

import com.skincarecopilot.ingredient.*;
import com.skincarecopilot.workflow.*;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** 直接粘贴成分表入口也复用相同分析节点，最终回复与原会话状态一起提交。 */
@Service
public class IngredientWorkflow {
    private static final class Execution implements com.skincarecopilot.workflow.DagDiagnostics {
        final String runId = UUID.randomUUID().toString();
        public String workflowVersion() { return "ingredient-dag-v1"; }
        public String branch() { return "INGREDIENT"; }
        final IngredientRequest request;
        final String sessionId;
        final IngredientService.Work work;
        ChatService.SessionState state;
        Execution(IngredientRequest request, String sessionId, IngredientService.Work work) {
            this.request = request;
            this.sessionId = sessionId;
            this.work = work;
        }
    }
    private final IngredientService ingredients;
    private final ConversationStore conversations;
    private final ConversationLocks locks;
    private final DagGraph<Execution> graph;
    public IngredientWorkflow(IngredientService ingredients, ConversationStore conversations, ConversationLocks locks) {
        this.ingredients = ingredients;
        this.conversations = conversations;
        this.locks = locks;
        var builder = DagGraph.<Execution>builder();
        builder.node("session.restore", c -> {
            if (c.sessionId != null) c.state = conversations.state(c.request.userId(), c.sessionId);
        });
        ingredients.defineNodes(builder, c -> c.work);
        builder.node("response.save", this::save)
                .edge("session.restore", "ingredient.prepare").edge("ingredient.finish", "response.save");
        graph = builder.build("session.restore");
    }
    public IngredientResponse analyze(IngredientRequest request, String sessionId) {
        if (request == null) throw new IllegalArgumentException("请求不能为空");
        if (sessionId != null && !sessionId.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("会话 ID 无效");
        var c = new Execution(request, sessionId, ingredients.work(request));
        c.work.traceId = c.runId;
        var id = new ConversationId(request.userId(), sessionId == null ? UUID.randomUUID().toString() : sessionId);
        return locks.within(id, () -> {
            new DagExecutor().execute(graph, c, c.runId);
            var metrics = c.work.metrics.snapshot();
            org.slf4j.LoggerFactory.getLogger(IngredientWorkflow.class).info(
                    "dag request traceId={} workflowVersion={} branch=INGREDIENT modelCalls={} toolCalls={} corrections={} inputTokens={} outputTokens={} usageComplete={} degraded={}",
                    c.runId, c.workflowVersion(), metrics.modelCalls(), metrics.toolCalls(), metrics.corrections(),
                    metrics.inputTokens(), metrics.outputTokens(), metrics.usageComplete(), c.work.invalidOutput());
            return c.work.result();
        });
    }
    private void save(Execution c) {
        if (c.sessionId == null) return;
        var result = c.work.result();
        var sources = result.sources().stream().map(s -> new ChatResponse.Source(s.url(), s.publisher(), s.title(), s.section(), s.url(), s.verifiedOn(), "")).toList();
        conversations.saveTurn(c.request.userId(), c.sessionId, "ingredients",
                c.request.question(), new ChatResponse(result.answer(), null, sources), c.state, null);
    }
}
