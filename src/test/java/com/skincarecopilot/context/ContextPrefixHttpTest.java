package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.*;
import java.net.InetSocketAddress;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContextPrefixHttpTest {
    interface Agent {@SystemMessage("固定公共规则，不含用户ID或时间") String ask(@UserMessage String text);}
    public static class Tools {
        @Tool("z") public String zTool(String second,String first){return "z";}
        @Tool("a") public String aTool(){return "a";}
    }
    @Test void actualWirePrefixAndToolSchemaStayStableAcrossUsersWithoutUnsupportedCacheParameter()throws Exception{
        var json=new ObjectMapper();var requests=new ArrayList<JsonNode>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/chat/completions",e->{
            requests.add(json.readTree(e.getRequestBody()));
            byte[] out=json.writeValueAsBytes(Map.of("id","fake","object","chat.completion","created",1,"model","fake",
                    "choices",List.of(Map.of("index",0,"message",Map.of("role","assistant","content","done"),"finish_reason","stop"))));
            e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,out.length);e.getResponseBody().write(out);e.close();
        });server.start();
        try{
            var model=OpenAiChatModel.builder().apiKey("test").baseUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/v1").modelName("fake").maxRetries(0).build();
            for(String input:List.of("用户A本轮请求一","用户B本轮请求二")){
                var agent=AiServices.builder(Agent.class).chatModel(ContextGuard.wrap(model,ContextPolicy.defaults())).tools(new Tools()).build();
                assertEquals("done",agent.ask(input));
            }
            assertEquals(2,requests.size());
            assertEquals(requests.get(0).path("tools"),requests.get(1).path("tools"));
            assertEquals("aTool",requests.get(0).path("tools").get(0).path("function").path("name").asText());
            assertEquals(requests.get(0).path("messages").get(0),requests.get(1).path("messages").get(0));
            assertFalse(requests.get(0).path("messages").get(0).toString().contains("用户A"));
            assertFalse(requests.get(0).has("cache_control"));
        }finally{server.stop(0);}
    }
}
