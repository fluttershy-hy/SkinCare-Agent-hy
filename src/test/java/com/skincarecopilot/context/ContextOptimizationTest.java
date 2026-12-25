package com.skincarecopilot.context;

import dev.langchain4j.agent.tool.*;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.*;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContextOptimizationTest {
    static final ContextOptimizationPolicy OPTIONS=new ContextOptimizationPolicy(true,1,.1,"UNSUPPORTED");
    ChatRequest history(){
        var a=ToolExecutionRequest.builder().id("a").name("details").arguments("{\"id\":\"p1\"}").build();
        var b=ToolExecutionRequest.builder().id("b").name("knowledge").arguments("{}").build();
        return ChatRequest.builder().messages(SystemMessage.from("固定系统规则"),UserMessage.from("原始问题"),
                AiMessage.from(a),ToolExecutionResultMessage.from(a,"旧资料".repeat(3000)),
                AiMessage.from(b),ToolExecutionResultMessage.from(b,"最新原文".repeat(100))).build();
    }
    @Test void oldCompleteGroupsCompactButLatestGroupCallIdsAndOriginalRemain(){
        var c=new ToolHistoryCompactor();var raw=history();var plan=c.plan(raw,ContextPolicy.defaults(),OPTIONS);
        assertTrue(((ToolExecutionResultMessage)plan.request().messages().get(3)).text().contains("COMPACTED"));
        assertEquals(raw.messages().get(5),plan.request().messages().get(5));
        assertEquals(raw.messages().get(2),plan.request().messages().get(2));
        assertTrue(((ToolExecutionResultMessage)raw.messages().get(3)).text().contains("旧资料"));
        assertEquals(0,c.committedCount());c.commit(plan);assertEquals(1,c.committedCount());
        assertTrue(plan.afterBytes()<plan.beforeBytes());
    }
    @Test void failedProviderCallDoesNotCommitCompactionState(){
        var c=new ToolHistoryCompactor();var plan=c.plan(history(),ContextPolicy.defaults(),OPTIONS);
        assertEquals(0,c.committedCount()); // Discarding the planned request is a failed/cancelled call.
        var retry=c.plan(history(),ContextPolicy.defaults(),OPTIONS);assertEquals(plan.request(),retry.request());
        c.commit(retry);assertEquals(1,c.committedCount());
    }
    @Test void orphanIncompleteAndDuplicateToolProtocolAreRejected(){
        var c=new ToolHistoryCompactor();var result=ToolExecutionResultMessage.from("orphan","details","x");
        assertThrows(ContextLimitException.class,()->c.plan(ChatRequest.builder().messages(UserMessage.from("q"),result).build(),ContextPolicy.defaults(),OPTIONS));
        var call=ToolExecutionRequest.builder().id("x").name("details").arguments("{}").build();
        assertThrows(ContextLimitException.class,()->c.plan(ChatRequest.builder().messages(UserMessage.from("q"),AiMessage.from(call)).build(),ContextPolicy.defaults(),OPTIONS));
        assertThrows(ContextLimitException.class,()->c.plan(ChatRequest.builder().messages(UserMessage.from("q"),AiMessage.from(call),ToolExecutionResultMessage.from(call,"x"),AiMessage.from(call),ToolExecutionResultMessage.from(call,"x")).build(),ContextPolicy.defaults(),OPTIONS));
    }
    @Test void protectedProfileNeverCompactsAndSwitchCanDisableCompaction(){
        var call=ToolExecutionRequest.builder().id("p").name("getConfirmedProfile").arguments("{}").build();
        var req=history().toBuilder().messages(UserMessage.from("q"),AiMessage.from(call),ToolExecutionResultMessage.from(call,"已确认香精过敏".repeat(100)),AiMessage.from("继续"),history().messages().get(4),history().messages().get(5)).build();
        var plan=new ToolHistoryCompactor().plan(req,ContextPolicy.defaults(),OPTIONS);
        assertEquals(req.messages().get(2),plan.request().messages().get(2));
        var disabled=new ToolHistoryCompactor().plan(history(),ContextPolicy.defaults(),new ContextOptimizationPolicy(false,1,.1,"UNSUPPORTED"));
        assertEquals(history(),disabled.request());
    }
    @Test void normalizedSchemaAndPrefixAreStableAcrossDynamicUserDataWithoutGrantingNewTools(){
        var params=JsonObjectSchema.builder().addStringProperty("z").addStringProperty("a").required("z","a").build();
        var a=ToolSpecification.builder().name("aTool").description("a").parameters(params).build();
        var z=ToolSpecification.builder().name("zTool").description("z").parameters(params).build();
        var x=PromptPrefix.normalize(ChatRequest.builder().messages(SystemMessage.from("固定规则"),UserMessage.from("用户A")) .toolSpecifications(z,a).build());
        var y=PromptPrefix.normalize(ChatRequest.builder().messages(SystemMessage.from("固定规则"),UserMessage.from("用户B")) .toolSpecifications(a,z).build());
        assertEquals(PromptPrefix.fingerprint(x),PromptPrefix.fingerprint(y));
        assertEquals(List.of("aTool","zTool"),x.toolSpecifications().stream().map(ToolSpecification::name).toList());
        assertEquals(2,x.toolSpecifications().size());
        assertNotEquals(PromptPrefix.fingerprint(x),PromptPrefix.fingerprint(x.toBuilder().toolSpecifications(a).build()));
        assertThrows(IllegalArgumentException.class,()->new ContextOptimizationPolicy(true,1,.6,"EXPLICIT_BREAKPOINT"));
    }
    @Test void actualGuardDelegatesCompactedRequestAndDoesNotInventCacheFields(){
        var seen=new ArrayList<ChatRequest>();
        ChatModel delegate=new ChatModel(){public ChatResponse doChat(ChatRequest r){seen.add(r);return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();}};
        ContextGuard.wrap(delegate,ContextPolicy.defaults(),OPTIONS).chat(history());
        assertEquals(1,seen.size());assertTrue(((ToolExecutionResultMessage)seen.get(0).messages().get(3)).text().contains("COMPACTED"));
        assertFalse(seen.get(0).parameters().toString().contains("cache_control"));
    }
    @Test void prefixOnlyAblationDoesNotEnableBudgetOrToolProjectionAndLegacyDisableStaysDisabled(){
        var seen=new ArrayList<ChatRequest>();
        ChatModel delegate=new ChatModel(){public ChatResponse doChat(ChatRequest r){seen.add(r);return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();}};
        var disabled=new ContextPolicy(false,32768,2048,1024,8192,16384,8,16,8192,1024);
        var z=ToolSpecification.builder().name("zTool").description("z").build();
        var a=ToolSpecification.builder().name("aTool").description("a").build();
        var raw=history().toBuilder().toolSpecifications(z,a).maxOutputTokens(5000).build();
        ContextGuard.wrap(delegate,disabled).chat(raw);
        ContextGuard.wrap(delegate,disabled,new ContextOptimizationPolicy(false,1,.6,"AUTOMATIC_PREFIX",false)).chat(raw);
        ContextGuard.wrap(delegate,disabled,new ContextOptimizationPolicy(false,1,.6,"AUTOMATIC_PREFIX",true)).chat(raw);
        for(int i=0;i<2;i++){
            assertEquals(raw.messages(),seen.get(i).messages());
            assertEquals(List.of(z,a),seen.get(i).toolSpecifications());
            assertEquals(5000,seen.get(i).maxOutputTokens());
        }
        assertEquals(raw.messages(),seen.get(2).messages());
        assertEquals(5000,seen.get(2).maxOutputTokens());
        assertEquals(List.of("aTool","zTool"),seen.get(2).toolSpecifications().stream().map(ToolSpecification::name).toList());
    }
}
