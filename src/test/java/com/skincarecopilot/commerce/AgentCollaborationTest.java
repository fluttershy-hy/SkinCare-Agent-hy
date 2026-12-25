package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.*;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.recommendation.Recommendation;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentCollaborationTest {
    @TempDir Path dir;
    static final String A="obf:9900000000001", B="obf:9900000000002";
    final ObjectMapper json=new ObjectMapper();
    JdbcTemplate jdbc;CatalogStore catalog;DemoCommerce commerce;HttpServer server;
    volatile long delayMs;
    final List<JsonNode> requests=new ArrayList<>();final List<JsonNode> replies=new ArrayList<>();
    @BeforeEach void setup() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:a"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        jdbc=new JdbcTemplate(ds);catalog=new CatalogStore(jdbc);commerce=new DemoCommerce(jdbc,catalog);
        var file=dir.resolve("test.csv.gz");
        String text="code\tproduct_name\tbrands_en\tcategories_tags\tquantity\tingredients_text\tlast_modified_datetime\n"
                +"9900000000001\t测试保湿面霜A\t测试品牌\ten:facial-creams\t30ml\tWater,Glycerin\t2026-01-01\n"
                +"9900000000002\t测试保湿面霜B\t测试品牌\ten:facial-creams\t50ml\tWater,Glycerin\t2026-01-01\n";
        try(var out=new GZIPOutputStream(Files.newOutputStream(file))){out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        new CatalogImporter(jdbc,json).load(file,250);commerce.generate();
        for(String id:List.of(A,B))jdbc.update("INSERT INTO demo_offer VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                id.equals(A)?"test-offer-a":"test-offer-b",id,catalog.find(id).orElseThrow().specificationKey(),"测试虚拟商家","demo-sh",new java.math.BigDecimal("80.00"),java.math.BigDecimal.ZERO,"CNY",99,500,true,DemoCommerce.VERSION);
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",exchange->{
            try {
                requests.add(json.readTree(exchange.getRequestBody()));
                if(delayMs>0)try{Thread.sleep(delayMs);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                var response=json.createObjectNode().put("id","test").put("model","fake");
                var message=replies.isEmpty()?json.createObjectNode().put("role","assistant").put("content","{\"status\":\"NO_RESULTS\",\"productIds\":[]}")
                        :replies.get(Math.min(requests.size()-1,replies.size()-1));
                response.putArray("choices").addObject().put("index",0).put("finish_reason",message.has("tool_calls")?"tool_calls":"stop").set("message",message);
                response.putObject("usage").put("prompt_tokens",10).put("completion_tokens",5).put("total_tokens",15);
                byte[] bytes=json.writeValueAsBytes(response);exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);
            } finally {exchange.close();}
        });server.start();
    }
    @AfterEach void close(){server.stop(0);}
    Recommendation.Requirements needs() {return new Recommendation.Requirements(3,"干皮","基础保湿","面霜",List.of(),null,"CNY",null,null,List.of(),null,"华东",1,true,null);}
    AgentCollaboration engine(String mode,int calls,int tools,int seconds) {
        return new AgentCollaboration(catalog,commerce,mock(KnowledgeService.class),json,"fake","http://127.0.0.1:"+server.getAddress().getPort()+"/v1","fake",true,mode,calls,tools,seconds,1);
    }
    JsonNode tool(String name,Object arguments) throws Exception {
        var message=json.createObjectNode().put("role","assistant");
        message.putArray("tool_calls").addObject().put("id",UUID.randomUUID().toString()).put("type","function")
                .putObject("function").put("name",name).put("arguments",json.writeValueAsString(arguments));return message;
    }
    JsonNode tools(String name,String field,String one,String two) throws Exception {
        var message=json.createObjectNode().put("role","assistant");var calls=message.putArray("tool_calls");
        for(String id:List.of(one,two))calls.addObject().put("id",UUID.randomUUID().toString()).put("type","function")
                .putObject("function").put("name",name).put("arguments",json.writeValueAsString(Map.of(field,id)));return message;
    }
    JsonNode result(String field,List<String> ids) throws Exception {
        return json.createObjectNode().put("role","assistant").put("content",json.writeValueAsString(Map.of("status","SUCCESS",field,ids,"unconfirmed",List.of())));
    }
    JsonNode summary() {return json.createObjectNode().put("role","assistant").put("content","{\"answer\":\"已整理产品资料与模拟报价，未确认的配方信息仍需要核对。\"}");}
    @Test void supervisorActuallyDispatchesTwoIndependentToolLoopAgents() throws Exception {
        replies.addAll(List.of(tool("researchAgent",Map.of("query","保湿")),tool("searchCatalog",Map.of("query","not-found")),
                tool("searchCatalog",Map.of("query","保湿")),tool("details",Map.of("productId",A)),result("productIds",List.of(A,B)),
                result("productIds",List.of(A,B)),tool("quoteAgent",Map.of()),tools("offers","productId",A,B),
                tools("calculate","offerId","test-offer-a","test-offer-b"),result("offerIds",List.of("test-offer-a","test-offer-b")),
                result("offerIds",List.of("test-offer-a","test-offer-b")),summary()));
        var engine=engine("supervisor",12,24,30);var run=engine.start("trace-test",3);run.requestText("比较保湿面霜并查依据，比较商家报价");
        var products=engine.research(run,needs());assertEquals(2,products.size());
        engine.quote(run,needs(),List.of(A,B));engine.summarize(run,List.of());
        var report=run.report();
        assertEquals(12,requests.size());assertEquals(12,report.modelCalls());assertEquals(2,report.quotes().size());
        assertTrue(report.issues().isEmpty(),report.issues().toString());
        assertTrue(report.tasks().stream().anyMatch(t->t.task().role().equals("PRODUCT_RESEARCH")&&t.toolCalls()==3));
        assertTrue(report.tasks().stream().anyMatch(t->t.task().role().equals("QUOTE_AGENT")&&t.toolCalls()==4));
        assertTrue(report.tasks().stream().allMatch(t->t.task().traceId().equals("trace-test")&&t.task().requirementVersion()==3));
        assertTrue(report.tasks().stream().map(t->t.task().taskId()).distinct().count()==report.tasks().size());
        assertEquals(new java.math.BigDecimal("85.85"),report.quotes().get(0).total());
        assertFalse(requests.get(1).toString().contains("MAIN_RESEARCH"),"专家不继承主Agent的消息上下文");
        Files.createDirectories(Path.of("target/commerce-evaluation"));Files.writeString(Path.of("target/commerce-evaluation/mock-supervisor.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }
    @Test void compactHandoffPreservesEvidenceAndAllowsExplicitDetailRead() throws Exception {
        jdbc.update("UPDATE catalog_product SET ingredients_raw=ingredients_raw || ? WHERE product_id=?", ", UNKNOWN_TEST".repeat(500),A);
        replies.addAll(List.of(tool("researchAgent",Map.of("query","保湿")),tool("searchCatalog",Map.of("query","保湿")),
                result("productIds",List.of(A)),tool("productEvidence",Map.of("evidenceRef","product:"+A+":revision:3")),result("productIds",List.of(A))));
        var engine=engine("supervisor",12,24,30);var run=engine.start("evidence-test",3);run.requestText("比较保湿面霜并查依据");
        assertEquals(1,engine.research(run,needs()).size());
        var transfer=run.report().handoffs().get(0);assertTrue(transfer.sentUtf8Bytes()<transfer.rawUtf8Bytes());
        assertFalse(requests.get(3).toString().contains("UNKNOWN_TEST"),"精简回传没有携带长原文");
        assertTrue(requests.get(4).toString().contains("UNKNOWN_TEST"),"只有显式证据读取才取得原文");
        assertTrue(run.report().dispatches().stream().anyMatch(d->d.path()==DispatchPolicy.Path.WORKER));
        assertEquals(3,transfer.requirementVersion());
    }
    @Test void unknownOrOldEvidenceReferenceIsRejectedWithoutLeakingRawText() throws Exception {
        replies.addAll(List.of(tool("researchAgent",Map.of("query","保湿")),tool("searchCatalog",Map.of("query","保湿")),
                result("productIds",List.of(A)),tool("productEvidence",Map.of("evidenceRef","product:"+A+":revision:2"))));
        var engine=engine("supervisor",8,24,30);var run=engine.start("evidence-stale",3);run.requestText("比较保湿面霜并查依据");
        engine.research(run,needs());assertFalse(run.issues.isEmpty());assertTrue(requests.size()<=5);
        assertTrue(requests.stream().noneMatch(r->r.toString().contains("UNKNOWN_TEST")));
    }
    @Test void singleAgentUsesSameToolImplementationsAcrossBothPhases() throws Exception {
        replies.addAll(List.of(tool("searchCatalog",Map.of("query","保湿")),result("productIds",List.of(A,B)),
                tools("offers","productId",A,B),tools("calculate","offerId","test-offer-a","test-offer-b"),
                result("offerIds",List.of("test-offer-a","test-offer-b")),summary()));
        var engine=engine("single",12,24,30);var run=engine.start("single-trace",3);
        assertEquals(2,engine.research(run,needs()).size());engine.quote(run,needs(),List.of(A,B));engine.summarize(run,List.of());
        assertEquals(2,run.quotes.size());assertEquals(6,requests.size());
        assertTrue(requests.get(0).path("messages").get(0).path("content").asText().toLowerCase().contains("json"));
        assertTrue(run.tasks.stream().allMatch(t->t.task().role().startsWith("SINGLE")));
        assertTrue(requests.get(2).toString().contains("searchCatalog"));
        assertTrue(requests.get(2).toString().contains("productIds"),"同一Agent报价时仍包含研究阶段上下文");
        Files.createDirectories(Path.of("target/commerce-evaluation"));Files.writeString(Path.of("target/commerce-evaluation/mock-single.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(run.report()));
    }
    @Test void noResultsWithoutSearchingIsCorrectedOnlyOnceThenFallsBack() {
        var engine=engine("single",12,24,30);var run=engine.start("unsearched",3);
        assertFalse(engine.research(run,needs()).isEmpty(),"未查资料不能宣称没有候选，改用受限查询");
        assertEquals(2,requests.size(),"仅纠错一次");
        assertTrue(requests.get(1).toString().contains("searchCatalog"));
        assertTrue(run.tasks.stream().anyMatch(t->t.task().role().equals("SINGLE_RESEARCH")&&t.status()==Collaboration.Status.FAILED));
        assertFalse(run.issues.isEmpty());
    }
    @Test void singleAgentQuoteFailureUsesSameBoundedJavaFallback() {
        replies.add(json.createObjectNode().put("role","assistant").put("content","{broken"));
        var engine=engine("single",12,24,30);var run=engine.start("single-fallback",3);
        var found=engine.research(run,needs());assertFalse(found.isEmpty());
        engine.quote(run,needs(),List.of(A,B));
        assertTrue(run.quotes.stream().anyMatch(q->q.status().equals("AVAILABLE")));
        assertTrue(run.tasks.stream().anyMatch(t->t.task().role().equals("SINGLE_QUOTE")&&t.status()==Collaboration.Status.FAILED));
        assertTrue(run.tasks.stream().anyMatch(t->t.task().role().equals("DIRECT_QUOTE_TOOLS")));
        assertTrue(requests.size()<=4);assertFalse(run.issues.isEmpty());
    }
    @Test void summaryRetryReceivesSpecificReasonAndKeepsUnknownChecks() throws Exception {
        replies.addAll(List.of(tool("researchAgent",Map.of("query","保湿")),tool("searchCatalog",Map.of("query","保湿")),
                result("productIds",List.of(A)),result("productIds",List.of(A)),
                json.createObjectNode().put("role","assistant").put("content","{\"answer\":\"候选部分条件符合，其他项目未知。\"}"),summary()));
        var engine=engine("supervisor",12,24,30);var run=engine.start("summary-retry",3);run.requestText("比较保湿面霜查依据");
        engine.research(run,needs());
        var assessment=new Recommendation.Assessment(catalog.candidate(catalog.find(A).orElseThrow()),List.of(new Recommendation.Check("成分完整性",Recommendation.Status.UNKNOWN,"完整性待核实")),Recommendation.Status.UNKNOWN,List.of(),Recommendation.Status.UNKNOWN);
        engine.summarize(run,List.of(assessment));assertFalse(run.narrative.isBlank());assertTrue(run.issues.isEmpty());
        assertEquals(6,requests.size());String repair=requests.get(5).toString();
        assertTrue(repair.contains("具体校验原因"));assertTrue(repair.contains("UNKNOWN"));assertTrue(repair.contains("候选部分条件符合"));
        assertEquals(Recommendation.Status.UNKNOWN,assessment.status());
    }
    @Test void modelMayChooseDirectQuoteToolsEvenWhenWorkerIsEligible() throws Exception {
        replies.addAll(List.of(tools("offers","productId",A,B),tools("calculate","offerId","test-offer-a","test-offer-b"),result("offerIds",List.of("test-offer-a","test-offer-b"))));
        var engine=engine("supervisor",12,24,30);var run=engine.start("direct-choice",3);run.requestText("比较商家报价");
        engine.quote(run,needs(),List.of(A,B));assertEquals(2,run.quotes.size());
        assertTrue(run.dispatches.stream().anyMatch(d->d.path()==DispatchPolicy.Path.MODEL_CHOICE));
        assertTrue(run.dispatches.stream().anyMatch(d->d.path()==DispatchPolicy.Path.DIRECT_TOOL&&d.source().equals("MODEL_TOOL_SELECTION")));
        assertTrue(run.tasks.stream().noneMatch(t->t.task().role().equals("QUOTE_AGENT")));
    }
    @Test void specificProductAndSingleCalculationDoNotForceModels() {
        var engine=engine("supervisor",12,24,30);var run=engine.start("direct",3);
        var n=needs();var explicit=new Recommendation.Requirements(n.revision(),n.skinType(),n.goal(),n.category(),n.avoid(),n.budget(),n.currency(),n.market(),n.version(),n.preferences(),n.conflict(),n.deliveryRegion(),1,true,A);
        assertEquals(1,engine.research(run,explicit).size());engine.quote(run,explicit,List.of(A));
        assertEquals(0,requests.size());assertTrue(run.tasks.stream().allMatch(t->t.task().role().startsWith("DIRECT")));
    }
    @Test void enforcedZeroModelBudgetFallsBackWithoutCallingNetwork() {
        var engine=engine("supervisor",0,8,30);var run=engine.start("budget",3);run.requestText("比较保湿面霜并查依据");
        assertFalse(engine.research(run,needs()).isEmpty());assertEquals(0,requests.size());assertEquals(0,run.report().modelCalls());
        assertTrue(run.tasks.stream().anyMatch(t->t.status()==Collaboration.Status.FAILED));
    }
    @Test void requestTimeoutStopsTheLoopAndRecordsFailure() {
        delayMs=1500;
        var engine=engine("supervisor",12,24,1);var run=engine.start("timeout",3);run.requestText("比较保湿面霜并查依据");
        long start=System.nanoTime();engine.research(run,needs());
        assertTrue((System.nanoTime()-start)/1_000_000<3500);
        assertTrue(requests.size()<=1);
        assertTrue(run.tasks.stream().anyMatch(t->t.status()==Collaboration.Status.FAILED));
        assertFalse(run.report().issues().isEmpty());
    }
    @Test void cannotInventIdsOrAccessNonexistentWriteTool() throws Exception {
        replies.add(tool("saveProfile",Map.of("allergy","香精")));
        var engine=engine("supervisor",2,8,30);var run=engine.start("permissions",3);run.requestText("比较保湿面霜并查依据");
        engine.research(run,needs());assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM user_profile",Integer.class));
        assertTrue(run.report().issues().size()>0);assertTrue(requests.size()<=2);
    }

    @Test void expertHttpEntryUsesExplicitWorkAndStagesRoleSeparatedCheckpoints()throws Exception{
        replies.addAll(List.of(tool("researchAgent",Map.of("query","保湿")),tool("searchCatalog",Map.of("query","保湿")),result("productIds",List.of(A,B)),result("productIds",List.of(A,B))));
        var engine=engine("supervisor",12,24,30);var evidence=new com.skincarecopilot.context.EvidenceStore(jdbc,json);var states=new com.skincarecopilot.context.ContextStateStore(jdbc,json);
        engine.layeredRuntime=new com.skincarecopilot.context.LayeredContextRuntime(com.skincarecopilot.context.ContextPolicy.defaults(),com.skincarecopilot.context.LayeredPolicy.defaults(),com.skincarecopilot.context.ContextOptimizationPolicy.defaults(),evidence,states,json);
        var run=engine.start("stateful-expert",3);run.requestText("比较面霜并查依据");run.contextWork=new com.skincarecopilot.context.ContextWork("expert-user","s");
        assertEquals(2,engine.research(run,needs()).size());assertTrue(run.contextWork.stagedCount()>=2);assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM context_state",Integer.class));
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));tx.executeWithoutResult(t->run.contextWork.commit(states));run.contextWork.completed();
        assertTrue(jdbc.queryForObject("SELECT COUNT(DISTINCT role_name) FROM context_state WHERE owner_id='expert-user'",Integer.class)>=2);
        assertTrue(requests.stream().anyMatch(r->r.path("tools").toString().contains("evidencePage")));assertTrue(requests.stream().noneMatch(r->r.has("cache_control")));
    }

    @Test void stableTaskScopeDoesNotDependOnRunIdMapOrderOrAllowedIdOrder()throws Exception{
        var engine=engine("supervisor",12,24,30);var runA=engine.start("first-random-run",3);var runB=engine.start("new-random-run",3);
        runA.contextWork=new com.skincarecopilot.context.ContextWork("stable-user","s");runB.contextWork=new com.skincarecopilot.context.ContextWork("stable-user","s");
        Class<?> scopeClass=Class.forName("com.skincarecopilot.commerce.AgentCollaboration$Scope");var constructor=scopeClass.getDeclaredConstructors()[0];constructor.setAccessible(true);var method=scopeClass.getDeclaredMethod("contextScope");method.setAccessible(true);
        var a=(com.skincarecopilot.context.ContextScope)method.invoke(constructor.newInstance(engine,runA,"QUOTE_AGENT","同一报价任务",needs(),List.of(A,B)));
        var b=(com.skincarecopilot.context.ContextScope)method.invoke(constructor.newInstance(engine,runB,"QUOTE_AGENT","同一报价任务",needs(),List.of(B,A)));
        assertEquals(a,b);assertEquals(a.key(),b.key());
        var encode=AgentCollaboration.class.getDeclaredMethod("encode",Object.class);encode.setAccessible(true);var reverse=new LinkedHashMap<String,String>();reverse.put("z","1");reverse.put("a","2");var forward=new LinkedHashMap<String,String>();forward.put("a","2");forward.put("z","1");assertEquals(encode.invoke(engine,forward),encode.invoke(engine,reverse));
    }
}
