package com.skincarecopilot.acne;

import com.skincarecopilot.chat.ChatResponse;
import com.skincarecopilot.chat.ConversationStore;
import java.io.IOException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/acne")
public class AcnePhotoController {
    private final AcnePhotoService service;
    private final ConversationStore conversations;
    public AcnePhotoController(AcnePhotoService service, ConversationStore conversations) { this.service=service; this.conversations=conversations; }
    @GetMapping("/status")
    public java.util.Map<String, Boolean> status() { return java.util.Map.of("configured", service.configured()); }
    @PostMapping(value="/analyze",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ChatResponse analyze(@RequestParam String userId, @RequestParam String sessionId, @RequestParam(required=false) String question,
                                @RequestParam MultipartFile image) throws Exception {
        if (image.isEmpty() || image.getSize()>5L*1024*1024) throw new IllegalArgumentException("请上传不超过 5 MiB 的 JPEG 或 PNG 图片。");
        byte[] bytes = image.getBytes();
        com.skincarecopilot.profile.ProfileService.validateUserId(userId);
        if (sessionId == null || !sessionId.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("会话 ID 无效。");
        if (question != null && question.length() > 500) throw new IllegalArgumentException("问题不能超过 500 字");
        AcnePhotoService.validateImage(bytes);
        long id = conversations.savePhoto(userId, sessionId, question == null || question.isBlank() ? "请帮我看看照片中的痘痘表现。" : question, new ChatResponse("图片已保存，等待分析结果。"), bytes);
        try {
            ChatResponse response = service.analyze(userId,sessionId,question,bytes);
            conversations.updatePhotoResponse(userId,sessionId,id,response);
            return response;
        } catch (Exception e) {
            conversations.updatePhotoResponse(userId,sessionId,id,new ChatResponse("图片已保存，本次分析未完成，请稍后重试。"));
            throw e;
        }
    }
    @GetMapping("/photo/{turnId}")
    public ResponseEntity<byte[]> photo(@PathVariable long turnId, @RequestParam String userId, @RequestParam String sessionId) {
        return conversations.photo(userId, sessionId, turnId)
                .map(p -> ResponseEntity.ok().contentType(MediaType.parseMediaType(p.mediaType())).cacheControl(CacheControl.noStore()).body(p.bytes()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Error> badRequest(RuntimeException e) { return ResponseEntity.badRequest().body(new Error(e.getMessage())); }
    @ExceptionHandler({IOException.class, InterruptedException.class})
    public ResponseEntity<Error> upstream(Exception e) { if(e instanceof InterruptedException) Thread.currentThread().interrupt(); return ResponseEntity.status(502).body(new Error("图片分析服务暂时不可用，请稍后重试。")); }
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Error> tooLarge() { return ResponseEntity.status(413).body(new Error("图片超过 5 MiB，请压缩后重试。")); }
    public record Error(String error) { }
}
