package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContextGuardTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void toolProjectionIsValidJsonAndPreservesProtocolAndOriginalData()throws Exception{
        String raw=json.writeValueAsString(Map.of("productId","product-1","status","UNKNOWN","ingredients",List.of("水","香精","X".repeat(30000))));
        var call=ToolExecutionRequest.builder().id("call-1").name("details").arguments("{}").build();
        var tool=ToolExecutionResultMessage.from(call,raw);
        var request=ChatRequest.builder().messages(UserMessage.from("比较产品"),AiMessage.from(call),tool).build();
        var prepared=ContextGuard.prepare(request,ContextPolicy.defaults());
        var limited=(ToolExecutionResultMessage)prepared.messages().get(2);
        assertEquals("call-1",limited.id());assertEquals("details",limited.toolName());
        assertTrue(json.readTree(limited.text()).path("truncated").asBoolean());
        assertTrue(limited.text().contains("UNKNOWN"));
        assertTrue(ContextBudget.estimate(limited.text())<=8192);
        assertEquals(raw,tool.text());assertTrue(tool.text().contains("香精"));
        assertEquals(request.messages().get(1),prepared.messages().get(1));
    }
    @Test void multipleToolResultsShareTotalBudgetAndUnicodeIsNotSplit(){
        String text="长文本🙂".repeat(6000);
        var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("查询"));
        for(int i=0;i<8;i++)messages.add(ToolExecutionResultMessage.from("c"+i,"searchCatalog",text));
        var result=ContextGuard.prepare(ChatRequest.builder().messages(messages).build(),ContextPolicy.defaults());
        int size=result.messages().stream().filter(m->m instanceof ToolExecutionResultMessage)
                .mapToInt(m->ContextBudget.estimate(((ToolExecutionResultMessage)m).text())).sum();
        assertTrue(size<=16384);
        assertEquals("🙂",ContextBudget.prefix("🙂x",4));assertEquals("",ContextBudget.prefix("🙂",3));
    }
    @Test void overBudgetProtectedInputNeverReachesProvider(){
        var calls=new AtomicInteger();
        ChatModel delegate=new ChatModel(){public ChatResponse doChat(ChatRequest r){calls.incrementAndGet();return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();}};
        var guarded=ContextGuard.wrap(delegate,ContextPolicy.defaults());
        assertThrows(ContextLimitException.class,()->guarded.chat("硬约束".repeat(10000)));
        assertEquals(0,calls.get());
    }
    @Test void confirmedProfileIsNeverTruncated(){
        String profile="已确认过敏原：香精"+"x".repeat(9000);
        var request=ChatRequest.builder().messages(UserMessage.from("查询画像"),ToolExecutionResultMessage.from("c","getConfirmedProfile",profile)).build();
        var prepared=ContextGuard.prepare(request,ContextPolicy.defaults());
        assertEquals(profile,((ToolExecutionResultMessage)prepared.messages().get(1)).text());
    }
    @Test void guardChecksEveryAgentLoopCallRatherThanJustFirstRequest(){
        var calls=new AtomicInteger();
        ChatModel delegate=new ChatModel(){public ChatResponse doChat(ChatRequest r){calls.incrementAndGet();return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();}};
        var guarded=ContextGuard.wrap(delegate,ContextPolicy.defaults());
        guarded.chat("第一轮");
        assertThrows(ContextLimitException.class,()->guarded.chat(ChatRequest.builder().messages(UserMessage.from("第二轮"),
                ToolExecutionResultMessage.from("p","getConfirmedProfile","p".repeat(40000))).build()));
        assertEquals(1,calls.get());
    }
}
