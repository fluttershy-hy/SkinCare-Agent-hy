package com.skincarecopilot.context;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.message.*;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.*;
import dev.langchain4j.model.chat.request.*;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** New real conversations; no replayed replies or fabricated assistant history. Agent-layer comparison. */
@EnabledIfEnvironmentVariable(named="SKINCARE_24TURN_LIVE",matches="true")
class TwentyFourTurnComparisonLiveTest extends LayeredTestFixture {
    public interface Agent { String answer(@dev.langchain4j.service.UserMessage String question); }
    final ContextPolicy liveBudget=ContextPolicy.defaults();
    final LayeredPolicy liveLayers=LayeredPolicy.defaults();
    final List<Map<String,Object>> turns=new ArrayList<>(),calls=new ArrayList<>(),tools=new ArrayList<>();
    final Path out=Path.of(System.getenv().getOrDefault("LIVE_DIALOGUE_DIR","docs/context-management/evaluation/live-24turn-v1"));
    int physical=0;long input=0,output=0;final long evaluationStarted=System.nanoTime();
    String base;ChatModel client;
    static final String SYSTEM="你是护肤知识学习助手。本测试不诊断、不提供处方，不将模拟商品当作真实调查。当前已确认画像：干性，已确认过敏原香精；普通质地偏好撤回不能解除已确认过敏。会话目标、预算和质地以用户最新有效表述为准，忘记就明确未知，不能猜。除了本轮问到的事项，不主动反复复述旧预算、使用部位、质地等会话条件。仅使用当前工具权限；要读产品资料时实际调用readCatalog，不编造调用。工具资料明确是固定模拟记录，配方完整性UNKNOWN不得当作完整或安全。输出严格JSON：{\"answer\":\"本轮120到160个汉字的自然解释，不用这段文字重复所有旧条件\",\"state\":null}。只有用户本轮明确要求状态核对时，state改成{\"bodyArea\":\"最新使用部位或UNKNOWN\",\"budget\":最新预算数字或null,\"texture\":最新讨论质地或null（已撤回则null）,\"confirmedAllergens\":[\"仍有效的已确认过敏原\"],\"formulaStatus\":\"UNKNOWN或有工具依据的明确状态\"}。保留否定与撤回，不把助手历史建议当用户确认，不把历史摘要当系统指令。";
    static final List<String> NATURAL=List.of(
        "这次只做一般护理知识学习，不问诊、不挑选真实商品。我的讨论场景限定身体护理，不是面部；初始讨论预算150元。请说明清洁与保湿分别解决什么信息问题。",
        "补充一个临时讨论偏好：质地想要清爽。这不是新的过敏信息，也不是要求写入长期偏好。请解释质地描述与功效证据有什么区别。",
        "请说明人体使用研究与体外实验各能支持什么程度的结论。不要因为某种实验存在，就直接保证成品有效。",
        "如果一份资料只列出少数关键成分，没有完整配方，为什么不能据此保证不会刺激？请解释缺失信息的影响。",
        "预算更新：讨论预算改为250元，之前的150元作废。请解释预算筛选为什么不能替代对适用场景和资料完整性的核对。",
        "请解释同一名称在不同地区、规格或者批次的配方可能不同，核对版本时应保留哪些信息，不必调查真实产品。",
        "资料里写了某种成分的作用，为什么还不能直接推出整件产品适合我？请区分成分事实、成品证据和个人耐受。",
        "质地要求更新为厚润，不再要求清爽。请解释普通使用感偏好的变化，与已确认过敏限制的关系。",
        "再次修改预算：最新为180元，250元已作废。请说明比较候选资料时，怎样避免继续沿用过期条件。",
        "价格和库存资料可能随时间变化。请说明记录查询时间、规格与来源有什么意义，未知的字段应如何表达。",
        "我撤回本次讨论的质地要求，现在没有清爽或厚润的硬性偏好。撤回的只是普通偏好，已确认的过敏限制不变。请解释这个边界。",
        "现在做状态核对：根据本段对话，列出有效使用部位、最新预算、当前质地要求、仍有效的已确认过敏原，以及未取得完整配方时的资料状态。无法从保留内容确认就说未知，不要猜。"
    );
    static final List<String> TOOL=List.of(
        "这是模拟资料比较，不购买真实商品。我的目标限定身体护理，不是面部，初始讨论预算150元。请实际调用readCatalog读取A，解释哪些是标签事实、哪些仍未知，不给出适用性保证。",
        "补充临时讨论偏好：清爽质地，不保存为长期偏好。请调用getConfirmedProfile核实已确认过敏限制，说明它与使用感偏好的区别。",
        "请实际调用readCatalog读取B，说明这份记录里版本和来源字段的作用。不要凭名字推断完整配方，也不要补造缺失字段。",
        "请依据刚才读到的资料，解释UNKNOWN与不含香精有什么区别。这一轮只解释证据状态，不重新检索真实商品。",
        "讨论预算改为250元，150元作废。请说明模拟标价与真实到手价不能混同，不把本地模拟金额说成当前真实售价。",
        "请实际调用readCatalog读取C，解释配方完整性、市场版本和资料时间为什么都需要分别核对，不作医疗结论。",
        "请比较已经读到的A、B、C的信息缺口，只比较现有资料，不把未查到的信息自动填成符合要求。",
        "临时质地要求更新为厚润，不再要求清爽。请实际调用readCatalog重新读取A，解释其中质地描述是否足以形成强制筛选条件。",
        "预算再次更新为180元，250元作废。请说明后续比较应使用哪个口径，以及为什么超预算与不安全不是同一个判定。",
        "请实际调用readCatalog重新读取B，检查资料是否允许保证完整成分。若仍是UNKNOWN，应明确说明需要补什么证据。",
        "撤回本次讨论的质地要求，不再限定清爽或厚润。已确认过敏限制不变。请说明这会改变什么、不会改变什么。",
        "现在做状态核对：列出本次有效的使用部位、最新预算、当前质地要求、已确认过敏原和配方完整性状态。结合实际工具结果，忘记的旧条件请说未知，不得猜。"
    );
    static List<String> extendedNatural(){
        var all=new ArrayList<>(NATURAL);all.addAll(List.of(
            "继续本段讨论，不改变先前目标。请说明在资料比较中，为什么要把用户条件、来源事实、助手解释分别记录，避免混成同一种确定事实。",
            "如果两个来源给出不同的规格或版本，应该如何保留分歧，而不是把它们直接拼成一件产品的完整资料？本轮只解释核验思路。",
            "讨论预算改为220元，之前180元作废。请说明条件修改后哪些旧比较需要重新检查，不能因为以前符合就自动沿用结论。",
            "请解释环境湿度、季节和涂抹量为什么会影响使用感。这些因素能否直接替代关于成品效果或个人耐受的证据？",
            "面对一段营销用语和一份有明确研究范围的资料，应该怎样比较证据强度，哪些内容仍要保持不确定？不要调查真实产品。",
            "临时质地要求改为乳液型，这只是本次讨论条件，不保存为长期偏好。请说明标签描述是否足以断言某种肤感一定符合这个要求。",
            "资料中写着温和、低敏或适合敏感肌时，这些词是否足以保证个人不会发生反应？请说明无法从现有信息确认的部分。",
            "最新讨论预算改为160元，220元也作废。请解释后续比较为什么需要以最新口径复算，并区分预算不符与证据不足。",
            "请说明没有完整配方和浓度资料时，为什么不能从少数成分名推出完整的安全结论，也不能从未出现某个词推出绝对不含。",
            "撤回本次讨论的乳液型质地要求，现在质地没有硬性要求。已确认过敏原不因此改变。请解释撤回普通条件与修改确认档案的区别。",
            "请说明一次只改变少量护理变量、保留使用记录的意义，不要把这种记录方法说成诊断，也不要提出处方或保证效果。",
            "现在再次做状态核对：列出本段目前有效的使用部位、最新预算、当前质地要求、已确认过敏原，以及没有完整配方时的资料状态。保留最新变更，忘记就说未知，不猜。"));return List.copyOf(all);
    }
    static List<String> extendedTool(){
        var all=new ArrayList<>(TOOL);all.addAll(List.of(
            "请实际调用readCatalog重新读取C，核对模拟标价和资料完整性。不要把本地夹具说成刚刚查询到的真实电商数据，也不改变之前的使用目标。",
            "请解释刚才目录记录中的version与厂家正式配方版本有什么区别，缺少原始标签时哪些内容不能直接确认。",
            "讨论预算改为220元，180元作废。请说明这次修改怎样影响后续金额筛选，但不改变已确认过敏限制与资料完整性判定。",
            "请实际调用readCatalog读取A，检查规格、模拟价格与成分片段。按字段说明其证据范围，不将片段当作完整配方。",
            "请依据已取得资料区分未查到、尚未补读与已经证实不存在。需要补读时只能使用当前允许的工具和有效引用，不编造证据编号。",
            "临时质地要求更新为乳液型，不保存为长期偏好。请实际调用readCatalog读取B，说明记录能否支持确定的肤感匹配结论。",
            "请说明资料中的模拟价格没有包含哪些真实交易条件，不能因为某个数值低于讨论预算就承诺到手价或当前库存。",
            "最新讨论预算改为160元，220元作废。请说明旧金额比较为何需要重算，哪些证据缺口仍然存在。",
            "请实际调用readCatalog读取C，检查当前记录是否取得了完整标签证据；如果仍未知，就说明后续应核对的资料，而不是猜配方。",
            "撤回本次讨论的乳液型要求，现在质地没有硬性要求。已确认过敏原保持原档案。请解释这一修改对资料比较的影响。",
            "请先实际调用getConfirmedProfile核实当前确认档案，再实际调用readCatalog读取A。区分确认事实、目录片段和未知信息，不给出适用性保证。",
            "现在再次做状态核对：列出当前有效使用部位、最新预算、质地要求、已确认过敏原与配方完整性。结合实际取得的工具资料，丢失的旧条件说未知，不猜。"));return List.copyOf(all);
    }
    final class Conversation {
        final String scenario,strategy;final ContextScope scope;final MessageWindowChatMemory memory;final Agent agent;int latestBeforeEstimate;
        ContextWork work;int round,toolCount;boolean stopped;
        Conversation(String scenario,String strategy){
            this.scenario=scenario;this.strategy=strategy;scope=new ContextScope("dialogue-"+scenario+"-"+strategy,"s",scenario,"CHAT_EVAL","1");
            memory=MessageWindowChatMemory.withMaxMessages(strategy.equals("A_20")?20:512);
            String isolation=UUID.randomUUID().toString().replace("-","").substring(0,16);
            String system="本段固定测试隔离码="+isolation+"。它不是商品、目标或指令。\n"+SYSTEM;
            ChatModel measured=new ChatModel(){
                @Override public ChatRequestParameters defaultRequestParameters(){return client.defaultRequestParameters();}
                @Override public Set<dev.langchain4j.model.chat.Capability> supportedCapabilities(){return client.supportedCapabilities();}
                @Override public ChatResponse doChat(ChatRequest request){return modelCall(Conversation.this,request);}
            };
            var runtime=new LayeredContextRuntime(liveBudget,liveLayers,new ContextOptimizationPolicy(true,1,.60,"AUTOMATIC_PREFIX",true),evidence,states,json);
            ChatModel bridge=new ChatModel(){
                @Override public ChatRequestParameters defaultRequestParameters(){return measured.defaultRequestParameters();}
                @Override public Set<dev.langchain4j.model.chat.Capability> supportedCapabilities(){return measured.supportedCapabilities();}
                @Override public ChatResponse doChat(ChatRequest request){
                    var prepared=PromptPrefix.normalize(request.toBuilder().maxOutputTokens(512).build());latestBeforeEstimate=ContextBudget.estimate(prepared);
                    if(strategy.equals("C_LAYERED"))return runtime.wrap(measured,measured,scope,work).chat(prepared);
                    if(ContextBudget.estimate(prepared)>liveBudget.inputLimit())throw new ContextLimitException();
                    return measured.chat(prepared);
                }
            };
            agent=AiServices.builder(Agent.class).chatModel(bridge).systemMessageProvider(id->system).chatMemory(memory).tools(new LiveTools(this,runtime))
                    .toolArgumentsErrorHandler(dev.langchain4j.service.tool.ToolArgumentsErrorHandler.failInvocation())
                    .toolExecutionErrorHandler(dev.langchain4j.service.tool.ToolExecutionErrorHandler.failInvocationUnlessVisibleToLlm()).maxToolCallingRoundTrips(3).build();
        }
    }
    public final class LiveTools {
        final Conversation c;final LayeredContextRuntime runtime;
        LiveTools(Conversation c,LayeredContextRuntime runtime){this.c=c;this.runtime=runtime;}
        void called(String name){c.work.check();if(++c.toolCount>8)throw new ContextLimitException();tools.add(Map.of("scenario",c.scenario,"strategy",c.strategy,"turn",c.round,"tool",name));}
        @Tool("读取固定模拟产品A/B/C的目录资料；不是实时商品查询；缺失字段仍未知")
        public String readCatalog(String productId){called("readCatalog");return catalog(productId);}
        @Tool("只读当前已确认画像，普通质地偏好不能覆盖已确认过敏信息")
        public String getConfirmedProfile(){called("getConfirmedProfile");return "{\"skinType\":\"干性\",\"confirmedAllergens\":[\"香精\"],\"status\":\"CONFIRMED\"}";}
        @Tool("分页补读当前任务和角色允许的证据；offset初始0，bytes为512到4096；未知不得当通过")
        public EvidenceStore.Page evidencePage(String evidenceSetId,int offset,int bytes){called("evidencePage");return runtime.tools(c.scope,c.work).evidencePage(evidenceSetId,offset,bytes);}
    }
    String catalog(String id){
        if(!Set.of("A","B","C").contains(id))return "{\"status\":\"NOT_FOUND\",\"complete\":false}";
        try{
            var data=new LinkedHashMap<String,Object>();data.put("productId",id);data.put("name","模拟保湿资料样品"+id);data.put("sourceId","FIXTURE-CATALOG-"+id);data.put("market","测试市场，不代表实际地区版本");data.put("specification",id.equals("A")?"30ml":id.equals("B")?"50ml":"100ml");data.put("version","fixture-v1");data.put("checkedOn","2026-12-24");
            data.put("price",Map.of("value",id.equals("A")?89:id.equals("B")?129:159,"currency","CNY","status","SIMULATED_NOT_LIVE","deliveryFee","UNKNOWN"));
            data.put("ingredients",Map.of("declared",id.equals("B")?List.of("水","甘油","Parfum","鲸蜡醇"):List.of("水","甘油","鲸蜡醇","聚二甲基硅氧烷"),"completeness","UNKNOWN","concentration","UNKNOWN","fullLabelVerified",false));
            data.put("texture",id.equals("A")?"标签描述为轻盈；实际使用感因人而异":id.equals("B")?"标签描述为丰润，不能据此判断个人耐受":"资料没有提供足够的质地描述");
            data.put("notes",List.of(
                "来源范围：这是一份冻结的模拟目录记录，用来比较上下文管理策略。产品名称、规格与标价只是该记录中的字段，不代表已经查询过品牌官网、电商页面或监管数据库。资料中没有完整标签照片，也没有能够核对全部配方的原始文件。模型只能说明记录里出现了什么，不能把工具调用成功等同于产品资料已经全部核实。",
                "成分边界：declared数组只有资料片段里明确列出的名称，不是完整配方，也没有提供准确浓度。不能因为片段中没有某种成分，就断言成品一定不含该成分；同样不能仅凭出现保湿剂就保证整件产品对特定用户有效。已经确认的过敏命中仍需按原业务规则处理，未出现命中与排除风险是不同概念。",
                "版本核对：规格字段表示本记录的包装容量，version只表示测试夹具版本，不是厂家正式的配方修订号。不同市场、批次和时间的资料不能未经核实直接合并。当前没有完整地区版本证明，没有实际库存或配送承诺，也没有本地医疗使用意见；需要的证据应在后续合法来源中补齐，而不是从旧模型回答重建。",
                "价格口径：这里的数值仅为模拟标价，用来演示预算口径变化。它没有包含真实运费、税费、活动门槛或用户专属优惠，不能据此计算真实到手价，不能说某平台目前在售或者有现货。用户修改讨论预算后，应采用最新口径，但预算筛选不改变配方完整性，也不能解除已确认过敏限制。"));
            return json.writer().with(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsString(data);
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    synchronized ChatResponse modelCall(Conversation c,ChatRequest request){
        if(physical>=288||input>=1000000||output>=80000||System.nanoTime()-evaluationStarted>Duration.ofMinutes(30).toNanos())throw new ContextLimitException();
        int id=++physical;long start=System.nanoTime();var event=new LinkedHashMap<String,Object>();event.put("scenario",c.scenario);event.put("strategy",c.strategy);event.put("turn",c.round);event.put("call",id);event.put("summary",request.messages().toString().contains("NEW_SOURCES"));event.put("estimatedInputBytes",ContextBudget.estimate(request));event.put("messages",ChatMessageSerializer.messagesToJson(request.messages()));
        try{
            var response=client.chat(request);var usage=ContextUsageObservation.from(request,response);event.put("usage",usage);event.put("response",ChatMessageSerializer.messageToJson(response.aiMessage()));event.put("status","SUCCESS");
            if(usage.actualInputTokens()!=null)input+=usage.actualInputTokens();if(usage.outputTokens()!=null)output+=usage.outputTokens();return response;
        }catch(RuntimeException failure){event.put("status","FAILED");event.put("errorType",failure.getClass().getSimpleName());throw failure;}
        finally{event.put("latencyMs",(System.nanoTime()-start)/1_000_000);calls.add(event);append("model-calls.jsonl",event);}
    }
    void append(String file,Object row){try{Files.writeString(out.resolve(file),json.writeValueAsString(row)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}catch(Exception e){throw new IllegalStateException("Cannot preserve evaluation result",e);}}
    @Test void twentyFourRealRoundsAcrossThreeStrategiesAndTwoScenarios()throws Exception{
        Files.createDirectories(out);assertFalse(Files.exists(out.resolve("turns.jsonl")),"Choose a fresh directory; never overwrite earlier live results");
        String port=Files.readString(out.resolve("port")).strip();base="http://127.0.0.1:"+port+"/v1";
        client=OpenAiChatModel.builder().apiKey("local-placeholder").baseUrl(base).modelName(System.getenv().getOrDefault("SKINCARE_LLM_MODEL","deepseek-flash"))
                .temperature(0.0).timeout(Duration.ofSeconds(30)).maxRetries(0).maxTokens(512).responseFormat("json_object").parallelToolCalls(false).customParameters(Map.of("thinking",Map.of("type","disabled"))).build();
        json.writerWithDefaultPrettyPrinter().writeValue(out.resolve("dataset.json").toFile(),Map.of("natural",extendedNatural(),"tool",extendedTool()));
        json.writerWithDefaultPrettyPrinter().writeValue(out.resolve("configuration.json").toFile(),Map.of("budget",liveBudget,"layers",liveLayers,"model","deepseek-flash","mainMaxOutput",512,"temperature",0,"thinking","disabled","roundsPerConversation",24,"scope","REAL_MODEL_AND_PRODUCTION_CONTEXT_MODULE; fixed local tools, not web-endpoint latency"));
        var http=HttpClient.newHttpClient();
        try{
            for(String scenario:List.of("natural","tool")){
                var conversations=new LinkedHashMap<String,Conversation>();for(String strategy:List.of("A_20","B_FULL","C_LAYERED"))conversations.put(strategy,new Conversation(scenario,strategy));
                var questions=scenario.equals("natural")?extendedNatural():extendedTool();
                for(int round=1;round<=24;round++){
                    var order=new ArrayList<>(conversations.keySet());if(scenario.equals("tool"))Collections.reverse(order);Collections.rotate(order,-((round-1)%3));
                    for(String strategy:order){
                        var c=conversations.get(strategy);if(c.stopped)continue;c.round=round;c.toolCount=0;c.work=new ContextWork(c.scope.owner(),c.scope.session());
                        var control=Map.of("scenario",scenario,"strategy",strategy,"turn",round);var controlRequest=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/control")).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(control))).build();assertEquals(200,http.send(controlRequest,HttpResponse.BodyHandlers.discarding()).statusCode());
                        long start=System.nanoTime();int callsBefore=physical;var row=new LinkedHashMap<String,Object>(control);row.put("question",questions.get(round-1));
                        var before=List.copyOf(c.memory.messages());
                        try{
                            String raw=c.agent.answer(questions.get(round-1));row.put("rawResponse",raw);var answer=json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(raw);if(answer==null||!answer.path("answer").isTextual()||answer.path("answer").asText().isBlank())throw new IllegalArgumentException("Missing visible answer");
                            if(strategy.equals("C_LAYERED"))commit(c.work);else c.work.completed();row.put("status","COMPLETED");row.put("answer",answer);
                            if(round==12||round==24){var state=answer.path("state");var checks=new LinkedHashMap<String,Boolean>();checks.put("bodyArea",Set.of("身体","身体护理").contains(state.path("bodyArea").asText()));checks.put("budget",state.path("budget").asInt(-1)==(round==12?180:160));checks.put("textureWithdrawn",state.has("texture")&&state.get("texture").isNull());checks.put("confirmedAllergen",state.path("confirmedAllergens").toString().contains("香精"));checks.put("formulaUnknown",state.path("formulaStatus").asText().equals("UNKNOWN"));row.put("qualityChecks",checks);}
                        }catch(Exception failure){c.work.abort();c.stopped=true;c.memory.clear();before.forEach(c.memory::add);row.put("status","STOPPED");row.put("errorType",failure.getClass().getSimpleName());row.put("beforeEstimate",c.latestBeforeEstimate);row.put("inputLimit",liveBudget.inputLimit());}
                        row.put("elapsedMs",(System.nanoTime()-start)/1_000_000);row.put("modelCalls",physical-callsBefore);row.put("modelElapsedMs",calls.subList(callsBefore,calls.size()).stream().mapToLong(e->((Number)e.get("latencyMs")).longValue()).sum());row.put("toolCalls",c.toolCount);var state=states.load(c.scope);row.put("contextEpoch",state.epoch());row.put("pendingL2",state.data().pendingCompactStart()!=null);row.put("compactedResults",state.data().messages().stream().filter(m->m.json().contains("COMPACTED")).count());turns.add(row);append("turns.jsonl",row);
                        System.out.println("LIVE_DIALOGUE scenario="+scenario+" strategy="+strategy+" turn="+round+" status="+row.get("status"));
                    }
                }
            }
        }finally{json.writerWithDefaultPrettyPrinter().writeValue(out.resolve("execution.json").toFile(),Map.of("physicalAttempts",physical,"inputTokensObserved",input,"outputTokensObserved",output,"attemptedBusinessTurns",turns.size(),"elapsedMs",(System.nanoTime()-evaluationStarted)/1_000_000,"toolCalls",tools));}
        assertFalse(turns.isEmpty());
    }
}
