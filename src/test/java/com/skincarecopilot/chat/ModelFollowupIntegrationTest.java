package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.knowledge.KnowledgeRelevanceFilter;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.profile.Profile;
import com.skincarecopilot.profile.ProfileService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ModelFollowupIntegrationTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void replaysHeatReplyAndConceptInterruptionWithoutRestarting() throws Exception {
        try (var script = new Script(
                turn("先了解出现部位。", "area", "泛红主要在哪个部位？"),
                turn("收到，是脸颊。", "exerciseDuration", "休息后多久缓解？"),
                turn("休息后能够缓解。", "exerciseReaction", "泛红时有没有凸起？"),
                turn("没有凸起这个信息已记在本次咨询中。", "exerciseHeat", "其他受热场景也会泛红吗？"),
                turn("刺痛是针扎样感受，瘙痒是想抓挠的感受。", null, null),
                turn("运动后刺痛与遇热只泛红是两种场景，护理时先减少摩擦。", null, null))) {
            var service = script.service();
            var id = new ConversationId("u", "s");
            String[] messages = {"为什么运动后泛红刺痛", "脸颊", "休息后缓解", "没有凸起"};
            for (String message : messages) {
                var response = service.replyWithSources("u", "s", message);
                assertEquals(1, response.answer().chars().filter(c -> c == '？').count());
                assertTrue(response.quickReplies().isEmpty());
            }
            var before = service.snapshot(id).consultation();
            var concept = service.replyWithSources("u", "s", "刺痛和瘙痒有什么区别");
            assertFalse(concept.answer().contains("？"));
            assertEquals(before, service.snapshot(id).consultation());
            var response = service.replyWithSources("u", "s", "热的时候也红，但不刺痛");
            assertFalse(response.answer().contains("在哪"));
            assertFalse(response.answer().contains("？"));
            assertTrue(response.quickReplies().isEmpty());
            String request = script.requests.get(5).toString();
            for (String text : List.of("脸颊", "没有凸起", "休息后缓解", "其他受热场景也会泛红吗", "热的时候也红，但不刺痛"))
                assertTrue(request.contains(text), text);
            assertNull(service.snapshot(id).consultation().pendingQuestion());
            verify(script.profiles, never()).saveConfirmed(anyString(), any());
        }
    }

    @Test void sparseSymptomConsultationRetriesAndRestoresQuestionButtons() throws Exception {
        var choices = List.of("脸颊", "全脸", "其他或不确定");
        var draft = JSON.createObjectNode().put("answer", "运动后还会刺痛，确实不太舒服，我们慢慢看看。");
        draft.putObject("nextQuestion").put("field", "area").put("text", "泛红主要出现在哪个部位？")
                .set("options", JSON.valueToTree(choices));
        try (var script = new Script(
                turn("运动后皮肤会发红，可以先减少摩擦。", null, null),
                JSON.writeValueAsString(draft),
                turn("明白，是脸颊，这条线索我了解了。", null, null))) {
            var service = script.service();
            var initial = service.replyWithSources("u", "s", "为什么运动后皮肤泛红刺痛");
            assertEquals(2, script.requests.size());
            assertEquals(choices, initial.quickReplies());
            assertEquals(1, initial.answer().chars().filter(c -> c == '？').count());
            assertTrue(script.requests.get(1).toString().contains("尚无部位或缓解情况"));
            var id = new ConversationId("u", "s");
            assertEquals("area", service.snapshot(id).consultation().pendingField());
            var reply = service.replyWithSources("u", "s", "脸颊");
            assertTrue(reply.quickReplies().isEmpty());
            assertEquals("脸颊", service.snapshot(id).consultation().answers().get("area"));
            assertFalse(reply.answer().contains("观察记录"));
        }
    }

    @Test void repeatedKnownFieldRetriesOnceThenShowsOnlyBody() throws Exception {
        try (var script = new Script(
                turn("先减少摩擦。", "area", "泛红在哪个部位？"),
                turn("先温和护理。", "area", "泛红主要在哪？"))) {
            var service = script.service();
            var response = service.replyWithSources("u", "s", "运动后脸颊泛红刺痛");
            assertEquals(2, script.requests.size());
            assertTrue(script.requests.get(1).toString().contains("已有明确答案"));
            assertEquals("先温和护理。", response.answer());
            assertNull(service.snapshot(new ConversationId("u", "s")).consultation().pendingField());
            assertTrue(response.quickReplies().isEmpty());
        }
    }

    @Test void schemaModeSendsNativeNullableQuestionSchema() throws Exception {
        try (var script = new Script(turn("你好。", null, null))) {
            var service = script.service();
            service.strictJsonSchema = true;
            service.replyWithSources("u", "s", "你好");
            var format = script.requests.get(0).path("response_format");
            assertEquals("json_schema", format.path("type").asText());
            assertTrue(format.at("/json_schema/strict").asBoolean());
            assertEquals("null", format.at("/json_schema/schema/properties/nextQuestion/anyOf/1/type").asText());
        }
    }

    @Test void correctionReceivesOriginalDraftFactsAndPreviouslyDisplayedQuestion() throws Exception {
        String broken = "{broken";
        try (var script = new Script(
                turn("先看看目前使用的产品。", "productsUsed", "最近用了哪些护肤品？"),
                broken, turn("先沿用耐受的保湿霜。", "productsUsed", "最近用了哪些产品？"))) {
            var service = script.service();
            service.replyWithSources("u", "s", "运动后脸颊泛红刺痛");
            var response = service.replyWithSources("u", "s", "只用无香精保湿霜");
            assertEquals(3, script.requests.size());
            var request = script.requests.get(2).toString();
            for (String text : List.of(broken, "非法 JSON 语法", "只用无香精保湿霜",
                    "最近用了哪些护肤品", "productsUsed=ANSWERED", "不得追问"))
                assertTrue(request.contains(text), text);
            assertEquals("先沿用耐受的保湿霜。", response.answer());
            assertTrue(response.quickReplies().isEmpty());
            assertNull(service.snapshot(new ConversationId("u", "s")).consultation().pendingField());
        }
    }

    @Test void retainsValidBodyWhenCorrectionCannotBeParsed() throws Exception {
        try (var script = new Script(turn("可以先减少摩擦。", "unknownField", "还要继续吗？"), "{broken}")) {
            var response = script.service().replyWithSources("u", "s", "运动后脸颊泛红");
            assertEquals("可以先减少摩擦。", response.answer());
            assertEquals(2, script.requests.size());
            assertTrue(response.quickReplies().isEmpty());
        }
    }

    @Test void vagueRequestForDetailsMustBecomeConcreteQuestion() throws Exception {
        try (var script = new Script(
                turn("一两个小时缓解是一个线索，需要更多具体细节。", null, null),
                turn("一两个小时缓解说明不适会消退，先减少擦汗时的摩擦。", "exerciseReaction", "泛红时皮肤是平的，还是会有凸起？"))) {
            var service = script.service();
            var response = service.replyWithSources("u", "s", "运动后脸颊泛红刺痛，一两个小时就缓解了");
            assertEquals(2, script.requests.size());
            assertTrue(script.requests.get(1).toString().contains("具体 nextQuestion"));
            assertTrue(response.answer().contains("凸起"));
            assertEquals(1, response.answer().chars().filter(c -> c == '？').count());
            assertEquals("exerciseReaction", service.snapshot(new ConversationId("u", "s")).consultation().pendingField());
            String prompt = script.requests.get(0).toString();
            assertTrue(prompt.contains("不强行加入激素"));
            assertTrue(prompt.contains("避免重讲整套机制"));
        }
    }

    @Test void rejectsAlreadySavedWordingWithoutAnyWriteTool() throws Exception {
        try (var script = new Script(turn("我已经保存你的过敏史。", null, null), turn("我已经保存你的过敏史。", null, null))) {
            var response = script.service().replyWithSources("u", "s", "我只是怀疑，先不要修改我的档案");
            assertEquals(2, script.requests.size());
            assertFalse(response.answer().contains("已经保存"));
            verify(script.profiles, never()).saveConfirmed(anyString(), any());
        }
    }

    @Test void invalidJsonDegradesWithoutLeakingRawOutput() throws Exception {
        try (var script = new Script("{broken secret}", "not json")) {
            var response = script.service().replyWithSources("u", "s", "你好");
            assertEquals(2, script.requests.size());
            assertFalse(response.answer().contains("secret"));
            assertFalse(response.answer().contains("json"));
            assertTrue(response.quickReplies().isEmpty());
        }
    }

    @Test void modelCanClarifyAmbiguousAnswerAndAskProductInformationAsNeeded() throws Exception {
        try (var script = new Script(
                turn("还缺少持续时间。", "exerciseDuration", "多久缓解？"),
                turn("时间暂时不明确，先补充产品情况。", "productsBeforeExercise", "运动前通常用了哪些产品？"),
                turn("产品还不明确，请再核对一下。", "productsBeforeExercise", "你记得产品名称吗？"))) {
            var service = script.service();
            service.replyWithSources("u", "s", "运动后脸颊泛红");
            service.replyWithSources("u", "s", "记不清");
            var response = service.replyWithSources("u", "s", "可能用了防晒，记不清是哪款");
            assertTrue(response.answer().contains("产品名称"));
            assertEquals(3, script.requests.size());
            verify(script.profiles, never()).saveConfirmed(anyString(), any());
        }
    }

    @Test void bodyCannotContainASecondQuestionOrFixedInvitation() throws Exception {
        try (var script = new Script(
                turn("你是否需要观察记录？", "area", "在哪里？"),
                turn("可以先减少摩擦。", null, null))) {
            var response = script.service().replyWithSources("u", "s", "皮肤泛红");
            assertEquals("可以先减少摩擦。", response.answer());
            assertEquals(2, script.requests.size());
            assertFalse(response.answer().contains("观察记录"));
        }
    }

    static String turn(String answer, String field, String question) throws Exception {
        var node = JSON.createObjectNode().put("answer", answer);
        if (field == null) node.putNull("nextQuestion");
        else node.putObject("nextQuestion").put("field", field).put("text", question);
        return JSON.writeValueAsString(node);
    }

    private static class Script implements AutoCloseable {
        final HttpServer server;
        final List<JsonNode> requests = new ArrayList<>();
        final ProfileService profiles = mock(ProfileService.class);
        final String[] replies;
        Script(String... replies) throws Exception {
            this.replies = replies;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                requests.add(JSON.readTree(exchange.getRequestBody()));
                var root = JSON.createObjectNode().put("id", "test").put("object", "chat.completion").put("model", "test");
                var choice = root.putArray("choices").addObject().put("index", 0).put("finish_reason", "stop");
                choice.putObject("message").put("role", "assistant")
                        .put("content", this.replies[Math.min(requests.size() - 1, this.replies.length - 1)]);
                byte[] bytes = JSON.writeValueAsBytes(root);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            when(profiles.find(anyString())).thenReturn(java.util.Optional.of(new Profile("u", "干皮", List.of())));
        }
        ChatService service() {
            KnowledgeService knowledge = mock(KnowledgeService.class);
            when(knowledge.search(anyString(), eq(3))).thenReturn(
                    new KnowledgeService.SearchResult("", KnowledgeService.MODEL, .75, List.of()));
            return new ChatService("fake", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "test",
                    profiles, new ChatMemoryRegistry(), knowledge, new ChatRouter(), new KnowledgeRelevanceFilter());
        }
        @Override public void close() { server.stop(0); }
    }
}
