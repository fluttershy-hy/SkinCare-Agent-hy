package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;

class ConversationStoreTest {
    @Test void reloadIncludesJavaFollowupAndPreservesPendingHeatQuestion() {
        var db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:heat-replay;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(db);
        var store = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        var id = new ConversationId("heat-user", "heat-session");
        var flow = new SkinConsultation();
        flow.accept(id, "运动后脸颊泛红刺痛", "干皮");
        flow.presented(id, new ModelChatTurn.Question("exerciseDuration", "多久缓解？"), false);
        flow.accept(id, "休息后缓解", "干皮");
        flow.presented(id, new ModelChatTurn.Question("exerciseReaction", "有没有凸起？"), false);
        flow.accept(id, "没有凸起", "干皮");
        var memories = new ChatMemoryRegistry(store);
        memories.get(id); // 模拟模型记忆已经在之前一轮创建。
        var question = new ModelChatTurn.Question("exerciseHeat", "其他受热场景也会泛红吗？");
        flow.presented(id, question, false);
        store.saveChat(id.userId(), id.sessionId(), "继续排查", new ChatResponse(question.text()),
                new ChatService.SessionState(flow.snapshot(id), null), null);
        var reopened = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        var restored = new SkinConsultation();
        restored.restore(id, reopened.state(id.userId(), id.sessionId()).consultation());
        assertEquals("exerciseHeat", restored.snapshot(id).pendingField());
        memories.reload(id);
        var messages = memories.get(id).messages();
        assertEquals(question.text(), ((dev.langchain4j.data.message.AiMessage) messages.get(messages.size() - 1)).text());
        restored.accept(id, "热的时候也会出现，但不会刺痛", "干皮");
        String context = restored.context(id);
        for (String fact : List.of("脸颊", "没有凸起", "休息后缓解", "热的时候也会出现，但不会刺痛"))
            assertTrue(context.contains(fact));

    }

    @Test void savesPhotoAndRestoresOnlyForItsOwnerAndSession() {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:photo-store-test;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(db);
        var store = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        byte[] image = {(byte) 0xff, (byte) 0xd8, 1, 2};
        long id = store.savePhoto("user-a", "session-a", "看看照片", new ChatResponse("分析中"), image);
        store.updatePhotoResponse("user-a", "session-a", id, new ChatResponse("分析完成"));
        var reopened = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        assertArrayEquals(image, reopened.photo("user-a", "session-a", id).orElseThrow().bytes());
        assertEquals("image/jpeg", reopened.photo("user-a", "session-a", id).orElseThrow().mediaType());
        assertTrue(reopened.photo("user-b", "session-a", id).isEmpty());
        assertTrue(reopened.photo("user-a", "session-b", id).isEmpty());
        assertTrue(reopened.find("user-a", "session-a").get(0).hasPhoto());
        assertEquals("分析完成", reopened.find("user-a", "session-a").get(0).response().answer());
    }
    @Test void keepsAnswersAndSourcesAcrossStoreInstancesAndIsolatesConversations() {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:turn-test;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(db);
        var first = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        var source = new ChatResponse.Source("1", "Book", "护肤", "第一章", "book:local", "2026-11-19", "片段");
        first.save("user-a", "session-1", "photo", "照片怎么看", new ChatResponse("护理建议", null, List.of(source)));
        var reloaded = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        var turns = reloaded.find("user-a", "session-1");
        assertEquals(1, turns.size());
        assertEquals("护理建议", turns.get(0).response().answer());
        assertEquals("护肤", turns.get(0).response().sources().get(0).title());
        assertTrue(reloaded.find("user-b", "session-1").isEmpty());
        assertTrue(reloaded.find("user-a", "session-2").isEmpty());
        var restored = new ChatMemoryRegistry(reloaded).get(new ConversationId("user-a", "session-1")).messages().get(1);
        assertEquals("护理建议", ((dev.langchain4j.data.message.AiMessage) restored).text());
    }

    @Test void savesConsultationProgressAndListsOnlyTheUsersSessions() {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:consultation-test;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(db);
        var first = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        var id = new ConversationId("runner", "session-a");
        var flow = new SkinConsultation();
        flow.accept(id, "运动后皮肤泛红刺痛", "");
        flow.presented(id, new ModelChatTurn.Question("area", "泛红在哪个部位？"), false);
        first.saveChat(id.userId(), id.sessionId(), "运动后皮肤泛红刺痛",
                new ChatResponse("泛红在哪个部位？"), new ChatService.SessionState(flow.snapshot(id), null), null);
        first.save("other", "session-a", "chat", "不属于 runner", new ChatResponse("其他回答"));
        first.save("runner", "session-b", "chat", "另一个会话", new ChatResponse("其他回答"));
        var afterRestart = new ConversationStore(new JdbcTemplate(db), new ObjectMapper());
        var restored = new SkinConsultation();
        restored.restore(id, afterRestart.state(id.userId(), id.sessionId()).consultation());
        restored.accept(id, "脸颊", "");
        assertEquals("脸颊", restored.facts(id).get("area"));
        assertEquals(List.of("session-b", "session-a"), afterRestart.sessions("runner").stream().map(ConversationStore.Session::sessionId).toList());
        assertEquals("运动后皮肤泛红刺痛", afterRestart.sessions("runner").get(1).title());
        assertNull(afterRestart.state("other", "session-a"));
    }
}
