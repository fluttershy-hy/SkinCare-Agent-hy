package com.skincarecopilot.context;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.request.*;
import java.util.*;

/** Everything outside historical messages, captured before the first provider request. */
public record ContextEnvelope(String system,List<ToolSpecification> tools,String current,ChatRequestParameters parameters) {
    public ContextEnvelope {tools=tools==null?List.of():List.copyOf(tools);system=system==null?"":system;current=current==null?"":current;}
    public static ContextEnvelope empty(){return new ContextEnvelope("",List.of(),"",null);}
    public ChatRequest assemble(List<ChatMessage> history,String summary,int output){
        var messages=new ArrayList<ChatMessage>();if(!system.isEmpty())messages.add(SystemMessage.from(system));
        messages.addAll(ContextAssembler.withSummary(history,summary));
        if(!current.isEmpty())messages.add(UserMessage.from(current));
        if(messages.isEmpty())messages.add(UserMessage.from("历史预算检查"));
        return ChatRequest.builder().messages(messages).parameters(parameters).toolSpecifications(tools).maxOutputTokens(output).build();
    }
}
