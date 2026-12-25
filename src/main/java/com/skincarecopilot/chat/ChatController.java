package com.skincarecopilot.chat;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatWorkflow workflow;
    private final ConversationStore conversations;

    public ChatController(ChatWorkflow workflow, ConversationStore conversations) {
        this.workflow = workflow;
        this.conversations = conversations;
    }

    @PostMapping
    public ResponseEntity<ChatResponse> chat(@RequestBody ChatRequest request) {
        var execution = workflow.execute(request);
        var metrics = execution.metrics();
        return ResponseEntity.ok().header("X-Workflow-Id", execution.runId())
                .header("X-Workflow-Version", execution.workflowVersion())
                .header("X-Model-Calls", Integer.toString(metrics.modelCalls()))
                .header("X-Tool-Calls", Integer.toString(metrics.toolCalls()))
                .header("X-Correction-Count", Integer.toString(metrics.corrections()))
                .header("X-Input-Tokens", Integer.toString(metrics.inputTokens()))
                .header("X-Output-Tokens", Integer.toString(metrics.outputTokens()))
                .header("X-Usage-Complete", Boolean.toString(metrics.usageComplete()))
                .header("X-Workflow-Degraded", Boolean.toString(execution.degraded()))
                .body(execution.response());
    }

    @org.springframework.web.bind.annotation.GetMapping("/sessions")
    public List<ConversationStore.Session> sessions(@org.springframework.web.bind.annotation.RequestParam String userId) {
        return conversations.sessions(userId);
    }

    @org.springframework.web.bind.annotation.GetMapping("/history")
    public List<ConversationStore.Turn> history(@org.springframework.web.bind.annotation.RequestParam String userId,
                                                 @org.springframework.web.bind.annotation.RequestParam String sessionId) {
        return conversations.find(userId, sessionId);
    }

    @ExceptionHandler(com.skincarecopilot.preference.PreferenceConflictException.class)
    public ResponseEntity<ChatResponse> preferenceChanged(com.skincarecopilot.preference.PreferenceConflictException exception){
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ChatResponse(exception.getReason()));
    }

    @ExceptionHandler(ModelNotConfiguredException.class)
    public ResponseEntity<ChatResponse> missingKey(ModelNotConfiguredException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ChatResponse(exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ChatResponse> invalidProductInput(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ChatResponse(exception.getMessage()));
    }
}
