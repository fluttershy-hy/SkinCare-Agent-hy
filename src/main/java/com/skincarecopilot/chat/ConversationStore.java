package com.skincarecopilot.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.profile.ProfileService;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 保存用户可见的问题与回答，不把检索提示词当成聊天记录。 */
@Service
public class ConversationStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public ConversationStore(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    public void save(String userId, String sessionId, String kind, String question, ChatResponse response) {
        validate(userId, sessionId);
        try {
            jdbc.update("INSERT INTO conversation_turn(user_id, session_id, kind, question, response_json) VALUES (?, ?, ?, ?, ?)",
                    userId, sessionId, kind, question, json.writeValueAsString(response));
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存对话记录", e); }
    }

    public List<Turn> find(String userId, String sessionId) {
        validate(userId, sessionId);
        return jdbc.query("SELECT kind, question, response_json, created_at FROM conversation_turn WHERE user_id=? AND session_id=? ORDER BY id",
                (rs, row) -> {
                    try { return new Turn(rs.getString(1), rs.getString(2), json.readValue(rs.getString(3), ChatResponse.class), rs.getTimestamp(4).toInstant().toString()); }
                    catch (JsonProcessingException e) { throw new IllegalStateException("无法读取对话记录", e); }
                }, userId, sessionId);
    }
    @org.springframework.transaction.annotation.Transactional
    public void saveChat(String userId, String sessionId, String question, ChatResponse response, ChatService.SessionState state) {
        save(userId, sessionId, "chat", question, response);
        try {
            jdbc.update("MERGE INTO consultation_state(user_id, session_id, state_json) KEY(user_id, session_id) VALUES (?, ?, ?)",
                    userId, sessionId, json.writeValueAsString(state));
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存咨询进度", e); }
    }
    ChatService.SessionState state(String userId, String sessionId) {
        validate(userId, sessionId);
        var rows = jdbc.query("SELECT state_json FROM consultation_state WHERE user_id=? AND session_id=?", (rs, row) -> {
            try { return json.readValue(rs.getString(1), ChatService.SessionState.class); }
            catch (JsonProcessingException e) { throw new IllegalStateException("无法读取咨询进度", e); }
        }, userId, sessionId);
        return rows.isEmpty() ? null : rows.get(0);
    }
    public List<Session> sessions(String userId) {
        ProfileService.validateUserId(userId);
        return jdbc.query("SELECT t.session_id, t.question, grouped.last_id FROM conversation_turn t JOIN (SELECT MIN(id) AS first_id, MAX(id) AS last_id FROM conversation_turn WHERE user_id=? GROUP BY session_id) grouped ON t.id=grouped.first_id ORDER BY grouped.last_id DESC LIMIT 100", (rs, row) -> {
            String sessionId = rs.getString("session_id");
            String title = rs.getString("question").strip().replaceAll("\\s+", " ");
            if (title.length() > 28) title = title.substring(0, 28) + "…";
            return new Session(sessionId, title, rs.getLong("last_id"));
        }, userId);
    }
    private void validate(String userId, String sessionId) {
        ProfileService.validateUserId(userId);
        if (sessionId == null || !sessionId.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("会话 ID 无效");
    }
    public record Turn(String kind, String question, ChatResponse response, String createdAt) { }
    public record Session(String sessionId, String title, long lastId) { }
}
