package com.skincarecopilot.chat;

import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class ChatMemoryRegistry {
    private final ConcurrentHashMap<ConversationId, MessageWindowChatMemory> memories = new ConcurrentHashMap<>();
    private final ConversationStore store;

    @org.springframework.beans.factory.annotation.Autowired
    public ChatMemoryRegistry(ConversationStore store) { this.store = store; }
    ChatMemoryRegistry() { this.store = null; }

    void reload(ConversationId id) {
        // 数据库包含 Java 追问、用户回答和模型回复，每轮以已提交记录重建窗口。
        if (store != null) memories.remove(id);
    }

    public MessageWindowChatMemory get(ConversationId id) {
        return memories.computeIfAbsent(id, key -> {
            var memory = MessageWindowChatMemory.builder().id(key).maxMessages(20).build();
            if (store != null) {
                var turns = store.recent(key.userId(), key.sessionId(), 10);
                for (var turn : turns.subList(Math.max(0, turns.size() - 10), turns.size())) {
                    memory.add(dev.langchain4j.data.message.UserMessage.from(turn.question()));
                    memory.add(dev.langchain4j.data.message.AiMessage.from(turn.response().answer()));
                }
            }
            return memory;
        });
    }
}
