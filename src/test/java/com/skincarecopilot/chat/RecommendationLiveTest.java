package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

/** 显式启用才访问真实外部服务；虚构账号走实际认证和聊天 HTTP 入口。 */
@EnabledIfEnvironmentVariable(named = "SKINCARE_RECOMMEND_LIVE", matches = "true")
@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:recommend-live;DB_CLOSE_DELAY=-1", "SKINCARE_RERANK_AUTO=false",
        "SKINCARE_BOOK_TEXT_DIR=/tmp/recommendation-empty-books", "SKINCARE_BOOK_VECTOR_DIR=/tmp/recommendation-empty-vectors"})
class RecommendationLiveTest {
    @LocalServerPort int port;
    final ObjectMapper json = new ObjectMapper();
    final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    String csrfHeader;
    String csrf;
    HttpResponse<String> send(String method, String path, Object body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(java.time.Duration.ofSeconds(60));
        if (body == null) builder.GET();
        else builder.header("Content-Type", "application/json").header(csrfHeader, csrf)
                .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    void csrf() throws Exception {
        var response = send("GET", "/api/auth/csrf", null);
        var value = json.readTree(response.body());
        csrfHeader = value.path("header").asText(); csrf = value.path("token").asText();
    }
    @Test void realRecommendationThroughAuthenticatedHttp() throws Exception {
        csrf();
        var registered = send("POST", "/api/auth/register", Map.of("username", "rec_" + UUID.randomUUID().toString().substring(0,8), "password", "test-only-Recommendation123"));
        assertEquals(200, registered.statusCode());
        String user = json.readTree(registered.body()).path("userId").asText();
        csrf();
        assertEquals(200, send("PUT", "/api/profiles/" + user, Map.of("skinType", "干皮", "allergens", List.of("香精"), "confirmed", true)).statusCode());
        long started = System.nanoTime();
        var response = send("POST", "/api/chat", Map.of("userId", user, "sessionId", "live", "message", "我是干皮，想找基础保湿产品，避开香精"));
        var output = json.readTree(response.body());
        assertEquals(200, response.statusCode());
        assertEquals("RECOMMENDATION", output.path("route").asText());
        assertTrue(output.path("recommendation").path("searches").asInt() <= 2);
        var report = json.createObjectNode();
        report.put("dataMode", "真实 Open Beauty Facts / 搜索 / 网页提取，虚构账号，使用现有本地精选知识库");
        report.put("elapsedMs", (System.nanoTime() - started) / 1_000_000);
        report.set("response", output);
        report.set("metrics", json.valueToTree(response.headers().map().entrySet().stream()
                .filter(e -> e.getKey().startsWith("x-")).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))));
        long followupStarted = System.nanoTime();
        var followup = send("POST", "/api/chat", Map.of("userId", user, "sessionId", "live", "message", "预算150元以内"));
        assertEquals(200, followup.statusCode());
        var next = json.readTree(followup.body());
        report.set("followup", next);
        report.put("followupElapsedMs", (System.nanoTime() - followupStarted) / 1_000_000);
        assertTrue(next.at("/recommendation/reused").asBoolean());
        assertEquals(0, next.at("/recommendation/searches").asInt());
        Files.createDirectories(Path.of("target/recommendation"));
        Files.writeString(Path.of("target/recommendation/live.json"), json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        assertTrue(java.util.stream.StreamSupport.stream(output.at("/recommendation/results").spliterator(), false)
                .anyMatch(a -> "OPEN_BEAUTY_FACTS".equals(a.at("/candidate/origin").asText())
                        && !a.at("/candidate/ingredients").isEmpty()), "必须实际取得 OBF 成分资料，HTTP 200 降级不能冒充真实数据接入成功");
    }
}
