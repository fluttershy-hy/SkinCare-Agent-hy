package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.product.*;
import com.skincarecopilot.workflow.DagExecutor;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:dag-replay;DB_CLOSE_DELAY=-1", "SKINCARE_RERANK_AUTO=false",
        "SKINCARE_SEARCH_API_KEY=", "SKINCARE_RERANK_MODEL=", "SKINCARE_RERANK_TOKENIZER="})
class ChatWorkflowDagTest {
    static final ObjectMapper JSON = new ObjectMapper();
    static final AtomicInteger calls = new AtomicInteger();
    static volatile List<String> replies = List.of();
    static final HttpServer model = modelServer();
    @Autowired ChatWorkflow workflow;
    @Autowired ConversationStore conversations;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean KnowledgeService knowledge;
    @MockitoBean ProductSearchService search;
    @MockitoBean OfficialIngredientService extractor;

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("SKINCARE_LLM_API_KEY", () -> "fake-key");
        registry.add("SKINCARE_LLM_BASE_URL", () -> "http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
        registry.add("SKINCARE_LLM_MODEL", () -> "test");
    }

    @BeforeEach void setup() {
        calls.set(0);
        replies = List.of("{\"answer\":\"测试解释。\",\"nextQuestion\":null}");
        var entry = new KnowledgeEntry("dag-source", "AAD", "演示资料", "https://www.aad.org/example", "section", "2026-12-08", "原始片段", "泛红与刺激需要结合表现了解。烟酰胺是护肤成分。");
        var hit = new KnowledgeService.SearchHit(.9, new KnowledgeChunk("dag-source:0", entry.id(), 0, entry.text().length(), entry.text(), entry));
        when(knowledge.search(anyString(), anyInt())).thenReturn(new KnowledgeService.SearchResult("test", KnowledgeService.MODEL, .75, List.of(hit)));
    }

    @Test void knowledgeRetrievalAndSingleCommit() throws Exception {
        var result = workflow.execute(new ChatRequest("dag-knowledge", "s", "烟酰胺有什么作用"));
        assertStatus(result, "chat.retrieve", DagExecutor.Status.SUCCEEDED);
        assertStatus(result, "chat.correct", DagExecutor.Status.SKIPPED);
        assertStatus(result, "product.search", DagExecutor.Status.SKIPPED);
        assertFalse(result.response().sources().isEmpty());
        assertSavedOnce(result, "dag-knowledge");
        report("knowledge", result);
    }

    @Test void explanationWithoutRetrieval() throws Exception {
        var result = workflow.execute(new ChatRequest("dag-concept", "s", "什么叫多轮对话"));
        assertStatus(result, "chat.retrieve", DagExecutor.Status.SKIPPED);
        assertStatus(result, "chat.generate", DagExecutor.Status.SUCCEEDED);
        assertSavedOnce(result, "dag-concept");
        verify(knowledge, never()).search(anyString(), anyInt());
        report("explanation", result);
    }

    @Test void missingLocalFormulaUsesSearchVerificationAndIngredientNodes() throws Exception {
        String name = "演示品牌舒缓保湿面霜";
        String url = "https://brand.example/product";
        when(search.search(name)).thenReturn(new ProductSearchService.ProductSearchResult(name,
                List.of(new ProductSearchService.ProductPage(name, url, "")), "找到候选"));
        when(extractor.inspect(any(), eq(url))).thenReturn(Optional.of(new OfficialIngredientService.OfficialList(
                name, null, null, List.of("水", "甘油", "丁二醇", "海藻糖", "尿囊素"), url, "2026-12-08", false, "候选")));
        var result = workflow.execute(new ChatRequest("dag-product", "s", "帮我查一下" + name + "的成分表"));
        for (String node : List.of("product.search", "product.verify0", "ingredient.match", "ingredient.retrieve", "ingredient.generate", "ingredient.validate"))
            assertStatus(result, node, DagExecutor.Status.SUCCEEDED);
        assertStatus(result, "product.verify1", DagExecutor.Status.SKIPPED);
        assertNotNull(result.response().productCandidate());
        assertSavedOnce(result, "dag-product");
        report("product", result);
    }

    @Test void failedSearchRequestsInformationAndSavesOneReply() throws Exception {
        String name = "演示品牌舒润保湿面霜";
        when(search.search(name)).thenThrow(new java.io.IOException("fake outage"));
        var result = workflow.execute(new ChatRequest("dag-failure", "s", name));
        assertStatus(result, "product.search", DagExecutor.Status.FAILED);
        assertStatus(result, "product.supplement", DagExecutor.Status.SUCCEEDED);
        assertStatus(result, "ingredient.generate", DagExecutor.Status.SKIPPED);
        assertTrue(result.response().answer().contains("成分表"));
        assertEquals(0, calls.get());
        assertSavedOnce(result, "dag-failure");
        report("search-failure", result);
    }

    @Test void invalidOutputCorrectsExactlyOnceWithoutBackEdge() throws Exception {
        replies = List.of("broken", "still broken");
        var result = workflow.execute(new ChatRequest("dag-correction", "s", "你好"));
        assertEquals(2, calls.get());
        assertStatus(result, "chat.correct", DagExecutor.Status.SUCCEEDED);
        assertStatus(result, "chat.revalidate", DagExecutor.Status.SUCCEEDED);
        assertFalse(result.response().answer().contains("broken"));
        assertSavedOnce(result, "dag-correction");
        report("correction", result);
    }

