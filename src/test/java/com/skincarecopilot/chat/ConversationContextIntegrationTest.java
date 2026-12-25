package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.*;
import com.skincarecopilot.context.*;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.profile.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:context-integration;DB_CLOSE_DELAY=-1",
        "SKINCARE_CONTEXT_L2_TRIGGER=0.25","SKINCARE_CONTEXT_L3_TRIGGER=0.45","SKINCARE_CONTEXT_SUMMARY_TIMEOUT_SECONDS=1","SKINCARE_CONTEXT_SUMMARY_THINKING=DISABLED","SKINCARE_CONTEXT_RECENT_TURNS=3","SKINCARE_CONTEXT_BATCH_TURNS=12","SKINCARE_RERANK_AUTO=false"})
class ConversationContextIntegrationTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final List<JsonNode> requests=new CopyOnWriteArrayList<>();
    static volatile String summaryMode="ok";
    static final AtomicInteger summaryCalls=new AtomicInteger();
    static final HttpServer server=server();
    @DynamicPropertySource static void config(DynamicPropertyRegistry r){
        r.add("SKINCARE_LLM_API_KEY",()->"test-key");
        r.add("SKINCARE_LLM_BASE_URL",()->"http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
        r.add("SKINCARE_LLM_MODEL",()->"fake-context");
    }
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired ChatWorkflow workflow;
    @Autowired ChatService chat;
    @Autowired ConversationContextService contexts;
    @Autowired ConversationStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired ContextPolicy policy;
    @Autowired ProfileService profiles;
    @MockitoBean KnowledgeService knowledge;
    @BeforeEach void reset(){requests.clear();summaryCalls.set(0);summaryMode="ok";}
    @AfterAll static void stop(){server.stop(0);}

    @Test void summaryAndFinalReplyCommitTogetherAndRestartUsesPersistedSummary()throws Exception{
        String user="ctx-restart";seed(user,8);
        int originalHistoryBytes=store.find(user,"s").stream().mapToInt(t->ContextBudget.estimate(t.question())+ContextBudget.estimate(t.response().answer())).sum();
        profiles.saveConfirmed(user,new ProfileUpdateRequest("干性",List.of("香精"),true));
        var result=workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertEquals("测试回答",result.response().answer());assertEquals(1,summaryCalls.get());
        var summary=store.summary(user,"s");assertNotNull(summary);assertEquals(1,summary.userStatements().size());
        assertEquals(9,store.find(user,"s").size());
        String sent=requests.get(requests.size()-1).toString();
        assertTrue(sent.contains("旧预算150元，后来更正为250元"));assertTrue(sent.contains("香精"));
        assertFalse(sent.contains("历史冗长说明-0"));
        assertTrue(sent.contains("历史冗长说明-7"));
        // New service and registry instances have no old in-memory state.
        var restarted=new ConversationContextService(store,JSON,policy);
        var plan=restarted.prepare(user,"s",new dev.langchain4j.model.chat.ChatModel(){});
        assertTrue(plan.summary().contains("旧预算150元，后来更正为250元"));
        assertNull(plan.candidate());assertEquals(8,plan.history().size());
        assertNull(store.summary("ctx-other-user","s"));
        int afterBytes=ContextBudget.estimate(result.chat.contextPlan.summary());
        for(var m:result.chat.contextPlan.history())afterBytes+=ContextBudget.estimate(m instanceof dev.langchain4j.data.message.UserMessage u?u.singleText():((dev.langchain4j.data.message.AiMessage)m).text());
        assertTrue(afterBytes<originalHistoryBytes);
        var evidence=java.nio.file.Path.of("target/context-evaluation");java.nio.file.Files.createDirectories(evidence);
        JSON.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("summary-fixture.json").toFile(),Map.of(
                "measurement","same historical source range, UTF8 text bytes excluding protocol framing; synthetic fixture, not tokenizer usage",
                "beforeHistoryBytes",originalHistoryBytes,"afterSummaryAndRecentBytes",afterBytes,
                "coveredUserStatements",summary.userStatements().size(),"selectedCriticalUserQuotesPreserved",true,
                "summaryModelCalls",summaryCalls.get(),"modelRequestsCaptured",requests.size(),"providerUsageIsSynthetic",true));
    }
    @Test void summaryThinkingIsDisabledOnWireWithoutChangingMainClient(){
        seed("ctx-thinking-wire",8);
        workflow.execute(new ChatRequest("ctx-thinking-wire","s","什么叫多轮对话"));
        var summary=requests.stream().filter(r->isSummary(r)).findFirst().orElseThrow();
        assertEquals("disabled",summary.path("thinking").path("type").asText());
        assertEquals(1024,summary.path("max_tokens").asInt());
        var main=requests.stream().filter(r->!isSummary(r)).toList();
        assertFalse(main.isEmpty());assertTrue(main.stream().noneMatch(r->r.has("thinking")));
        assertNotNull(store.summary("ctx-thinking-wire","s"));
    }
    @Test void invalidSummaryFallsBackToAllUncoveredHistoryWithoutAdvancingCoverage(){
        String user="ctx-invalid";seed(user,8);summaryMode="invalid";
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertNull(store.summary(user,"s"));assertEquals(9,store.find(user,"s").size());
        assertTrue(requests.get(requests.size()-1).toString().contains("历史冗长说明"));
        assertEquals(1,summaryCalls.get());
    }
    @Test void inventedQuoteIsRejectedAndExternalSummaryFailureDoesNotEraseHistory(){
        String user="ctx-invented";seed(user,8);summaryMode="invented";
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertNull(store.summary(user,"s"));
        summaryMode="unavailable";
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertNull(store.summary(user,"s"));assertEquals(10,store.find(user,"s").size());
    }
    @Test void saveFailureRollsBackSummaryResponseAndConsultationAndInvalidatesMemory(){
        String user="ctx-rollback";seed(user,8);
        jdbc.execute("ALTER TABLE conversation_summary ADD CONSTRAINT context_deny CHECK(user_id <> 'ctx-rollback')");
        try{
            assertThrows(RuntimeException.class,()->workflow.execute(new ChatRequest(user,"s","什么叫多轮对话")));
            assertNull(store.summary(user,"s"));assertEquals(8,store.find(user,"s").size());
            assertNull(chat.snapshot(new ConversationId(user,"s")).consultation());
        }finally{jdbc.execute("ALTER TABLE conversation_summary DROP CONSTRAINT context_deny");}
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertEquals(1,store.summary(user,"s").version());assertEquals(9,store.find(user,"s").size());
    }
    @Test void optimisticSummaryConflictRollsBackNewReply(){
        String user="ctx-conflict";seed(user,8);
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        var current=store.summary(user,"s");
        var stale=new ConversationSummary.Candidate(0,0,current);
        int before=store.find(user,"s").size();
        assertThrows(RuntimeException.class,()->store.saveChatWithSummary(user,"s","不应提交",new ChatResponse("不应提交"),null,null,stale));
        assertEquals(before,store.find(user,"s").size());assertEquals(current,store.summary(user,"s"));
    }
    @Test void boundedHistoryQueriesAreOrderedScopedAndIncremental(){
        String user="ctx-query";seed(user,20);seed("ctx-query-other",4);
        var recent=store.recent(user,"s",3);assertEquals(3,recent.size());
        assertTrue(recent.get(0).id()<recent.get(2).id());
        var after=store.after(user,"s",recent.get(0).id(),2);assertEquals(2,after.size());
        assertEquals(recent.get(1).id(),after.get(0).id());
        assertThrows(IllegalArgumentException.class,()->store.recent(user,"s",1000));
    }
    @Test void excessiveBacklogStopsWithoutOverWindowProviderCallOrHistoryDeletion(){
        String user="ctx-backlog";seed(user,200);
        var result=workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertTrue(result.degraded());assertTrue(requests.size()<=1);assertTrue(requests.stream().allMatch(ConversationContextIntegrationTest::isSummary));assertNull(store.summary(user,"s"));
        assertEquals(201,store.find(user,"s").size());
    }
    @Test void multipleSummariesUsePreviousValidSummaryAndOnlyNewCoverage(){
        String user="ctx-multiple";seed(user,8);workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        var first=store.summary(user,"s");assertNotNull(first);seed(user,8);requests.clear();
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));var second=store.summary(user,"s");
        assertEquals(first.version()+1,second.version());assertTrue(second.coveredThrough()>first.coveredThrough());
        var summary=requests.stream().filter(ConversationContextIntegrationTest::isSummary).findFirst().orElseThrow();
        assertTrue(summary.toString().contains("PREVIOUS_SUMMARY"));
        assertTrue(second.userStatements().stream().anyMatch(q->q.text().contains("更正为250元")));
        assertEquals(second.userStatements().size(),new HashSet<>(second.userStatements()).size());
    }
    @Test void currentProfileAndRecommendationStateOverrideHistoricalSummary(){
        String user="ctx-authority";seed(user,8);
        var needs=new com.skincarecopilot.recommendation.Recommendation.Requirements(2,"干性","保湿","面霜",List.of(),new java.math.BigDecimal("250"),"CNY",null,null,List.of(),null,"偏远",1,true,null);
        var state=new ChatService.SessionState(null,null,new com.skincarecopilot.recommendation.Recommendation.State(needs,List.of(),"key",null,List.of()));
        store.saveChat(user,"s","旧条件已更新",new ChatResponse("已更新"),state,null);
        profiles.saveConfirmed(user,new ProfileUpdateRequest("干性",List.of("香精"),true));
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        String sent=requests.get(requests.size()-1).toString();
        assertTrue(sent.contains("budget=250"));assertTrue(sent.contains("deliveryRegion=偏远"));
        assertTrue(sent.contains("已确认过敏原：香精"));assertTrue(sent.contains("当前推荐条件（覆盖旧条件）"));
        assertEquals(2,store.state(user,"s").recommendation().requirements().revision());
    }
    @Test void authenticatedHttpEntryRunsSummaryAndStillChecksOwnership()throws Exception{
        var csrf=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/csrf")).andReturn();
        var cookie=csrf.getResponse().getCookie("XSRF-TOKEN");
        String token=JSON.readTree(csrf.getResponse().getContentAsString()).path("token").asText();
        var registered=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register")
                .cookie(cookie).header("X-XSRF-TOKEN",token).contentType("application/json")
                .content("{\"username\":\"context_http\",\"password\":\"context-test-password\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        String user=JSON.readTree(registered.getResponse().getContentAsString()).path("userId").asText();
        var session=(org.springframework.mock.web.MockHttpSession)registered.getRequest().getSession(false);
        seed(user,8);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/chat")
                .session(session).cookie(cookie).header("X-XSRF-TOKEN",token).contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("userId",user,"sessionId","s","message","什么叫多轮对话"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        assertNotNull(store.summary(user,"s"));
        int before=requests.size();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/chat")
                .session(session).cookie(cookie).header("X-XSRF-TOKEN",token).contentType("application/json")
                .content("{\"userId\":\"someone_else\",\"sessionId\":\"s\",\"message\":\"你好\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        assertEquals(before,requests.size());
    }
    @Test void summaryHttpTimeoutKeepsOriginalUncoveredHistory(){
        String user="ctx-timeout";seed(user,8);summaryMode="slow";
        var result=workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertEquals("测试回答",result.response().answer());assertTrue(result.degraded());
        assertNull(store.summary(user,"s"));assertEquals(1,summaryCalls.get());
    }
    static boolean isSummary(JsonNode request){return request.path("messages").toString().contains(SummaryInstructions.MARKER);}
    @Test void summaryUsesOnlyPreviousSummaryAndUncoveredSourcesWithTailInstruction()throws Exception{
        String user="ctx-source-unique";seed(user,8);workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        var summary=requests.stream().filter(ConversationContextIntegrationTest::isSummary).findFirst().orElseThrow();
        assertEquals(3,summary.path("messages").size());assertTrue(summary.path("tools").isMissingNode()||summary.path("tools").isEmpty());
        assertTrue(summary.path("messages").get(2).path("content").asText().startsWith(SummaryInstructions.MARKER));
        assertEquals("none",summary.path("tool_choice").asText());assertEquals("disabled",summary.path("thinking").path("type").asText());
        assertFalse(summary.toString().contains("getConfirmedProfile"));assertNotNull(store.summary(user,"s"));
    }
    @Test void externalSqlHistoryIsIncludedOnceWithoutReplayingCachedMainRequest(){
        String user="ctx-sql-boundary";seed(user,8);store.save(user,"s","chat","外部新增边界",new ChatResponse("外部新增答案"));
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        var main=requests.stream().filter(r->!isSummary(r)).reduce((a,b)->b).orElseThrow();
        long occurrences=main.path("messages").findValuesAsText("content").stream().filter(t->t.equals("外部新增边界")).count();
        assertEquals(1,occurrences);assertNotNull(store.summary(user,"s"));
    }
    @Test void oversizedPrefixFallsBackWithoutRewritingOrEvictingHistory()throws Exception{
        String user="ctx-prefix-size";seed(user,8);
        long latest=store.recent(user,"s",1).get(0).id();
        var raw=dev.langchain4j.model.chat.request.ChatRequest.builder().messages(dev.langchain4j.data.message.UserMessage.from("长".repeat(15000))).build();
        var seen=new ArrayList<dev.langchain4j.model.chat.request.ChatRequest>();
        var model=new dev.langchain4j.model.chat.ChatModel(){
            public dev.langchain4j.model.chat.response.ChatResponse doChat(dev.langchain4j.model.chat.request.ChatRequest r){
                seen.add(r);var fields=JSON.createObjectNode();ConversationSummary.FIELDS.forEach(f->fields.putArray(f));
                return dev.langchain4j.model.chat.response.ChatResponse.builder().aiMessage(dev.langchain4j.data.message.AiMessage.from(JSON.createObjectNode().set("sections",fields).toString())).build();
            }
        };
        var plan=contexts.prepare(user,"s",model,new MainRequestPrefixCache.Snapshot(latest,raw,dev.langchain4j.data.message.AiMessage.from("原答复")));
        assertNotNull(plan.candidate());assertEquals(3,seen.get(0).messages().size());
        assertEquals(dev.langchain4j.model.chat.request.ToolChoice.NONE,seen.get(0).toolChoice());
        assertEquals(8,store.find(user,"s").size());assertEquals(45000,((dev.langchain4j.data.message.UserMessage)raw.messages().get(0)).singleText().getBytes(StandardCharsets.UTF_8).length);
    }
    @Test void providerToolRequestInSummaryIsRejectedWithoutToolExecution(){
        String user="ctx-summary-tool-denied";seed(user,8);summaryMode="tool";
        var result=workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertTrue(result.degraded());assertNull(store.summary(user,"s"));assertEquals(0,result.metrics().toolCalls());
    }
    @Test void replyAndRuntimeCheckpointRollbackTogether(){
        String user="ctx-checkpoint-rollback";seed(user,8);
        jdbc.execute("ALTER TABLE conversation_turn ADD CONSTRAINT checkpoint_rollback CHECK(question <> '什么叫多轮对话回滚')");
        try{assertThrows(RuntimeException.class,()->workflow.execute(new ChatRequest(user,"s","什么叫多轮对话回滚")));
            assertEquals(8,store.find(user,"s").size());assertNull(store.summary(user,"s"));
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM context_state WHERE owner_id=?",Integer.class,user));
        }finally{jdbc.execute("ALTER TABLE conversation_turn DROP CONSTRAINT checkpoint_rollback");}
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));assertNotNull(store.summary(user,"s"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM context_state WHERE owner_id=?",Integer.class,user));
    }
    @Test void mainProtocolEnvelopeIsUnwrappedBeforeTheSameStrictQuoteChecks(){
        String user="ctx-summary-envelope";seed(user,8);summaryMode="envelope";
        workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertNotNull(store.summary(user,"s"));assertEquals(1,store.summary(user,"s").userStatements().size());
    }
    @Test void zeroCacheReadsDoNotTriggerSummaryForShortSafeHistory(){
        String user="ctx-short-cache-zero";for(int i=0;i<14;i++)workflow.execute(new ChatRequest(user,"s","什么叫多轮对话"));
        assertEquals(0,summaryCalls.get());assertNull(store.summary(user,"s"));assertEquals(14,store.find(user,"s").size());
    }
    void seed(String user,int n){
        for(int i=0;i<n;i++)store.save(user,"s","chat",i==0?"旧预算150元，后来更正为250元；仅身体使用，不是脸部。":"用户原话-"+i,
                new ChatResponse(("历史冗长说明-"+i+"。").repeat(65)));
    }
    static HttpServer server(){
        try{
            var s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            s.createContext("/v1/chat/completions",e->{
                var request=JSON.readTree(e.getRequestBody());requests.add(request);
                boolean summary=isSummary(request);
                String answer="{\"answer\":\"测试回答\",\"nextQuestion\":null}";
                if(summary){
                    summaryCalls.incrementAndGet();
                    if(summaryMode.equals("slow")){try{Thread.sleep(1500);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}}
                    if(summaryMode.equals("unavailable")){e.sendResponseHeaders(503,-1);e.close();return;}
                    var sections=JSON.createObjectNode();ConversationSummary.FIELDS.forEach(f->sections.putArray(f));
                    if(!summaryMode.equals("invented")){
                        String source=request.path("messages").get(1).path("content").asText();
                        var array=JSON.readTree(source.substring(source.indexOf("SUMMARY_SOURCES\n")+16));
                        JsonNode selected=array.isEmpty()?null:array.get(0);
                        for(var sourceRow:array)if(sourceRow.path("user").asText().contains("预算"))selected=sourceRow;
                        if(selected!=null&&selected.path("user").asText().contains("预算"))sections.withArray("changes").addObject().put("turnId",selected.path("turnId").asLong()).put("role","USER").put("text",selected.path("user").asText());
                        else if(source.startsWith("PREVIOUS_SUMMARY\n")){
                            var previous=JSON.readTree(source.substring(17,source.indexOf("\nSUMMARY_SOURCES")));
                            sections.set("changes",previous.path("sections").path("changes"));
                        }
                    }
                    if(summaryMode.equals("invented"))sections.withArray("goals").addObject().put("turnId",1).put("role","USER").put("text","已确诊并完全安全");
                    answer=summaryMode.equals("invalid")?"not-json":JSON.createObjectNode().set("sections",sections).toString();
                    if(summaryMode.equals("envelope")){
                        var outer=JSON.createObjectNode();outer.put("answer",answer);outer.putNull("nextQuestion");answer=outer.toString();
                    }
                    assertEquals("none",request.path("tool_choice").asText());
                }
                byte[] body=JSON.writeValueAsBytes(Map.of("id","test","object","chat.completion","created",1,"model","fake-context",
                        "choices",List.of(Map.of("index",0,"message",summary&&summaryMode.equals("tool")
                                ?Map.of("role","assistant","tool_calls",List.of(Map.of("id","prohibited-call","type","function","function",Map.of("name","getConfirmedProfile","arguments","{}"))))
                                :Map.of("role","assistant","content",answer),"finish_reason",summary&&summaryMode.equals("tool")?"tool_calls":"stop")),
                        "usage",Map.of("prompt_tokens",100,"completion_tokens",20,"total_tokens",120,"prompt_tokens_details",Map.of("cached_tokens",summary?0:50))));
                e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,body.length);e.getResponseBody().write(body);e.close();
            });s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r->{var t=new Thread(r,"context-fake-http");t.setDaemon(true);return t;}));s.start();return s;
        }catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
}
