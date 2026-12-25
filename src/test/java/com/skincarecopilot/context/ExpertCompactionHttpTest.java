package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpertCompactionHttpTest {
    interface Agent {@SystemMessage("固定专家规则") String ask(@UserMessage String question);}
    public static class Tools {
        String raw;
        @Tool("First test lookup") public String first(){raw="原始资料".repeat(6000);return raw;}
        @Tool("Second test lookup") public String second(){return "最新证据，完整性UNKNOWN";}
    }
    @Test void thirdWireRequestCompactsOldResultPreservesNewestAndKeepsOriginalBackendData()throws Exception{
        var json=new ObjectMapper();var requests=new ArrayList<JsonNode>();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",e->{
            var req=json.readTree(e.getRequestBody());requests.add(req);int step=requests.size();
            Object message=step<=2?Map.of("role","assistant","tool_calls",List.of(Map.of("id","call-"+step,"type","function","function",Map.of("name",step==1?"first":"second","arguments","{}")))):Map.of("role","assistant","content","done");
            byte[] body=json.writeValueAsBytes(Map.of("id","fake","object","chat.completion","created",1,"model","fake","choices",List.of(Map.of("index",0,"message",message,"finish_reason",step<=2?"tool_calls":"stop"))));
            e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,body.length);e.getResponseBody().write(body);e.close();
        });server.start();
        try{
            var model=OpenAiChatModel.builder().apiKey("test").baseUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/v1").modelName("fake").maxRetries(0).build();
            var tools=new Tools();var agent=AiServices.builder(Agent.class).chatModel(ContextGuard.wrap(model,ContextPolicy.defaults(),new ContextOptimizationPolicy(true,1,.1,"UNSUPPORTED"))).tools(tools).maxToolCallingRoundTrips(3).build();
            assertEquals("done",agent.ask("比较资料"));assertEquals(3,requests.size());
            var third=requests.get(2);var results=new ArrayList<JsonNode>();
            for(var m:third.path("messages"))if(m.path("role").asText().equals("tool"))results.add(m);
            assertEquals(2,results.size());assertEquals("call-1",results.get(0).path("tool_call_id").asText());
            assertTrue(results.get(0).path("content").asText().contains("COMPACTED"));
            assertEquals("最新证据，完整性UNKNOWN",results.get(1).path("content").asText());assertEquals(24000,tools.raw.length());
            Path dir=Path.of("target/context-evaluation");Files.createDirectories(dir);
            json.writerWithDefaultPrettyPrinter().writeValue(dir.resolve("phase3-fixture.json").toFile(),Map.of("fixture","three real local HTTP protocol rounds, not a paid provider",
                    "providerRequests",requests.size(),"oldResultCompacted",true,"latestResultPreserved",true,"rawBackendPreserved",true,"cacheHitVerified",false));
        }finally{server.stop(0);}
    }
}
