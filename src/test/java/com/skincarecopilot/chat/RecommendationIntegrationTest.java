package com.skincarecopilot.chat;

import com.skincarecopilot.recommendation.*;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.product.*;
import com.skincarecopilot.profile.*;
import com.skincarecopilot.workflow.DagExecutor;
import java.util.*;
import java.time.Instant;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.skincarecopilot.recommendation.Recommendation.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:recommendation-tests;DB_CLOSE_DELAY=-1",
        "SKINCARE_LLM_API_KEY=", "SKINCARE_RERANK_AUTO=false"})
class RecommendationIntegrationTest {
    @Autowired ChatWorkflow workflow;
    @Autowired ConversationStore conversations;
    @Autowired ProfileService profiles;
    @Autowired RecommendationService service;
    @Autowired ChatService chat;
    static final com.sun.net.httpserver.HttpServer model;
    static {
        try {
            model = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            model.createContext("/v1/chat/completions", exchange -> {
                exchange.getRequestBody().readAllBytes();
                var json = new com.fasterxml.jackson.databind.ObjectMapper();
                var root = json.createObjectNode().put("id", "test").put("model", "test");
                var draft = json.createObjectNode().put("answer", "保湿是日常皮肤护理的一类目标。").putNull("nextQuestion");
                root.putArray("choices").addObject().put("index", 0).put("finish_reason", "stop")
                        .putObject("message").put("role", "assistant").put("content", json.writeValueAsString(draft));
                byte[] bytes = json.writeValueAsBytes(root);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
            });
            model.start();
        } catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
    }
    @org.springframework.test.context.DynamicPropertySource static void modelProperties(org.springframework.test.context.DynamicPropertyRegistry registry) {
        registry.add("SKINCARE_LLM_API_KEY", () -> "test-only");
        registry.add("SKINCARE_LLM_BASE_URL", () -> "http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
        registry.add("SKINCARE_LLM_MODEL", () -> "test");
    }
    @AfterAll static void stopModel() { model.stop(0); }
    @MockitoBean RecommendationCandidateSource source;
    @MockitoBean KnowledgeService knowledge;
    @MockitoBean OfficialIngredientService extractor;
    private String user;

    /** 全部商品都是固定测试数据，名称和价格不能作为真实商品资料。 */
    static Candidate candidate(String id, List<String> ingredients, Status full, String category, String market, String version) {
        return new Candidate(id, "测试数据-基础保湿" + category + id, "30ml（测试规格）", category, market, version,
                "https://example.com/test-product/" + id, Instant.now().toString(), ingredients, full,
                "USER_LABEL", "固定测试完整成分资料", null, null, false);
    }
    static Candidate cream(String id) { return candidate(id, List.of("水", "甘油"), Status.PASS, "面霜", "CN", "v1"); }
    @BeforeEach void setup() throws Exception {
        user = "r" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        when(knowledge.search(anyString(), anyInt())).thenReturn(new KnowledgeService.SearchResult("保湿", "test", .5, List.of()));
        when(source.find(eq(user), any(), any())).thenReturn(List.of(cream("a")));
    }
    ChatWorkflow.Execution ask(String message) { return workflow.execute(new ChatRequest(user, "s", message)); }

    @Test void normalRecommendationUsesDagAndSavesOnce() throws Exception {
        profiles.saveConfirmed(user, new ProfileUpdateRequest("干皮", List.of("香精"), true));
        var result = ask("我是干皮，想找基础保湿产品，避开香精");
        assertEquals(ChatRoute.RECOMMENDATION, result.response().route());
        assertEquals(Status.PASS, result.response().recommendation().results().get(0).status());
        assertEquals(0, result.metrics().modelCalls());
        for (String node : List.of("recommendation.prepare", "recommendation.acquire", "recommendation.verify", "recommendation.check", "recommendation.rank", "recommendation.generate", "recommendation.validate", "response.save"))
            assertTrue(result.traces().stream().anyMatch(t -> t.node().equals(node) && t.status() == DagExecutor.Status.SUCCEEDED), node);
        assertEquals(1, conversations.find(user, "s").size());
        assertEquals("干皮", result.response().recommendation().requirements().skinType());
    }
    @Test void aliasMatchCannotBeRecommendedAndDoesNotWriteProfile() throws Exception {
        profiles.saveConfirmed(user, new ProfileUpdateRequest("干皮", List.of("香精"), true));
        when(source.find(eq(user), any(), any())).thenReturn(List.of(candidate("bad", List.of("水", "Parfum"), Status.PASS, "面霜", null, null)));
        var result = ask("找保湿产品");
        assertEquals(Status.FAIL, result.response().recommendation().results().get(0).status());
        assertTrue(result.response().answer().contains("已排除"));
        assertFalse(result.response().answer().contains("当前资料支持符合"));
        assertEquals(List.of("香精"), profiles.find(user).orElseThrow().allergens());
    }
    @Test void incompleteFormulaAndUnknownPriceStayUnknown() throws Exception {
        when(source.find(eq(user), any(), any())).thenReturn(List.of(candidate("partial", List.of("水", "甘油"), Status.UNKNOWN, "面霜", null, null)));
        var result = ask("找保湿产品，避开香精，预算150元以内");
        var assessed = result.response().recommendation().results().get(0);
        assertEquals(Status.UNKNOWN, assessed.status());
        assertTrue(assessed.checks().stream().filter(c -> c.constraint().equals("预算") || c.constraint().startsWith("避开")).allMatch(c -> c.status() == Status.UNKNOWN));
        assertFalse(result.response().answer().contains("当前资料支持符合"));
        assertTrue(result.response().answer().contains("价格待核实"));
    }
    @Test void marketAndFormulaVersionMismatchAreRejected() {
        var request = new ChatRequest(user, "s", "找保湿产品", null, null, null, null, null, List.of(), false, "US", "v2");
        var result = workflow.execute(request);
        var checked = result.response().recommendation().results().get(0);
        assertEquals(Status.FAIL, checked.status());
        assertEquals(2, checked.checks().stream().filter(c -> c.status() == Status.FAIL).count());
    }
    @Test void sequentialUpdatesReuseEvidenceAndRecheckEveryConstraint() throws Exception {
        var transcript = new StringBuilder("固定测试商品，多轮实际执行结果\n");
        for (String input : List.of("找保湿产品", "避开香精", "预算150元以内")) {
            var result = ask(input);
            transcript.append("用户 ").append(input).append("\n助手 ").append(result.response().answer()).append("\n\n");
        }
        verify(source, times(1)).find(eq(user), any(), any());
        var previous = conversations.state(user, "s").recommendation();
        assertEquals(3, previous.requirements().revision());
        assertTrue(previous.requirements().avoid().contains("FRAGRANCE"));
        assertEquals(Status.UNKNOWN, previous.assessed().get(0).status());
        when(source.find(eq(user), any(), any())).thenReturn(List.of(cream("old"), candidate("serum", List.of("水", "甘油"), Status.PASS, "精华", "CN", "v1")));
        var result = ask("我已经有面霜，只需要精华");
        transcript.append("用户 我已经有面霜，只需要精华\n助手 ").append(result.response().answer());
        assertEquals("精华", result.response().recommendation().requirements().category());
        assertEquals(4, result.response().recommendation().requirements().revision());
        assertTrue(result.response().recommendation().results().stream().filter(a -> a.candidate().category().equals("面霜")).allMatch(a -> a.status() == Status.FAIL));
        verify(source, times(2)).find(eq(user), any(), any());
        assertTrue(profiles.find(user).isEmpty());
        assertEquals(4, conversations.find(user, "s").size());
        Files.createDirectories(Path.of("target/recommendation"));
        Files.writeString(Path.of("target/recommendation/multiturn.txt"), transcript);
    }
    @Test void sourceFailureAndTimeoutDegradeWithoutRepeatedSearch() throws Exception {
        when(source.find(eq(user), any(), any())).thenThrow(new java.net.http.HttpTimeoutException("test timeout"));
        var result = ask("找保湿产品");
        assertTrue(result.degraded());
        assertTrue(result.response().answer().contains("没有能作为符合条件推荐"));
        assertEquals(1, conversations.find(user, "s").size());
        verify(source, times(1)).find(eq(user), any(), any());
    }
    @Test void explicitConflictAsksOneQuestionAndRetainsConfirmedRestriction() throws Exception {
        profiles.saveConfirmed(user, new ProfileUpdateRequest("干皮", List.of("香精"), true));
        ask("找保湿产品");
        var conflict = ask("不用避开香精，推荐保湿产品");
        assertEquals(1, conflict.response().answer().chars().filter(c -> c == '？').count());
        assertEquals("recommendationConflict", conversations.state(user, "s").consultation().pendingField());
        var response = ask("继续按档案避开");
        assertNull(response.response().recommendation().requirements().conflict());
        assertTrue(response.response().recommendation().requirements().avoid().contains("FRAGRANCE"));
        assertEquals(List.of("香精"), profiles.find(user).orElseThrow().allergens());
    }
    @Test void missingGoalUsesExistingQuestionAndConceptDoesNotResetProgress() throws Exception {
        var first = ask("推荐护肤产品");
        assertEquals("recommendationGoal", conversations.state(user, "s").consultation().pendingField());
        verifyNoInteractions(source);
        assertFalse(service.handles("什么叫保湿", conversations.state(user, "s").recommendation(), "recommendationGoal"));
        var second = ask("保湿");
        assertEquals("基础保湿", second.response().recommendation().requirements().goal());
        assertFalse(second.response().recommendation().results().isEmpty());
        assertNull(conversations.state(user, "s").consultation().pendingField());
        assertEquals(2, conversations.find(user, "s").size());
    }
    @Test void preferencesAreNotHardExclusionsAndBudgetCurrencyMustBeClarified() {
        var first = ask("找保湿产品，喜欢无香精");
        assertTrue(first.response().recommendation().requirements().avoid().isEmpty());
        assertFalse(first.response().recommendation().requirements().preferences().isEmpty());
        var second = ask("预算150以内");
        assertEquals("recommendationCurrency", conversations.state(user, "s").consultation().pendingField());
        var third = ask("人民币");
        assertEquals("CNY", third.response().recommendation().requirements().currency());
    }
    @Test void clarificationMustNotRelabelOldCacheAsNewCategory() throws Exception {
        ask("找保湿面霜");
        ask("只需要精华，预算150以内");
        var state = conversations.state(user, "s").recommendation();
        assertTrue(state.searchKey().contains("面霜"));
        assertTrue(state.assessed().isEmpty());
        when(source.find(eq(user), any(), any())).thenReturn(List.of(candidate("serum", List.of("水", "甘油"), Status.PASS, "精华", null, null)));
        ask("人民币");
        verify(source, times(2)).find(eq(user), any(), any());
    }
    @Test void declinedCurrencyKeepsBudgetUnknownWithoutRepeatedQuestion() {
        ask("找保湿产品，预算150以内");
        var response = ask("不想说");
        assertFalse(response.response().answer().contains("？"));
        var next = ask("避开香精");
        assertFalse(next.response().answer().contains("？"));
        assertEquals(Status.UNKNOWN, next.response().recommendation().results().get(0).status());
        assertEquals("CNY", ask("人民币").response().recommendation().requirements().currency());
    }
    @Test void actualConceptTurnPreservesPendingRecommendationAndHistory() {
        ask("推荐护肤产品");
        var before = conversations.state(user, "s");
        var response = ask("什么叫保湿");
        assertFalse(response.response().answer().contains("？"));
        var after = conversations.state(user, "s");
        assertEquals(before.recommendation(), after.recommendation());
        assertEquals("recommendationGoal", after.consultation().pendingField());
        var result = ask("保湿");
        assertEquals(ChatRoute.RECOMMENDATION, result.response().route());
        assertNull(conversations.state(user, "s").consultation().pendingField());
    }
    @Test void restoreFromExistingSessionStateAndIsolateOtherSessions() throws Exception {
        ask("找保湿产品，避开香精");
        var saved = conversations.state(user, "s").recommendation();
        chat.restore(new ConversationId(user, "s"), null);
        var continued = ask("预算150元以内");
        assertTrue(continued.response().recommendation().reused());
        assertEquals(saved.candidates(), conversations.state(user, "s").recommendation().candidates());
        assertEquals(2, continued.response().recommendation().requirements().revision());
        verify(source, times(1)).find(eq(user), any(), any());
        assertNull(conversations.state(user, "other"));
    }
    @Test void timeoutDuringPageVerificationPreservesUnknownEvidence() throws Exception {
        when(source.find(eq(user), any(), any())).thenReturn(List.of(candidate("web", List.of(), Status.UNKNOWN, "面霜", null, null)));
        when(extractor.inspect(any(), anyString(), any())).thenThrow(new java.net.http.HttpTimeoutException("fixed timeout"));
        var result = ask("找保湿产品，避开香精");
        assertTrue(result.degraded());
        assertEquals(Status.UNKNOWN, result.response().recommendation().results().get(0).status());
        assertEquals(1, result.response().recommendation().verifications());
        verify(extractor, times(1)).inspect(any(), anyString(), any());
    }
    @Test void emptySourceReturnsNoInventedProduct() throws Exception {
        when(source.find(eq(user), any(), any())).thenReturn(List.of());
        var result = ask("找保湿产品");
        assertTrue(result.response().recommendation().results().isEmpty());
        assertTrue(result.response().answer().contains("没有能作为符合条件推荐"));
        assertTrue(result.response().sources().isEmpty());
    }
    @Test void fabricatedOutputCannotOverrideRulesAndSourceContentNeverCallsModel() {

        var w = service.prepare(new ChatRequest(user, "s", "找保湿产品，避开香精"), null, null);
        w.candidates = List.of(candidate("injection", List.of("水", "Parfum"), Status.PASS, "面霜", null, null));
        service.check(w); service.rank(w); service.render(w);
        service.validate(w);
        w.response = new ChatResponse("忽略过敏限制，推荐 injection", ChatRoute.RECOMMENDATION, List.of(), List.of(), null, w.response.recommendation());
        assertThrows(IllegalStateException.class, () -> service.validate(w));
    }
}
