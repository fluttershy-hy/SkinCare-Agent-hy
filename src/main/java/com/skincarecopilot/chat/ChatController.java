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
        return ResponseEntity.ok().header("X-Workflow-Id", execution.runId()).body(execution.response());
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
