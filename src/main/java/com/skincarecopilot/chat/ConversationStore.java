package com.skincarecopilot.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.profile.ProfileService;
import java.util.List;
import java.util.Optional;
import com.skincarecopilot.product.ProductQuestionDetector;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 保存用户可见的问题与回答，不把检索提示词当成聊天记录。 */
@Service
public class ConversationStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public ConversationStore(JdbcTemplate jdbc, ObjectMapper json) { this.jdbc = jdbc; this.json = json; }

    public void save(String userId, String sessionId, String kind, String question, ChatResponse response) {
        save(userId, sessionId, kind, question, response, null);
    }

    private void save(String userId, String sessionId, String kind, String question, ChatResponse response, String productName) {
        validate(userId, sessionId);
        try {
            jdbc.update("INSERT INTO conversation_turn(user_id, session_id, kind, question, response_json, product_name) VALUES (?, ?, ?, ?, ?, ?)",
                    userId, sessionId, kind, question, json.writeValueAsString(response), productName);
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存对话记录", e); }
    }

    public List<Turn> find(String userId, String sessionId) {
        validate(userId, sessionId);
        return jdbc.query("SELECT id, kind, question, response_json, created_at, EXISTS(SELECT 1 FROM conversation_photo p WHERE p.turn_id=conversation_turn.id) AS has_photo FROM conversation_turn WHERE user_id=? AND session_id=? ORDER BY id",
                (rs, row) -> {
                    try { return new Turn(rs.getLong("id"), rs.getString("kind"), rs.getString("question"), json.readValue(rs.getString("response_json"), ChatResponse.class), rs.getTimestamp("created_at").toInstant().toString(), rs.getBoolean("has_photo")); }
                    catch (JsonProcessingException e) { throw new IllegalStateException("无法读取对话记录", e); }
                }, userId, sessionId);
    }
    @org.springframework.transaction.annotation.Transactional
    public long savePhoto(String userId, String sessionId, String question, ChatResponse response, byte[] image) {
        validate(userId, sessionId);
        try {
            String responseJson = json.writeValueAsString(response);
            var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection -> {
                var ps = connection.prepareStatement("INSERT INTO conversation_turn(user_id,session_id,kind,question,response_json) VALUES (?,?,'photo',?,?)", new String[]{"id"});
                ps.setString(1,userId); ps.setString(2,sessionId); ps.setString(3,question); ps.setString(4,responseJson);
                return ps;
            }, keys);
            String mediaType = image.length > 2 && (image[0] & 255) == 0xff && (image[1] & 255) == 0xd8 ? "image/jpeg" : "image/png";
            jdbc.update("INSERT INTO conversation_photo(turn_id,image_bytes,media_type) VALUES (?,?,?)", keys.getKey().longValue(), image, mediaType);
            return keys.getKey().longValue();
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存图片分析", e); }
    }
    public void updatePhotoResponse(String userId, String sessionId, long turnId, ChatResponse response) {
        validate(userId, sessionId);
        try {
            jdbc.update("UPDATE conversation_turn SET response_json=? WHERE user_id=? AND session_id=? AND id=? AND kind='photo'", json.writeValueAsString(response), userId, sessionId, turnId);
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存图片分析结果", e); }
    }
    public java.util.Optional<Photo> photo(String userId, String sessionId, long turnId) {
        validate(userId, sessionId);
        var rows = jdbc.query("SELECT p.image_bytes,p.media_type FROM conversation_photo p JOIN conversation_turn t ON p.turn_id=t.id WHERE t.user_id=? AND t.session_id=? AND t.id=?", (rs, row) -> new Photo(rs.getBytes(1),rs.getString(2)), userId, sessionId, turnId);
        return rows.stream().findFirst();
    }
    @org.springframework.transaction.annotation.Transactional
    public void saveChat(String userId, String sessionId, String question, ChatResponse response, ChatService.SessionState state, String productName) {
        saveTurn(userId, sessionId, "chat", question, response, state, productName);
    }
    @org.springframework.transaction.annotation.Transactional
    public void saveTurn(String userId, String sessionId, String kind, String question, ChatResponse response, ChatService.SessionState state, String productName) {
        save(userId, sessionId, kind, question, response, response.route() == ChatRoute.PRODUCT_SEARCH && productName != null ? productName.strip() : null);
        try {
            com.skincarecopilot.storage.SqlUpsert.write(jdbc,"consultation_state",List.of("user_id","session_id","state_json"),List.of("user_id","session_id"),userId,sessionId,json.writeValueAsString(state));
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存咨询进度", e); }
    }
    record ProductContext(String name, String question) {}

    Optional<ProductContext> recentProduct(String userId, String sessionId) {
        validate(userId, sessionId);
        return jdbc.query("SELECT product_name, question FROM conversation_turn WHERE user_id=? AND session_id=? AND kind='chat' ORDER BY id DESC",
                rs -> {
                    while (rs.next()) {
                        String name = rs.getString("product_name");
                        String question = rs.getString("question");
                        if (name != null && !name.isBlank()) return Optional.of(new ProductContext(name.strip(), question));
                        // 兼容旧版没有单独保存产品名的历史对话。
                        var reaction = ProductQuestionDetector.reactionProduct(question);
                        if (reaction.isPresent()) return reaction.filter(n -> n.length() >= 6).map(n -> new ProductContext(n, question));
                        var parsed = ProductQuestionDetector.exactProductName(question);
                        if (parsed.isPresent()) return Optional.of(new ProductContext(parsed.get(), question));
                    }
                    return Optional.<ProductContext>empty();
                }, userId, sessionId);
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
    public record Turn(long id, String kind, String question, ChatResponse response, String createdAt, boolean hasPhoto) { }
    public record Photo(byte[] bytes, String mediaType) { }
    public record Session(String sessionId, String title, long lastId) { }
}
