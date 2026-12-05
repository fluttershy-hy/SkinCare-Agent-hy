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

    public MessageWindowChatMemory get(ConversationId id) {
        return memories.computeIfAbsent(id, key -> {
            var memory = MessageWindowChatMemory.builder().id(key).maxMessages(20).build();
            if (store != null) {
                var turns = store.find(key.userId(), key.sessionId());
                for (var turn : turns.subList(Math.max(0, turns.size() - 10), turns.size())) {
                    memory.add(dev.langchain4j.data.message.UserMessage.from(turn.question()));
                    memory.add(dev.langchain4j.data.message.AiMessage.from(turn.response().answer()));
                }
            }
            return memory;
        });
    }
}
