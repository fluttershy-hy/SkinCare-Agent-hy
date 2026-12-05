package com.skincarecopilot.ingredient;

import com.skincarecopilot.chat.ModelNotConfiguredException;
import com.skincarecopilot.chat.ConversationStore;
import com.skincarecopilot.chat.ChatResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ingredients")
public class IngredientController {
    private final IngredientService service;
    private final CreatorArticleService articles;
    private final ConversationStore conversations;
    public IngredientController(IngredientService service, CreatorArticleService articles, ConversationStore conversations) {
        this.service = service;
        this.articles = articles;
        this.conversations = conversations;
    }

    @org.springframework.web.bind.annotation.GetMapping("/articles")
    public java.util.List<CreatorArticleService.Article> articles() { return articles.catalog(); }

    @PostMapping("/analyze")
    public IngredientResponse analyze(@RequestBody IngredientRequest request,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String sessionId) {
        if (sessionId != null && !sessionId.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("会话 ID 无效");
        IngredientResponse result = service.analyze(request);
        if (sessionId != null) {
            var sources = result.sources().stream().map(s -> new ChatResponse.Source(s.url(), s.publisher(), s.title(), s.section(), s.url(), s.verifiedOn(), "")).toList();
            conversations.save(request.userId(), sessionId, "ingredients", request.question() == null ? "分析成分表" : request.question(), new ChatResponse(result.answer(), null, sources));
        }
        return result;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(ModelNotConfiguredException.class)
    ResponseEntity<Map<String, String>> noKey(ModelNotConfiguredException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Map<String, String>> modelError(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "模型分析结果无法校验，请稍后重试"));
    }
}
