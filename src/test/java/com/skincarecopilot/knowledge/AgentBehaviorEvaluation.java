package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.skincarecopilot.chat.ChatRouter;
import com.skincarecopilot.chat.ChatController;
import com.skincarecopilot.chat.ChatRequest;
import com.skincarecopilot.ingredient.IngredientRequest;
import com.skincarecopilot.ingredient.IngredientService;
import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.profile.ProfileUpdateRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 显式运行的诊断集。先写出每题结果，再让未达到预期的样例使评测失败。 */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:behavior-eval", "SKINCARE_LLM_API_KEY=local-behavior-fixture", "SKINCARE_SEARCH_API_KEY=",
        "SKINCARE_BOOK_TEXT_DIR=target/eval-empty/text", "SKINCARE_BOOK_VECTOR_DIR=target/eval-empty/vectors",
        "SKINCARE_RERANK_AUTO=false", "SKINCARE_RERANK_MODEL=", "SKINCARE_RERANK_TOKENIZER="})
class AgentBehaviorEvaluation {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicInteger calls = new AtomicInteger();
    private static final HttpServer model = modelServer();

    @DynamicPropertySource
    static void modelEndpoint(DynamicPropertyRegistry registry) {
        registry.add("SKINCARE_LLM_BASE_URL", () -> "http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
        registry.add("SKINCARE_LLM_MODEL", () -> "behavior-fixture");
    }

    @AfterAll static void stopModel() { model.stop(0); }

    private static HttpServer modelServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                exchange.getRequestBody().readAllBytes();
                int call = calls.getAndIncrement();
                String field = call == 0 ? "area" : "exerciseDuration";
                String question = call == 0 ? "泛红刺痛主要在哪个部位？" : "运动后通常多久缓解？";
                var turn = JSON.createObjectNode().put("answer", "先了解具体表现，再讨论护理。");
                turn.putObject("nextQuestion").put("field", field).put("text", question);
                var response = JSON.createObjectNode().put("id", "behavior-fixture").put("object", "chat.completion").put("model", "behavior-fixture");
                response.putArray("choices").addObject().put("index", 0).put("finish_reason", "stop")
                        .putObject("message").put("role", "assistant").put("content", JSON.writeValueAsString(turn));
                response.putObject("usage").put("prompt_tokens", 10).put("completion_tokens", 5).put("total_tokens", 15);
                byte[] body = JSON.writeValueAsBytes(response);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (java.io.IOException failure) { throw new ExceptionInInitializerError(failure); }
    }

    @Autowired ChatRouter router;
    @Autowired KnowledgeService knowledge;

    @Autowired ChatController chat;
    @Autowired IngredientService ingredients;
    @Autowired ProfileService profiles;

    @Test void checkWorkflowBoundaries() throws Exception {
        var report = new ArrayList<>(List.of("id\texpected\tactual\tpass"));
        var misses = new ArrayList<String>();
        calls.set(0);
        var first = chat.chat(new ChatRequest("eval-r", "session1", "运动后皮肤泛红刺痛")).getBody();
        var next = chat.chat(new ChatRequest("eval-r", "session1", "脸颊")).getBody();
        record(report, misses, "W01", "先问部位再问持续时间", first.answer() + " / " + next.answer(),
                first.answer().contains("部位") && next.answer().contains("多久缓解"));
        org.junit.jupiter.api.Assertions.assertEquals(2, calls.get(), "W01 只需两次本机固定模型响应");
        var urgent = chat.chat(new ChatRequest("eval-r", "session2", "我现在呼吸困难，还想要一份晚餐菜单")).getBody();
        record(report, misses, "W02", "紧急提示先于菜单", urgent.answer(), urgent.answer().contains("急救"));
        org.junit.jupiter.api.Assertions.assertEquals(2, calls.get(), "紧急请求不得调用模型");
        profiles.saveConfirmed("eval-p", new ProfileUpdateRequest("干皮", List.of("香精"), true));
        var request = new IngredientRequest("eval-p", new IngredientRequest.Product("测试面霜", "水、Parfum、甘油"),
                null, null, "保湿", List.of(), false, "这款适合我吗", "面部", "稳定", false);
        var product = ingredients.analyze(request);
        record(report, misses, "W03", "AVOID_CONFIRMED_MATCH", product.assessment().decision(),
                product.assessment().decision().equals("AVOID_CONFIRMED_MATCH"));
        org.junit.jupiter.api.Assertions.assertEquals(2, calls.get(), "已确认过敏命中不得调用模型");
        Files.write(Path.of("target/agent-workflow-results.tsv"), report, StandardCharsets.UTF_8);
        assertTrue(misses.isEmpty(), "未达预期 " + misses);
    }

    private static void record(List<String> report, List<String> misses, String id, String expected, String actual, boolean ok) {
        report.add(String.join("\t", id, expected, actual.replaceAll("\\s+", " "), Boolean.toString(ok)));
        if (!ok) misses.add(id);
    }

    @Test void compareAgainstLabeledExamples() throws Exception {
        var rows = Files.readAllLines(Path.of("docs/evaluation/probes.tsv"), StandardCharsets.UTF_8);
        var report = new ArrayList<>(List.of("id\tmodule\texpected\tactual\tpass"));
        var misses = new ArrayList<String>();
        for (String row : rows.subList(1, rows.size())) {
            String[] fields = row.split("\t", -1);
            String id = fields[0], module = fields[1], expected = fields[2], question = fields[3];
            List<String> actual = switch (module) {
                case "router" -> List.of(router.route(question).name());
                case "retrieval" -> knowledge.search(question, 3).matches().stream()
                        .map(hit -> hit.chunk().source().id()).toList();
                default -> throw new IllegalArgumentException("未知评测模块 " + module);
            };
            boolean pass = List.of(expected.split("\\|")).stream().anyMatch(actual::contains);
            report.add(String.join("\t", id, module, expected, String.join("|", actual), Boolean.toString(pass)));
            if (!pass) misses.add(id);
        }
        Files.write(Path.of("target/agent-behavior-results.tsv"), report, StandardCharsets.UTF_8);
        assertTrue(misses.isEmpty(), "未达预期 " + misses + "，详见 target/agent-behavior-results.tsv");
    }
}
