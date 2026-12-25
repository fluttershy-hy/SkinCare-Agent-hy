package com.skincarecopilot.context;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.data.message.*;
import java.util.*;

/** Applied to every provider request, including tool round trips and corrections. */
public final class ContextGuard {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ContextGuard.class);
    private ContextGuard(){}
    public static ChatModel wrap(ChatModel delegate,ContextPolicy policy){
        return wrap(delegate,policy,ContextOptimizationPolicy.defaults(policy.enabled()));
    }
    public static ChatModel wrap(ChatModel delegate,ContextPolicy policy,ContextOptimizationPolicy options){
        return wrap(delegate,policy,options,(request,response)->{});
    }
    public static ChatModel wrap(ChatModel delegate,ContextPolicy policy,ContextOptimizationPolicy options,
            java.util.function.BiConsumer<ChatRequest,ChatResponse> completed){
        var compactor=new ToolHistoryCompactor();
        return new ChatModel(){
            @Override public dev.langchain4j.model.chat.request.ChatRequestParameters defaultRequestParameters(){return delegate.defaultRequestParameters();}
            @Override public Set<dev.langchain4j.model.chat.Capability> supportedCapabilities(){return delegate.supportedCapabilities();}
            @Override public ChatResponse doChat(ChatRequest request){
                if(!policy.enabled()){
                    var prepared=options.prefixEnabled()?PromptPrefix.normalize(request):request;
                    var response=delegate.chat(prepared);completed.accept(prepared,response);return response;
                }
                var normalized=options.prefixEnabled()?PromptPrefix.normalize(request):request;
                var plan=compactor.plan(normalized,policy,options);
                var prepared=prepare(plan.request(),policy);
                LOG.info("context prefixVersion={} prefixFingerprint={} cacheMode={} cacheHitVerified=false compactedResults={} beforeEstimate={} afterEstimate={}",
                        PromptPrefix.VERSION,PromptPrefix.fingerprint(prepared),options.cacheMode(),plan.compacted().size(),plan.beforeBytes(),plan.afterBytes());
                var response=delegate.chat(prepared);
                compactor.commit(plan);
                completed.accept(prepared,response);
                return response;
            }
        };
    }
    public static ChatRequest prepare(ChatRequest request,ContextPolicy policy){
        if(!policy.enabled())return request;
        long count=request.messages().stream().filter(m->m instanceof ToolExecutionResultMessage).count();
        int cap=count==0?policy.toolTokens():Math.min(policy.toolTokens(),policy.allToolTokens()/(int)count);
        var messages=new ArrayList<ChatMessage>();int changed=0;
        for(var m:request.messages()){
            if(m instanceof ToolExecutionResultMessage tool){
                if(!tool.hasSingleText())throw new ContextLimitException();
                // Confirmed profile is protected, never truncate a hard constraint.
                if("getConfirmedProfile".equals(tool.toolName()))messages.add(tool);
                else {String text=ToolOutputLimiter.limit(tool.text(),cap);if(!text.equals(tool.text()))changed++;
                    messages.add(ToolExecutionResultMessage.builder().id(tool.id()).toolName(tool.toolName()).text(text).isError(tool.isError()).attributes(tool.attributes()).build());}
            }else messages.add(m);
        }
        long toolSize=messages.stream().filter(m->m instanceof ToolExecutionResultMessage)
                .mapToLong(m->ContextBudget.estimate(((ToolExecutionResultMessage)m).text())).sum();
        if(toolSize>policy.allToolTokens())throw new ContextLimitException();
        if(Thread.currentThread().isInterrupted())throw new ContextLimitException();
        int max=request.maxOutputTokens()==null?policy.outputTokens():Math.min(request.maxOutputTokens(),policy.outputTokens());
        var out=request.toBuilder().messages(messages).maxOutputTokens(max).build();
        int estimated=ContextBudget.estimate(out);
        LOG.info("context countMethod={} estimatedInput={} inputLimit={} projectedToolResults={} messages={}",
                ContextBudget.METHOD,estimated,policy.inputLimit(),changed,messages.size());
        if(estimated>policy.inputLimit())throw new ContextLimitException();
        return out;
    }
}
