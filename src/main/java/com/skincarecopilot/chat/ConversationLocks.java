package com.skincarecopilot.chat;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** 文字聊天与直接成分分析共用会话锁，避免覆盖同一会话已提交的进度。 */
@Component
public class ConversationLocks {
    private final ConcurrentHashMap<ConversationId, Object> locks = new ConcurrentHashMap<>();
    public <T> T within(ConversationId id, Supplier<T> action) {
        synchronized (locks.computeIfAbsent(id, ignored -> new Object())) { return action.get(); }
    }
}