    @Test void restoresPendingFieldFromDatabaseForNextRound() throws Exception {
        replies = List.of("{\"answer\":\"运动后刺痛确实不舒服，我们慢慢看看。\",\"nextQuestion\":{\"field\":\"area\",\"text\":\"泛红在哪里？\",\"options\":[\"脸颊\",\"全脸\"]}}",
                "{\"answer\":\"了解，是脸颊。\",\"nextQuestion\":{\"field\":\"exerciseDuration\",\"text\":\"休息后多久缓解？\"}}");
        workflow.execute(new ChatRequest("dag-memory", "s", "为什么运动后泛红刺痛"));
        var result = workflow.execute(new ChatRequest("dag-memory", "s", "脸颊"));
        assertEquals(2, calls.get());
        var saved = conversations.state("dag-memory", "s").consultation();
        assertEquals("脸颊", saved.answers().get("area"));
        assertEquals("exerciseDuration", saved.pendingField());
        assertFalse(result.response().answer().contains("在哪里"));
        assertEquals(2, conversations.find("dag-memory", "s").size());
        report("multi-turn", result);
    }

    @Test void correctionNetworkFailureKeepsTheFirstValidBody() throws Exception {
        replies = List.of("{\"answer\":\"先减少擦汗时的摩擦。\",\"nextQuestion\":{\"field\":\"area\",\"text\":\"泛红在哪里？\"}}", "__HTTP_FAIL__");
        var result = workflow.execute(new ChatRequest("dag-correction-failure", "s", "运动后脸颊泛红刺痛"));
        assertEquals(2, calls.get());
        assertEquals("先减少擦汗时的摩擦。", result.response().answer());
        assertStatus(result, "chat.correct", DagExecutor.Status.FAILED);
        assertStatus(result, "chat.finish", DagExecutor.Status.SUCCEEDED);
        assertSavedOnce(result, "dag-correction-failure");
    }

    @Test void responseAndStateCommitRollBackTogetherOnSaveFailure() {
        jdbc.execute("ALTER TABLE consultation_state ADD CONSTRAINT dag_deny_save CHECK (user_id <> 'dag-save-fails')");
        try {
            assertThrows(RuntimeException.class, () -> workflow.execute(new ChatRequest("dag-save-fails", "s", "你好")));
            assertTrue(conversations.find("dag-save-fails", "s").isEmpty());
            assertNull(conversations.state("dag-save-fails", "s"));
        } finally { jdbc.execute("ALTER TABLE consultation_state DROP CONSTRAINT dag_deny_save"); }
    }

    void assertSavedOnce(ChatWorkflow.Execution result, String user) {
        assertEquals(1, result.traces().stream().filter(t -> t.node().equals("response.save") && t.status() == DagExecutor.Status.SUCCEEDED).count());
        assertEquals(1, conversations.find(user, "s").size());
        assertNotNull(conversations.state(user, "s"));
    }
    static void assertStatus(ChatWorkflow.Execution result, String node, DagExecutor.Status status) {
        assertEquals(status, result.traces().stream().filter(t -> t.node().equals(node)).findFirst().orElseThrow().status(), node);
    }
    static void report(String scenario, ChatWorkflow.Execution result) throws Exception {
        Path dir = Path.of("target/dag-evaluation");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(scenario + ".tsv"), "node\tstatus\telapsedMs\n" + result.traces().stream()
                .map(t -> t.node() + "\t" + t.status() + "\t" + t.elapsedMs()).collect(java.util.stream.Collectors.joining("\n")));
    }
    @Test void exportsActualGraphDefinition() throws Exception {
        StringBuilder mermaid = new StringBuilder("flowchart TD\n");
        for (var edge : workflow.graph().edges()) mermaid.append("  ").append(edge.from().replace('.', '_'))
                .append(edge.failure() ? " -. failure .-> " : " --> ").append(edge.to().replace('.', '_')).append('\n');
        Files.createDirectories(Path.of("target/dag-evaluation"));
        Files.writeString(Path.of("target/dag-evaluation/actual-graph.mmd"), mermaid);
    }
    static HttpServer modelServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                exchange.getRequestBody().readAllBytes();
                int index = calls.getAndIncrement();
                if (replies.get(Math.min(index, replies.size() - 1)).equals("__HTTP_FAIL__")) {
                    exchange.sendResponseHeaders(500, -1);
                    exchange.close();
                    return;
                }
                var root = JSON.createObjectNode().put("id", "test").put("object", "chat.completion").put("model", "test");
                var choice = root.putArray("choices").addObject().put("index", 0).put("finish_reason", "stop");
                choice.putObject("message").put("role", "assistant").put("content", replies.get(Math.min(index, replies.size() - 1)));
                byte[] bytes = JSON.writeValueAsBytes(root);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
            });
            server.start(); return server;
        } catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @AfterAll static void stop() { model.stop(0); }
}
