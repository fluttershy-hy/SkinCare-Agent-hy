package com.skincarecopilot.context;

import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit semantic golden fixture. Proves preservation/assembly contracts, not real-model classification accuracy. */
class SummarySemanticContractTest extends LayeredTestFixture {
    @Test void allNineApplicableFieldsSurviveAndIrrelevantQuestionsDoNotBecomeCandidates(){
        var labels=new LinkedHashMap<String,String>();labels.put("goals","目标：给身体购买保湿乳");labels.put("constraints","硬条件：预算180元，只能身体用");labels.put("candidates","候选：保湿乳A，30ml，来源E1");labels.put("corrections","纠错：之前把30ml误读为50ml");labels.put("conclusions","结论：淘汰B，因为已确认香精命中");labels.put("changes","变更：预算从150调整到180元");labels.put("unknowns","未知：A的完整配方尚未核验");labels.put("position","进度：已经检索候选，正在核对版本");labels.put("nextActions","约定：下一步补读E1核对配方版本");
        var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("模拟原任务，当前Store优先"));labels.values().forEach(t->messages.add(UserMessage.from(t)));messages.add(UserMessage.from("普通问题：保湿原理是什么，代号甲乙并不是商品"));
        for(int i=0;i<8;i++)messages.add(AiMessage.from("中性背景"+"x".repeat(1300)));messages.add(UserMessage.from("继续处理"));
        ChatModel classifier=new ChatModel(){public ChatResponse doChat(ChatRequest r){try{
            String input=((UserMessage)r.messages().get(1)).singleText();var sources=json.readTree(input.substring(input.indexOf("NEW_SOURCES\n")+12));var fields=json.createObjectNode();ConversationSummary.FIELDS.forEach(f->fields.putArray(f));
            // Classifier has access only to supplied sources; missing facts cannot be recovered from the fixture map.
            var prefixes=Map.of("目标：","goals","硬条件：","constraints","候选：","candidates","纠错：","corrections","结论：","conclusions","变更：","changes","未知：","unknowns","进度：","position","约定：","nextActions");
            sources.fields().forEachRemaining(source->{String text=source.getValue().asText();for(var rule:prefixes.entrySet())if(text.startsWith(rule.getKey()))fields.withArray(rule.getValue()).addObject().put("sourceId",source.getKey()).put("text",text);});
            return ChatResponse.builder().aiMessage(AiMessage.from(json.createObjectNode().set("sections",fields).toString())).build();
        }catch(Exception e){throw new IllegalStateException(e);}}};
        var work=new ContextWork(scope.owner(),"s");runtime("UNSUPPORTED").wrap(new ChatModel(){public ChatResponse doChat(ChatRequest r){return ok();}},classifier,scope,work).chat(ChatRequest.builder().messages(messages).build());
        var saved=work.current(scope,states);assertEquals(1,saved.epoch());
        try{var sections=json.readTree(saved.data().summaryJson()).path("sections");for(var fact:labels.entrySet()){assertEquals(1,sections.path(fact.getKey()).size());assertEquals(fact.getValue(),sections.path(fact.getKey()).get(0).path("text").asText());}assertFalse(sections.path("candidates").toString().contains("保湿原理"));}
        catch(Exception e){throw new AssertionError(e);}
    }
}
