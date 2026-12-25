package com.skincarecopilot.context;

import dev.langchain4j.data.message.*;
import java.util.*;

/** A summary is injected once as history data, not repeated in the current user prompt. */
public final class ContextAssembler {
    private ContextAssembler(){}
    public static List<ChatMessage> withSummary(List<ChatMessage> history,String summary){
        var messages=new ArrayList<ChatMessage>();
        if(summary!=null&&!summary.isBlank())messages.add(UserMessage.from(summary));
        messages.addAll(history);return List.copyOf(messages);
    }
}
