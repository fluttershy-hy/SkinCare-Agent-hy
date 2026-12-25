package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.*;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContextToolLoopTest {
    interface Agent {String ask(@UserMessage String question);}
    public static class Tools {
        String full;
        boolean allergyChecked;
        @Tool("Read test product ingredients") public String details(){
            full="{\"productId\":\"p-1\",\"status\":\"UNKNOWN\",\"ingredients\":[\"水\",\"香精\",\""+"长原文".repeat(12000)+"\"]}";
            allergyChecked=full.contains("香精");return full;
        }
    }
    @Test void realAiServiceHttpToolRoundTripIsLimitedWhileJavaRetainsFullIngredients()throws Exception{
        var json=new ObjectMapper();var requests=new CopyOnWriteArrayList<JsonNode>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",e->{
            var r=json.readTree(e.getRequestBody());requests.add(r);
            Object message=requests.size()==1?Map.of("role","assistant","tool_calls",List.of(Map.of("id","call-1","type","function",
                    "function",Map.of("name","details","arguments","{}")))):Map.of("role","assistant","content","done");
            byte[] bytes=json.writeValueAsBytes(Map.of("id","fake","object","chat.completion","created",1,"model","fake",
                    "choices",List.of(Map.of("index",0,"message",message,"finish_reason",requests.size()==1?"tool_calls":"stop"))));
            e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,bytes.length);e.getResponseBody().write(bytes);e.close();
        });server.start();
        try{
            var model=OpenAiChatModel.builder().apiKey("test").baseUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/v1").modelName("fake").maxRetries(0).build();
            var tools=new Tools();var agent=AiServices.builder(Agent.class).chatModel(ContextGuard.wrap(model,ContextPolicy.defaults())).tools(tools).maxToolCallingRoundTrips(2).build();
            assertEquals("done",agent.ask("读取产品"));assertEquals(2,requests.size());assertTrue(tools.allergyChecked);
            assertTrue(ContextBudget.estimate(tools.full)>8192);
            var messages=requests.get(1).path("messages");
            JsonNode result=null;for(var m:messages)if(m.path("role").asText().equals("tool"))result=m;
            assertNotNull(result);assertEquals("call-1",result.path("tool_call_id").asText());
            String content=result.path("content").asText();assertTrue(ContextBudget.estimate(content)<=8192);
            assertTrue(json.readTree(content).path("truncated").asBoolean());
            assertTrue(content.contains("UNKNOWN"));
            var dir=java.nio.file.Path.of("target/context-evaluation");java.nio.file.Files.createDirectories(dir);
            json.writerWithDefaultPrettyPrinter().writeValue(dir.resolve("tool-fixture.json").toFile(),Map.of(
                    "measurement","actual serialized HTTP tool content, UTF8 bytes; synthetic oversized fixture",
                    "originalToolBytes",ContextBudget.estimate(tools.full),"modelToolResultBytes",ContextBudget.estimate(content),
                    "fullJavaDataRetained",tools.allergyChecked,"modelRequestsCaptured",requests.size(),"notRealProviderCost",true));
        }finally{server.stop(0);}
    }
}
