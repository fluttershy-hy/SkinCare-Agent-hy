package com.skincarecopilot.context;

import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiTokenUsage;

/** Paired estimate/provider usage for calibration. Missing cache fields remain null; hits never select a layer. */
public record ContextUsageObservation(String countMethod,int estimatedInput,Integer actualInputTokens,
        Integer outputTokens,Integer cacheReadTokens,Integer cacheWriteTokens,Double estimateToActualRatio) {
    public static ContextUsageObservation from(ChatRequest request,ChatResponse response){
        var usage=response.tokenUsage();Integer actual=usage==null?null:usage.inputTokenCount(),output=usage==null?null:usage.outputTokenCount();
        Integer read=null,write=null;
        if(usage instanceof OpenAiTokenUsage openai&&openai.inputTokensDetails()!=null){read=openai.inputTokensDetails().cachedTokens();write=openai.inputTokensDetails().cacheWriteTokens();}
        int estimate=ContextBudget.estimate(request);
        return new ContextUsageObservation(ContextBudget.METHOD,estimate,actual,output,read,write,actual==null||actual<=0?null:(double)estimate/actual);
    }
}
