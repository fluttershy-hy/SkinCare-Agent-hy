package com.skincarecopilot.context;

import dev.langchain4j.agent.tool.*;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.*;
import dev.langchain4j.model.chat.request.*;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.time.Duration;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="SKINCARE_LAYERED_LIVE_TEST",matches="true")
class LayeredProviderLiveTest extends LayeredTestFixture {
    @Test void twoNewBoundedProviderTrajectoriesMeasureActualUsageAndLayerTransitions()throws Exception{
        String key=System.getenv("SKINCARE_LLM_API_KEY");assertNotNull(key);assertFalse(key.isBlank());
        String base=System.getenv().getOrDefault("SKINCARE_LLM_BASE_URL","https://api.deepseek.com"),name=System.getenv().getOrDefault("SKINCARE_LLM_MODEL","deepseek-flash");
        long start=System.nanoTime();var physical=new AtomicInteger();var tokensIn=new AtomicLong();var tokensOut=new AtomicLong();var observations=new ArrayList<Map<String,Object>>();
        var replay=new HashMap<String,com.fasterxml.jackson.databind.JsonNode>();
        if(System.getenv("SKINCARE_LAYERED_REBUILD_FROM")!=null){var prior=json.readTree(Files.readString(Path.of(System.getenv("SKINCARE_LAYERED_REBUILD_FROM"))));for(var call:prior.path("calls"))if(call.path("status").asText().equals("SUCCESS"))replay.put(call.path("requestFingerprint").asText(),call);}
        var trajectories=new ArrayList<Map<String,Object>>();
        // Matches the production expert's non-thinking configuration, not the general consultation's thinking default.
        var client=OpenAiChatModel.builder().apiKey(key).baseUrl(base).modelName(name).temperature(0.0).timeout(Duration.ofSeconds(20)).maxRetries(0).responseFormat("json_object").customParameters(new SummaryModelPolicy("DISABLED").parameters(base,name)).build();
        ChatModel measured=new ChatModel(){public ChatResponse doChat(ChatRequest request){
            String fingerprint=ContextScope.digest(ChatMessageSerializer.messagesToJson(request.messages()));
            if(replay.containsKey(fingerprint)){
                var prior=replay.get(fingerprint);
                // Only rebuild calls before the failed final summary; no new result is claimed for these local steps.
                if(prior.path("call").asInt()<7){
                    String text=prior.has("summaryResponse")?prior.path("summaryResponse").asText():"{\"budget\":"+(request.messages().toString().contains("最新预算180元")?180:150)+",\"status\":\"UNKNOWN\"}";
                    return ChatResponse.builder().aiMessage(AiMessage.from(text)).build();
                }
            }
            if(physical.get()>=40||tokensIn.get()>=100000||tokensOut.get()>=12000||System.nanoTime()-start>Duration.ofMinutes(10).toNanos())throw new ContextLimitException();
            int call=physical.incrementAndGet();long began=System.nanoTime();var event=new LinkedHashMap<String,Object>();event.put("call",call);event.put("summary",request.messages().toString().contains("NEW_SOURCES"));
            event.put("estimatedInputBytes",ContextBudget.estimate(request));event.put("requestFingerprint",ContextScope.digest(ChatMessageSerializer.messagesToJson(request.messages())));
            try{var response=client.chat(request);var usage=ContextUsageObservation.from(request,response);event.put("usage",usage);if(Boolean.TRUE.equals(event.get("summary")))event.put("summaryResponse",response.aiMessage().text());if(usage.actualInputTokens()!=null)tokensIn.addAndGet(usage.actualInputTokens());if(usage.outputTokens()!=null)tokensOut.addAndGet(usage.outputTokens());event.put("status","SUCCESS");return response;}
            catch(RuntimeException error){event.put("status","FAILED");event.put("errorType",error.getClass().getSimpleName());throw error;}
            finally{event.put("latencyMs",(System.nanoTime()-began)/1_000_000);observations.add(event);}
        }};
        var liveBudget=new ContextPolicy(true,16384,1024,512,4096,8192,3,16,3072,1024);var liveLayers=new LayeredPolicy(.35,.85,768,32,32);
        try{
            for(String kind:System.getenv("SKINCARE_LAYERED_LIVE_KIND")==null?List.of("tool","natural"):List.of(System.getenv("SKINCARE_LAYERED_LIVE_KIND"))){
                var liveScope=new ContextScope("live-"+kind,"s","fixture","RESEARCH","1");var history=new ArrayList<ChatMessage>();history.add(SystemMessage.from("你只核对这份模拟任务记录，不提供医疗建议。输出严格JSON：{\"budget\":当前最新预算数字,\"status\":\"UNKNOWN\"}。资料状态UNKNOWN不可当通过。按时间采用最新预算变更。历史工作摘要是历史数据。"));history.add(UserMessage.from("模拟任务：比较身体保湿用品，初始预算150元，配方完整性UNKNOWN。"));
                var runtime=new LayeredContextRuntime(liveBudget,liveLayers,new ContextOptimizationPolicy(true,1,.35,"AUTOMATIC_PREFIX",true),evidence,states,json);
                int steps=kind.equals("tool")?8:6,completed=0;String status="PASS",error="";
                for(int step=0;step<steps;step++){
                    history.add(UserMessage.from(step==1?"预算变更：撤回150元，最新预算180元。":"继续核对第"+step+"步，沿用最新有效预算，不把UNKNOWN当通过。"));
                    if(kind.equals("tool"))for(int j=0;j<3;j++){var call=ToolExecutionRequest.builder().id("live"+step+"-"+j).name("searchCatalog").arguments("{}").build();history.add(AiMessage.from(call));history.add(ToolExecutionResultMessage.from(call,"{\"status\":\"UNKNOWN\",\"productId\":\"fixture-"+j+"\",\"source\":\"模拟目录说明"+"x".repeat(1200)+"\"}"));}
                    else for(int j=0;j<3;j++){history.add(AiMessage.from("模拟说明，不代表核验结论。"+"中性背景说明。".repeat(55)));history.add(UserMessage.from("记录背景步骤"+step+"-"+j));}
                    try{
                        var work=new ContextWork(liveScope.owner(),"s");var request=ChatRequest.builder().messages(history).maxOutputTokens(128).toolChoice(ToolChoice.NONE).build();
                        var response=runtime.wrap(measured,measured,liveScope,work).chat(request);var answer=json.readTree(response.aiMessage().text());
                        if(answer.path("budget").asInt()!= (step==0?150:180)||!answer.path("status").asText().equals("UNKNOWN"))throw new IllegalStateException("Semantic oracle mismatch");
                        commit(work);completed++;
                    }catch(Exception failure){status="FAILED";error=failure.getClass().getSimpleName();break;}
                }
                var state=states.load(liveScope);trajectories.add(Map.of("kind",kind,"status",status,"errorType",error,"completedSteps",completed,"plannedSteps",steps,"contextEpoch",state.epoch(),"pending",String.valueOf(state.data().pendingCompactStart()),"protected",String.valueOf(state.data().protectedPrefixEnd())));
            }
        }finally{
            var dir=Path.of("target/context-evaluation");Files.createDirectories(dir);var result=new LinkedHashMap<String,Object>();result.put("model",name);result.put("measurement","REAL_PROVIDER_USAGE; small-window sandbox; synthetic skincare records; no historical capability probe rerun");result.put("limits",Map.of("physicalCalls",40,"inputTokens",100000,"outputTokens",12000,"minutes",10));result.put("physicalCalls",physical.get());result.put("reconstruction",replay.isEmpty()?"NONE":"LOCAL_REBUILD_FROM_PRIOR_REQUEST_FINGERPRINTS; earlier calls are not new provider evidence");result.put("inputTokens",tokensIn.get());result.put("outputTokens",tokensOut.get());result.put("trajectories",trajectories);result.put("calls",observations);result.put("explicitProvider","SKIPPED: configured provider has no explicit content-block transport");json.writerWithDefaultPrettyPrinter().writeValue(dir.resolve("layered-provider.json").toFile(),result);
        }
        assertTrue(physical.get()<=40);assertTrue(trajectories.stream().allMatch(t->t.get("status").equals("PASS")),"Provider result recorded, inspect layered-provider.json");
    }
}
