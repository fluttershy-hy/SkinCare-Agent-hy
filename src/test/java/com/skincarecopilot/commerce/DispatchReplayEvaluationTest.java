package com.skincarecopilot.commerce;

import com.fasterxml.jackson.databind.*;
import com.skincarecopilot.chat.ChatRequest;
import com.skincarecopilot.knowledge.*;
import com.skincarecopilot.profile.*;
import com.skincarecopilot.product.OfficialIngredientService;
import com.skincarecopilot.recommendation.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 相同本机模拟模型协议、测试商品和任务，分别在代码快照与改造版执行；不以模拟token冒充真实用量。 */
class DispatchReplayEvaluationTest {
    final ObjectMapper json=new ObjectMapper();
    JsonNode call(String name,Object args) throws Exception {
        var m=json.createObjectNode().put("role","assistant");
        m.putArray("tool_calls").addObject().put("id",UUID.randomUUID().toString()).put("type","function")
            .putObject("function").put("name",name).put("arguments",json.writeValueAsString(args));return m;
    }
    JsonNode content(Object value) throws Exception {return json.createObjectNode().put("role","assistant").put("content",json.writeValueAsString(value));}
    Set<String> collect(JsonNode n,String key) {
        var ids=new LinkedHashSet<String>();
        if(n.isObject())n.fields().forEachRemaining(e->{if(e.getKey().equals(key)&&e.getValue().isTextual())ids.add(e.getValue().asText());ids.addAll(collect(e.getValue(),key));});
        else if(n.isArray())n.forEach(v->ids.addAll(collect(v,key)));return ids;
    }
    JsonNode respond(JsonNode request,String fault) throws Exception {
        String system=request.path("messages").get(0).path("content").asText();
        if(fault.equals("invalid"))return json.createObjectNode().put("role","assistant").put("content","{broken");
        if(fault.equals("forbidden"))return call("saveProfile",Map.of("allergy","香精"));
        int lastUser=0;var messages=request.path("messages");
        for(int i=0;i<messages.size();i++)if(messages.get(i).path("role").asText().equals("user"))lastUser=i;
        String instruction=messages.get(lastUser).path("content").asText();
        var toolNames=new LinkedHashSet<String>();request.path("tools").forEach(t->toolNames.add(t.path("function").path("name").asText()));
        var used=new LinkedHashSet<String>();var returned=new ArrayList<JsonNode>();
        for(int i=lastUser+1;i<messages.size();i++) {
            var m=messages.get(i);m.path("tool_calls").forEach(t->used.add(t.path("function").path("name").asText()));
            if(m.path("role").asText().equals("tool"))try{returned.add(json.readTree(m.path("content").asText()));}catch(Exception ignored){}
        }
        if(toolNames.isEmpty()||instruction.contains("汇总阶段"))return content(Map.of("answer","已整理本次候选与模拟报价，资料缺口仍保留。"));
        if(toolNames.contains("researchAgent")) {
            if(!used.contains("researchAgent"))return call("researchAgent",Map.of("query","保湿"));
            var ids=new LinkedHashSet<String>();returned.forEach(t->{ids.addAll(collect(t,"id"));ids.addAll(collect(t,"productId"));});ids.removeIf(id->!id.startsWith("obf:"));
            return content(Map.of("status","SUCCESS","productIds",ids));
        }
        boolean pricing=toolNames.contains("quoteAgent")||system.contains("模拟报价专家")||instruction.startsWith("报价阶段");
        if(pricing) {
            if(toolNames.contains("quoteAgent")) {
                if(!used.contains("quoteAgent"))return call("quoteAgent",Map.of());
                var ids=new LinkedHashSet<String>();returned.forEach(t->ids.addAll(collect(t,"offerId")));
                return content(Map.of("status","SUCCESS","offerIds",ids));
            }
            // 所有 ID 来自真实任务允许集合或实际工具结果，不让驱动器伪造业务通过。
            Set<String> allowed=new LinkedHashSet<>();
            int at=instruction.indexOf('{');if(at>=0)try{var task=json.readTree(instruction.substring(at));task.path("productIds").forEach(x->allowed.add(x.asText()));}catch(Exception ignored){}
            for(String id:allowed) {
                boolean seen=returned.stream().anyMatch(t->collect(t,"productId").contains(id));
                if(!seen)return call("offers",Map.of("productId",id));
            }
            var offers=new LinkedHashSet<String>();returned.forEach(t->offers.addAll(collect(t,"offerId")));
            var calculated=new LinkedHashSet<String>();returned.stream().filter(t->t.has("total")).forEach(t->calculated.add(t.path("offerId").asText()));
            for(String id:offers)if(id.startsWith("test-offer")&&!calculated.contains(id))return call("calculate",Map.of("offerId",id));
            return content(Map.of("status","SUCCESS","offerIds",calculated));
        }
        if(!used.contains("searchCatalog"))return call("searchCatalog",Map.of("query","保湿"));
        var ids=new LinkedHashSet<String>();returned.forEach(t->ids.addAll(collect(t,"id")));ids.removeIf(id->!id.startsWith("obf:"));
        return content(Map.of("status",ids.isEmpty()?"NO_RESULTS":"SUCCESS","productIds",ids));
    }
    @Test void replayFixedTasksAndWriteAuditableResults() throws Exception {
        JsonNode cases=json.readTree(getClass().getResourceAsStream("/evaluation/dispatch-cases.json"));
        var reports=new ArrayList<Map<String,Object>>();
        for(var scenario:cases)for(String mode:List.of("direct","single","supervisor")) {
            var fixture=new AgentCollaborationTest();fixture.dir=Files.createTempDirectory("dispatch-eval-");fixture.setup();fixture.server.stop(0);
            var bytes=new java.util.concurrent.atomic.AtomicLong();var requestCount=new AtomicInteger();
            String fault=scenario.path("fault").asText("");
            fixture.server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            fixture.server.createContext("/v1/chat/completions",ex->{try {
                byte[] body=ex.getRequestBody().readAllBytes();bytes.addAndGet(body.length);requestCount.incrementAndGet();
                var msg=respond(json.readTree(body),fault);var out=json.createObjectNode().put("id","mock").put("model","dispatch-protocol-stub");
                out.putArray("choices").addObject().put("index",0).put("finish_reason",msg.has("tool_calls")?"tool_calls":"stop").set("message",msg);
                byte[] response=json.writeValueAsBytes(out);ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(200,response.length);ex.getResponseBody().write(response);
            }catch(Exception e){ex.sendResponseHeaders(500,-1);}finally{ex.close();}});fixture.server.start();
            try {
                if(scenario.path("emptyCatalog").asBoolean()){fixture.jdbc.update("DELETE FROM demo_offer");fixture.jdbc.update("DELETE FROM catalog_ingredient");fixture.jdbc.update("DELETE FROM catalog_product");}
                if(scenario.path("stockZero").asBoolean())fixture.jdbc.update("UPDATE demo_offer SET stock=0");
                // 长成分原文用于比较传递量，产品事实在所有执行模式/代码版本中一致。
                fixture.jdbc.update("UPDATE catalog_product SET ingredients_raw=ingredients_raw || ?",", UNKNOWN_TEST_INGREDIENT".repeat(150));
                var knowledge=mock(KnowledgeService.class);when(knowledge.search(anyString(),anyInt())).thenReturn(new KnowledgeService.SearchResult("测试","stub",0,List.of()));
                var profiles=new ProfileService(fixture.jdbc);profiles.saveConfirmed("replay",new ProfileUpdateRequest("干皮",List.of(),true));
                var engine=new AgentCollaboration(fixture.catalog,fixture.commerce,knowledge,json,"fake","http://127.0.0.1:"+fixture.server.getAddress().getPort()+"/v1","fake",true,mode,16,32,30,1);
                var service=new RecommendationService((u,r,b)->List.of(),mock(OfficialIngredientService.class),profiles,knowledge,new KnowledgeRelevanceFilter(),5,2,3,30,1800,engine,fixture.catalog);
                Recommendation.State state=null;String pending=null;var rounds=new ArrayList<Map<String,Object>>();var errors=new ArrayList<String>();
                long started=System.nanoTime();int modelCalls=0,tools=0,violations=0;boolean completed=false;
                for(var input:scenario.path("inputs")) {
                    String message=input.asText();
                    if(!service.handles(message,state,pending)) {rounds.add(Map.of("input",message,"path","保留推荐状态，转原有概念问答","stateKept",state!=null));continue;}
                    var w=service.prepare(new ChatRequest("replay","same-session",message),state,pending);service.startCollaboration(w,"eval-"+scenario.path("id").asText());
                    try {service.acquire(w);service.verify(w);service.check(w);service.quote(w);service.rank(w);service.summarize(w);service.render(w);service.validate(w);}
                    catch(Exception e){errors.add(e.getClass().getSimpleName()+":"+e.getMessage());}
                    if(w.collaborationRun!=null){modelCalls+=w.collaborationRun.report().modelCalls();tools+=w.collaborationRun.report().toolCalls();}
                    if(w.collaborationRun!=null) {
                        var trace=json.valueToTree(w.collaborationRun.report());
                        if(trace.has("dispatches")) {
                            for(var decision:trace.path("dispatches")) {
                                assertEquals(w.requirements.revision(),decision.path("requirementVersion").asInt());
                                assertEquals(w.collaborationRun.traceId,decision.path("traceId").asText());
                            }
                            if(w.questionField!=null)assertEquals(0,w.collaborationRun.report().modelCalls());
                            if(mode.equals("supervisor")&&w.reused&&!message.matches(".*(?:比较|对比|研究|补查).*")) {
                                assertEquals(0,w.collaborationRun.report().modelCalls(),"仅更新条件不重启专家");
                                assertTrue(w.collaborationRun.tasks.stream().noneMatch(t->t.task().role().equals("PRODUCT_RESEARCH")));
                            }
                        }
                    }
                    if(w.collaborationRun!=null)for(var q:w.collaborationRun.quotes)if(w.assessed.stream().anyMatch(a->a.candidate().id().equals(q.productId())&&a.checks().stream().anyMatch(c->c.constraint().startsWith("避开")&&c.status()==Recommendation.Status.FAIL)))violations++;
                    completed|=w.collaborationRun!=null&&w.collaborationRun.quotes.stream().anyMatch(q->q.status().equals("AVAILABLE"));
                    var row=new LinkedHashMap<String,Object>();row.put("input",message);row.put("requirements",w.requirements);row.put("reused",w.reused);row.put("question",w.questionText);row.put("answer",w.response);row.put("collaboration",w.collaborationRun==null?null:w.collaborationRun.report());rounds.add(row);
                    state=w.state();pending=w.questionField;
                }
                assertEquals(List.of(),profiles.find("replay").orElseThrow().allergens());assertEquals(0,violations);
                boolean expected=scenario.path("expectAvailable").asBoolean();
                var row=new LinkedHashMap<String,Object>();row.put("id",scenario.path("id").asText());row.put("description",scenario.path("description").asText());row.put("mode",mode);row.put("expectedAvailable",expected);row.put("completed",completed);row.put("businessPassed",completed==expected&&errors.isEmpty());row.put("constraintViolations",violations);row.put("errors",errors);row.put("modelCalls",modelCalls);row.put("toolCalls",tools);row.put("httpRequests",requestCount.get());row.put("modelRequestUtf8Bytes",bytes.get());row.put("tokens",null);row.put("elapsedMs",(System.nanoTime()-started)/1_000_000);row.put("rounds",rounds);reports.add(row);
            } finally {fixture.close();}
        }
        Path output=Path.of(System.getProperty("dispatch.output","target/dispatch-evaluation/replay.json"));Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output,json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("model","本机协议模拟器；未返回token用量","testProducts",true,"cases",reports)));
        assertTrue(reports.stream().allMatch(r->((List<?>)r.get("errors")).isEmpty()),"详见逐题报告");
        if(!Boolean.getBoolean("dispatch.baseline"))assertTrue(reports.stream().allMatch(r->Boolean.TRUE.equals(r.get("businessPassed"))),"固定场景必须符合预期，详见逐题报告");
    }
}
