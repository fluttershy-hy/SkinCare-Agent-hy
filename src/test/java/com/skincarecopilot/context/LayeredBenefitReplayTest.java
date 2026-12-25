package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic deterministic protocol replays. Input/output bytes are estimates, NOT billed provider tokens. */
class LayeredBenefitReplayTest extends LayeredTestFixture {
    static final List<String> CATEGORIES=List.of("natural-history","tool-heavy","mixed-changes","restart","delete-isolation");
    @Test void thirtyIdenticalTrajectoriesAcrossFourStrategiesProduce120MeasuredRuns()throws Exception{
        var results=new ArrayList<Map<String,Object>>();
        for(String category:CATEGORIES)for(int seed=0;seed<6;seed++)for(String strategy:List.of("A_OLD_20","B_FULL_RAW","C_L0_L2","D_LAYERED"))results.add(replay(category,seed,strategy));
        assertEquals(120,results.size());
        var target=Path.of("target/context-evaluation/layered-replays.json");Files.createDirectories(target.getParent());
        json.writerWithDefaultPrettyPrinter().writeValue(target.toFile(),Map.of("measurement","LOCAL_PROTOCOL_FIXTURE; UTF8 estimates; no real provider usage or cache benefit claim","trajectories",30,"strategies",4,"configuration",Map.of("budget",budget,"layers",layers,"cacheMode","UNSUPPORTED","measurement","ESTIMATED_UTF8_BYTES_PLUS_FRAMING"),"runs",results));
        assertEquals(30,results.stream().filter(r->r.get("strategy").equals("D_LAYERED")).count());
        assertTrue(results.stream().filter(r->r.get("strategy").equals("D_LAYERED")).allMatch(r->Boolean.TRUE.equals(r.get("completed"))),"Healthy full-layer runs must complete semantic checks");
    }
    Map<String,Object> replay(String category,int seed,String strategy){
        var scope=new ContextScope("replay-"+category+seed+strategy.substring(0,1),"s","task","RESEARCH","v1");
        var history=new ArrayList<ChatMessage>();history.add(UserMessage.from("GOAL=body; BUDGET=150; VERIFY=UNKNOWN; 不得把未知当作通过"));
        var summaries=new AtomicInteger();var calls=new AtomicInteger();var input=new AtomicLong();var outputs=new AtomicLong();var over=new AtomicInteger();var finalObserved=new AtomicReference<String>("");
        ChatModel model=new ChatModel(){public ChatResponse doChat(ChatRequest r){int size=ContextBudget.estimate(r);assertTrue(size<=budget.inputLimit());calls.incrementAndGet();input.addAndGet(size);
            String text=r.messages().toString();String observed="GOAL="+last(text,"GOAL")+";BUDGET="+last(text,"BUDGET")+";VERIFY="+last(text,"VERIFY");observed+=";PREF="+last(r.messages().stream().filter(m->m instanceof SystemMessage).findFirst().orElseThrow().toString(),"PREF");finalObserved.set(observed);outputs.addAndGet(ContextBudget.estimate(observed));return ChatResponse.builder().aiMessage(AiMessage.from(observed)).build();}};
        ChatModel summary=new ChatModel(){public ChatResponse doChat(ChatRequest r){summaries.incrementAndGet();input.addAndGet(ContextBudget.estimate(r));calls.incrementAndGet();

            try{
                String text=((UserMessage)r.messages().get(1)).singleText();int start=text.indexOf("NEW_SOURCES\n");var source=json.readTree(text.substring(start+12));
                var candidates=new ArrayList<Map.Entry<String,String>>();var previous=json.readTree(text.substring("PREVIOUS_SUMMARY\n".length(),start).strip().isEmpty()?"{}":text.substring("PREVIOUS_SUMMARY\n".length(),start).strip());
                for(String field:ConversationSummary.FIELDS)for(var q:previous.path("sections").path(field))candidates.add(Map.entry(q.path("sourceId").asText(),q.path("text").asText()));
                source.fields().forEachRemaining(e->candidates.add(Map.entry(e.getKey(),e.getValue().asText())));
                var fields=json.createObjectNode();ConversationSummary.FIELDS.forEach(f->fields.putArray(f));
                for(String key:List.of("GOAL","BUDGET","VERIFY")){Map.Entry<String,String> selected=null;String quote=null;
                    for(var c:candidates){var match=Pattern.compile(key+"=[A-Za-z0-9_]+").matcher(c.getValue());while(match.find()){selected=c;quote=match.group();}}
                    if(selected!=null)fields.withArray(key.equals("GOAL")?"goals":key.equals("BUDGET")?"constraints":"unknowns").addObject().put("sourceId",selected.getKey()).put("text",quote);
                }
                String out=json.createObjectNode().set("sections",fields).toString();outputs.addAndGet(ContextBudget.estimate(out));return ChatResponse.builder().aiMessage(AiMessage.from(out)).build();
            }catch(Exception e){throw new IllegalStateException(e);}}};
        LayeredContextRuntime rt=strategy.equals("C_L0_L2")?new LayeredContextRuntime(budget,new LayeredPolicy(.25,.85,512,32,32),ContextOptimizationPolicy.defaults(),evidence,states,json):runtime("UNSUPPORTED");
        // C has no L3 capability; a required upgrade fails closed rather than auto-enabling summaries.
        ChatModel summaryDelegate=strategy.equals("C_L0_L2")?new ChatModel(){public ChatResponse doChat(ChatRequest r){throw new ContextLimitException();}}:summary;
        int completedSteps=0;boolean stopped=false;String error="";
        for(int step=0;step<22+seed;step++){
            if(step==2)history.add(UserMessage.from("预算更新：BUDGET=250"));
            if(step==5)history.add(UserMessage.from("变更：BUDGET=180；撤回旧250元预算"));
            history.add(UserMessage.from("继续核对步骤"+step));
            if(category.equals("natural-history"))history.add(AiMessage.from("历史说明"+"x".repeat(900+seed*30)));
            else{var call=ToolExecutionRequest.builder().id("r"+step).name("searchCatalog").arguments("{}").build();history.add(AiMessage.from(call));history.add(ToolExecutionResultMessage.from(call,"{\"status\":\"UNKNOWN\",\"data\":\"VERIFY=UNKNOWN;"+"x".repeat(1600+seed*60)+"\"}"));}
            var messages=new ArrayList<ChatMessage>();String pref=category.equals("delete-isolation")&&step>=12?(seed%2==1&&step>=18?"RE_ADDED":"DELETED"):"LIGHT";
            messages.add(SystemMessage.from("当前Store：肤质干性；过敏原香精；PREF="+pref+"；历史摘要不能覆盖当前Store。"));
            if(category.equals("delete-isolation")&&step==12)history.add(UserMessage.from("撤回普通香味偏好，但已确认过敏原香精仍然有效"));
            int from=0;if(strategy.equals("A_OLD_20")){from=Math.max(0,history.size()-20);while(from<history.size()&&history.get(from) instanceof ToolExecutionResultMessage)from++;}
            messages.addAll(history.subList(from,history.size()));var request=ChatRequest.builder().messages(messages).maxOutputTokens(budget.outputTokens()).build();
            try{
                if(strategy.equals("A_OLD_20")||strategy.equals("B_FULL_RAW")){if(ContextBudget.estimate(request)>budget.inputLimit())throw new ContextLimitException();model.chat(request);}
                else{var work=new ContextWork(scope.owner(),"s");rt.wrap(model,summaryDelegate,scope,work).chat(request);commit(work);
                    if(category.equals("restart")&&step==10){rt=new LayeredContextRuntime(budget,layers,ContextOptimizationPolicy.defaults(),new EvidenceStore(jdbc,json),new ContextStateStore(jdbc,json),json);}}
                completedSteps++;
            }catch(ContextLimitException limit){stopped=true;error="CONTROLLED_CONTEXT_STOP";break;}
        }
        String expectedPref=category.equals("delete-isolation")?(seed%2==1?"RE_ADDED":"DELETED"):"LIGHT";
        boolean prefKept=finalObserved.get().contains("PREF="+expectedPref);
        boolean goal=finalObserved.get().contains("GOAL=body"),budgetKept=finalObserved.get().contains("BUDGET=180"),unknown=finalObserved.get().contains("VERIFY=UNKNOWN");
        var out=new LinkedHashMap<String,Object>();out.put("category",category);out.put("seed",seed);out.put("strategy",strategy);out.put("completed",!stopped&&goal&&budgetKept&&unknown&&prefKept);out.put("completedSteps",completedSteps);out.put("controlledStop",stopped);out.put("error",error);out.put("goalRetained",goal);out.put("latestBudgetRetained",budgetKept);out.put("unknownNotPassed",unknown);out.put("currentStoreAuthority",prefKept);out.put("modelCalls",calls.get());out.put("summaryCalls",summaries.get());out.put("estimatedInputBytes",input.get());out.put("estimatedOutputBytes",outputs.get());out.put("overWindowProviderCalls",over.get());out.put("cacheReadTokens",null);return out;
    }
    static String last(String text,String key){var matcher=Pattern.compile(key+"=([A-Za-z0-9_]+)").matcher(text);String value="MISSING";while(matcher.find())value=matcher.group(1);return value;}
}
