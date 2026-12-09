package com.skincarecopilot.evaluation;

import com.fasterxml.jackson.databind.*;
import com.skincarecopilot.SkinCareCopilotApplication;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.product.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/** 仅在显式评估 profile 下启动，两个版本复用同一测试边界和资料。 */
public final class ComparisonServer {
    public static void main(String[] args) {
        var application = new SpringApplication(SkinCareCopilotApplication.class);
        application.setAdditionalProfiles("dag-comparison");
        application.run(args);
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("dag-comparison")
    static class Fixtures {
        @Bean Counters evaluationCounters() { return new Counters(); }
        @Bean @Primary KnowledgeService comparisonKnowledge(Counters counts) throws Exception {
            var json = new ObjectMapper();
            List<KnowledgeEntry> entries = new ArrayList<>();
            for (String file : List.of("knowledge/entries.json", "knowledge/books.json"))
                try (var in = new ClassPathResource(file).getInputStream()) {
                    entries.addAll(Arrays.asList(json.readValue(in, KnowledgeEntry[].class)));
                }
            counts.entries = List.copyOf(entries);
            var knowledge = Mockito.mock(KnowledgeService.class);
            when(knowledge.search(anyString(), anyInt())).thenAnswer(invocation -> {
                counts.retrieval.incrementAndGet();
                String query = invocation.getArgument(0);
                List<KnowledgeService.SearchHit> hits = new ArrayList<>();
                if (!query.matches(".*(?:量子|未知成分|缺乏资料|资料不足).*")) {
                    List<String> ids = query.matches(".*(?:饮食|牛奶|吃).*" )
                            ? List.of("acne-diet", "diet", "milk")
                            : query.contains("烟酰胺") ? List.of("niacinamide", "sensitive", "barrier")
                            : List.of("contact", "sensitive", "barrier");
                    for (String term : ids) for (var entry : entries) {
                        if (entry.id().contains(term) && hits.stream().noneMatch(h -> h.chunk().source().id().equals(entry.id()))) {
                            hits.add(new KnowledgeService.SearchHit(.95, new KnowledgeChunk(entry.id()+":0", entry.id(), 0,
                                    entry.text().length(), entry.text(), entry)));
                            break;
                        }
                    }
                }
                return new KnowledgeService.SearchResult(query, KnowledgeService.MODEL, .75, hits);
            });
            return knowledge;
        }
        @Bean @Primary ProductSearchService comparisonSearch(Counters counts) throws Exception {
            var service = Mockito.mock(ProductSearchService.class);
            when(service.search(anyString())).thenAnswer(invocation -> {
                counts.search.incrementAndGet();
                Thread.sleep(30);
                String name = invocation.getArgument(0);
                if (name.contains("超时")) throw new java.net.http.HttpTimeoutException("evaluation timeout");
                if (name.contains("异常")) throw new java.io.IOException("evaluation outage");
                if (name.contains("缺失")) return new ProductSearchService.ProductSearchResult(name, List.of(), "未取得候选成分表");
                return new ProductSearchService.ProductSearchResult(name,
                        List.of(new ProductSearchService.ProductPage(name, "https://evaluation.example/product", "")), "演示候选");
            });
            return service;
        }
        @Bean @Primary OfficialIngredientService comparisonExtractor(Counters counts) throws Exception {
            var service = Mockito.mock(OfficialIngredientService.class);
            when(service.inspect(any(), anyString())).thenAnswer(invocation -> {
                counts.verify.incrementAndGet();
                Thread.sleep(20);
                var identity = (OfficialIngredientService.Identity) invocation.getArgument(0);
                return Optional.of(new OfficialIngredientService.OfficialList(identity.productName(), identity.market(), identity.version(),
                        List.of("水", "甘油", "丁二醇", "海藻糖", "尿囊素"), "https://evaluation.example/product", "2026-12-09", false, "测试固定成分表"));
            });
            when(service.extract(any(), anyString())).thenAnswer(invocation -> service.inspect(invocation.getArgument(0), invocation.getArgument(1)));
            return service;
        }
    }
    static class Counters {
        final AtomicInteger retrieval = new AtomicInteger();
        final AtomicInteger search = new AtomicInteger();
        final AtomicInteger verify = new AtomicInteger();
        List<KnowledgeEntry> entries = List.of();
    }
    @RestController
    @Profile("dag-comparison")
    static class Inspection {
        private final JdbcTemplate jdbc;
        private final Counters counts;
        private final ObjectMapper json;
        Inspection(JdbcTemplate jdbc, Counters counts, ObjectMapper json) {
            this.jdbc = jdbc; this.counts = counts; this.json = json;
        }
        @GetMapping("/api/__evaluation/counters") Map<String,Object> counters() {
            return Map.of("retrieval", counts.retrieval.get(), "search", counts.search.get(), "verify", counts.verify.get());
        }
        @GetMapping("/api/__evaluation/state") Map<String,Object> state(@RequestParam String userId, @RequestParam String sessionId) throws Exception {
            var states = jdbc.queryForList("SELECT state_json FROM consultation_state WHERE user_id=? AND session_id=?", String.class, userId, sessionId);
            var history = jdbc.query("SELECT question,response_json FROM conversation_turn WHERE user_id=? AND session_id=? ORDER BY id", (rs, index) -> {
                try { return Map.of("question", rs.getString(1), "response", json.readTree(rs.getString(2))); }
                catch (Exception exception) { throw new IllegalStateException(exception); }
            }, userId, sessionId);
            return Map.of("state", states.isEmpty() ? json.createObjectNode() : json.readTree(states.get(0)), "turns", history);
        }
        @PostMapping("/api/__evaluation/seed-heat") Map<String,Object> seed(@RequestBody Map<String,String> input) throws Exception {
            String user = input.get("userId");
            new com.skincarecopilot.auth.Identity().require(user);
            String session = input.get("sessionId");
            var step = json.createObjectNode().put("original", "运动后脸颊泛红刺痛").put("area", "脸颊")
                    .put("trigger", "运动后").put("skinType", "干皮 敏感肌").put("associated", "运动后刺痛")
                    .put("duration", "休息后缓解").put("reaction", "没有凸起").put("heat", "")
                    .putNull("awaiting").put("state", "COLLECTING").put("pendingField", "exerciseHeat")
                    .put("pendingQuestion", "其他受热场景是否也会泛红？");
            step.putObject("answers").put("area", "脸颊").put("exerciseDuration", "休息后缓解").put("exerciseReaction", "没有凸起");
            var snapshot = json.createObjectNode();snapshot.set("consultation",step);snapshot.putNull("lastGroundedQuestion");
            jdbc.update("INSERT INTO consultation_state(user_id,session_id,state_json) VALUES (?,?,?)",user,session,json.writeValueAsString(snapshot));
            var response = json.createObjectNode().put("answer", "其他受热场景是否也会泛红？").put("route", "COMBINED");
            response.putArray("sources");response.putArray("quickReplies");response.putNull("productCandidate");
            jdbc.update("INSERT INTO conversation_turn(user_id,session_id,kind,question,response_json) VALUES (?,?,'chat',?,?)",user,session,
                    "运动后脸颊泛红刺痛，没有凸起，休息后缓解",json.writeValueAsString(response));
            return Map.of("seeded",true);
        }
        @GetMapping("/api/__evaluation/evidence") List<KnowledgeEntry> evidence() { return counts.entries; }
    }
}
