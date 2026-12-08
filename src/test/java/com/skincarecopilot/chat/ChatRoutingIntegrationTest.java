package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.knowledge.KnowledgeChunk;
import com.skincarecopilot.knowledge.KnowledgeEntry;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.profile.ProfileService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ChatRoutingIntegrationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final KnowledgeEntry source = new KnowledgeEntry("aad-demo", "AAD", "Verified demo title",
            "https://www.aad.org/example", "section", "2026-10-24", "Original excerpt", "玫瑰痤疮诱因因人而异。");

    @Test
    void retrievalContextAndRealSourcesReachTheResponse() throws Exception {
        AtomicReference<JsonNode> requestBody = new AtomicReference<>();
        HttpServer server = fakeModel(requestBody);
        try {
            KnowledgeService knowledge = mock(KnowledgeService.class);
            var hit = new KnowledgeService.SearchHit(.9,
                    new KnowledgeChunk("aad-demo:0", "aad-demo", 0, source.text().length(), source.text(), source));
            when(knowledge.search(anyString(), eq(3))).thenReturn(
                    new KnowledgeService.SearchResult("question", KnowledgeService.MODEL, .75, List.of(hit)));
            ChatService service = new ChatService("fake-key", endpoint(server), "fake-model",
                    mock(ProfileService.class), new ChatMemoryRegistry(), knowledge, new ChatRouter(), new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter());
            ChatResponse response = service.replyWithSources("demo-user", "session-1", "玫瑰痤疮有什么诱因");
            assertEquals(ChatRoute.KNOWLEDGE, response.route());
            assertEquals("测试回答", response.answer());
            assertTrue(response.quickReplies().isEmpty());
            assertTrue(requestBody.get().toString().contains("追问统一由 Java 排查流程负责"));
            assertEquals("aad-demo", response.sources().get(0).id());
            assertEquals("Original excerpt", response.sources().get(0).excerpt());
            assertTrue(requestBody.get().toString().contains(source.text()));
            assertTrue(requestBody.get().toString().contains("只使用真正相关的片段"));
            ChatResponse followUp = service.replyWithSources("demo-user", "session-1", "请结合我的情况给点建议");
            assertEquals(ChatRoute.COMBINED, followUp.route());
            assertFalse(followUp.sources().isEmpty());
            verify(knowledge).search(eq("玫瑰痤疮有什么诱因。请结合我的情况给点建议"), eq(3));
            // A different conversation never inherits the previous question or sources.
            assertThrows(ModelNotConfiguredException.class, () -> new ChatService("", endpoint(server),
                    "fake-model", mock(ProfileService.class), new ChatMemoryRegistry(), knowledge,
                    new ChatRouter(), new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter()).replyWithSources("demo-user", "session-2", "请结合我的情况给点建议"));
        } finally { server.stop(0); }
    }

    @Test
    void noEvidenceStopsBeforeModelEvenWhenNoKeyIsConfigured() {
        KnowledgeService knowledge = mock(KnowledgeService.class);
        when(knowledge.search(anyString(), eq(3))).thenReturn(
                new KnowledgeService.SearchResult("question", KnowledgeService.MODEL, .75, List.of()));
        ChatService service = new ChatService("", "http://127.0.0.1:1/v1", "fake-model",
                mock(ProfileService.class), new ChatMemoryRegistry(), knowledge, new ChatRouter(), new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter());
        ChatResponse response = service.replyWithSources("demo-user", "session-1", "烟酰胺能祛痘吗");
        assertEquals(ChatRoute.KNOWLEDGE, response.route());
        assertTrue(response.answer().contains("资料不足"));
        assertTrue(response.sources().isEmpty());
        verify(knowledge).search(anyString(), eq(3));
    }

    @Test
    void consultationWithoutEvidenceEndsWithoutFixedActions() {
        KnowledgeService knowledge = mock(KnowledgeService.class);
        when(knowledge.search(anyString(), eq(3))).thenReturn(
                new KnowledgeService.SearchResult("question", KnowledgeService.MODEL, .75, List.of()));
        ChatService service = new ChatService("", "http://127.0.0.1:1/v1", "fake-model",
                mock(ProfileService.class), new ChatMemoryRegistry(), knowledge, new ChatRouter(),
                new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter());
        service.replyWithSources("demo-user", "observe", "脸颊泛红刺痛");
        service.replyWithSources("demo-user", "observe", "换了新护肤品");
        ChatResponse result = service.replyWithSources("demo-user", "observe", "偏干或敏感");
        assertTrue(result.answer().contains("资料不足"));
        assertTrue(result.quickReplies().isEmpty());
        assertFalse(result.answer().contains("需要我"));
        assertFalse(result.answer().contains("继续排查"));
        assertTrue(result.sources().isEmpty());
        var next = service.replyWithSources("demo-user", "observe", "继续排查");
        assertTrue(next.answer().contains("多久出现"));
        assertFalse(next.answer().contains("部位"));
        var complete = service.replyWithSources("demo-user", "observe", "隔了一段时间");
        assertTrue(complete.quickReplies().isEmpty());
        assertFalse(complete.answer().contains("？"));
    }

    @Test
    void consultationUsesStoredProfileAndAsksForAreaBeforeOtherSlots() {
        ProfileService profiles = mock(ProfileService.class);
        when(profiles.find("demo-user")).thenReturn(java.util.Optional.of(
                new com.skincarecopilot.profile.Profile("demo-user", "干皮 敏感肌", List.of("香精"))));
        KnowledgeService knowledge = mock(KnowledgeService.class);
        when(knowledge.search(anyString(), eq(3))).thenReturn(
                new KnowledgeService.SearchResult("question", KnowledgeService.MODEL, .75, List.of()));
        ChatService service = new ChatService("", "http://127.0.0.1:1/v1", "fake-model", profiles,
                new ChatMemoryRegistry(), knowledge, new ChatRouter(), new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter());
        assertTrue(service.replyWithSources("demo-user", "s1", "皮肤为什么经常泛红").answer().contains("部位"));
        assertTrue(service.replyWithSources("demo-user", "s1", "脸颊").answer().contains("更换护肤品"));
        ChatResponse afterTrigger = service.replyWithSources("demo-user", "s1", "换了新护肤品");
        assertTrue(afterTrigger.answer().contains("刺痛"));
        assertFalse(afterTrigger.answer().contains("肤质"));
        assertTrue(service.replyWithSources("demo-user", "s1", "刺痛或瘙痒").answer().contains("资料不足"));
        verify(profiles, never()).saveConfirmed(anyString(), any());
    }

    @Test
    void exerciseFollowupKeepsEarlierAnswersWhenEvidenceIsMissing() {
        ProfileService profiles = mock(ProfileService.class);
        when(profiles.find("demo-user")).thenReturn(java.util.Optional.of(
                new com.skincarecopilot.profile.Profile("demo-user", "干皮 敏感肌", List.of())));
        KnowledgeService knowledge = mock(KnowledgeService.class);
        when(knowledge.search(anyString(), eq(3))).thenReturn(
                new KnowledgeService.SearchResult("question", KnowledgeService.MODEL, .75, List.of()));
        ChatService service = new ChatService("", "http://127.0.0.1:1/v1", "fake-model", profiles,
                new ChatMemoryRegistry(), knowledge, new ChatRouter(), new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter());
        assertTrue(service.replyWithSources("demo-user", "exercise", "为什么运动后皮肤泛红刺痛").answer().contains("部位"));
        assertTrue(service.replyWithSources("demo-user", "exercise", "脸颊").answer().contains("多久"));
        assertTrue(service.replyWithSources("demo-user", "exercise", "30分钟内缓解").answer().contains("凸起"));
        var result = service.replyWithSources("demo-user", "exercise", "没有凸起");
        assertTrue(result.quickReplies().isEmpty());
        assertTrue(service.replyWithSources("demo-user", "exercise", "继续排查").answer().contains("热水澡"));
        service.replyWithSources("demo-user", "exercise", "也会出现");
        var query = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(knowledge, times(2)).search(query.capture(), eq(3));
        assertTrue(query.getAllValues().get(1).contains("30分钟内缓解"));
        assertTrue(query.getAllValues().get(1).contains("没有凸起"));
        assertTrue(query.getAllValues().get(1).contains("遇热时是否有类似不适：也会出现"));
    }

    private HttpServer fakeModel(AtomicReference<JsonNode> requestBody) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestBody.set(json.readTree(exchange.getRequestBody()));
            byte[] body = json.writeValueAsBytes(new Completion("fake-1", "chat.completion", 1, "fake-model",
                    List.of(new Choice(0, new Message("assistant", "测试回答"), "stop")), new Usage(1, 1, 2)));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }

    private String endpoint(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private record Completion(String id, String object, long created, String model, List<Choice> choices, Usage usage) {}
    private record Choice(int index, Message message, String finish_reason) {}
    private record Message(String role, String content) {}
    private record Usage(int prompt_tokens, int completion_tokens, int total_tokens) {}
}
