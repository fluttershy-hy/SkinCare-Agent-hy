package com.skincarecopilot.context;

import dev.langchain4j.model.chat.request.ChatRequest;

/** Provider adapter seam. Default OpenAI-compatible transports never send invented cache parameters.
 * A provider with explicit blocks must implement and validate its own transport. */
public interface PrefixCacheAdapter {
    boolean twoPhase();
    ChatRequest prepare(ChatRequest request,String stableBoundaryId);
    static PrefixCacheAdapter automatic(boolean enabled){return new PrefixCacheAdapter(){
        public boolean twoPhase(){return enabled;}
        public ChatRequest prepare(ChatRequest request,String stableBoundaryId){return request;}
    };}
}
