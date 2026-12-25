package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit provider protocol is tested against local legal content blocks, never enabled on DeepSeek. */
class ExplicitPrefixProtocolTest extends LayeredTestFixture {
    @Test void explicitContentBlocksNThenNPlusOneThenNPlusTwoReachHttpWithOneStableBreakpoint()throws Exception{
        var captured=new CopyOnWriteArrayList<JsonNode>();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/messages",exchange->{var body=json.readTree(exchange.getRequestBody());captured.add(body);byte[] response="{}".getBytes();exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();});server.start();
        try{
            var wire=new java.util.concurrent.atomic.AtomicReference<String>();
            PrefixCacheAdapter adapter=new PrefixCacheAdapter(){
                public boolean twoPhase(){return true;}
                public ChatRequest prepare(ChatRequest request,String boundary){
                    var root=json.createObjectNode();root.put("model","explicit-protocol-fixture");root.put("max_tokens",512);var messages=root.putArray("messages");
                    var identified=ContextStateStore.identify(request.messages());String mark=boundary==null?identified.get(0).id():boundary;
                    for(var m:identified){var value=m.value();var entry=messages.addObject();var blocks=entry.putArray("content");
                        if(value instanceof AiMessage ai&&ai.hasToolExecutionRequests()){entry.put("role","assistant");for(var call:ai.toolExecutionRequests()){var block=blocks.addObject();block.put("type","tool_use");block.put("id",call.id());block.put("name",call.name());try{block.set("input",json.readTree(call.arguments()));}catch(Exception e){throw new IllegalStateException(e);}}}
                        else if(value instanceof ToolExecutionResultMessage tool){entry.put("role","user");blocks.addObject().put("type","tool_result").put("tool_use_id",tool.id()).put("content",tool.text());}
                        else{entry.put("role",value instanceof AiMessage?"assistant":"user");blocks.addObject().put("type","text").put("text",value instanceof UserMessage u?u.singleText():((AiMessage)value).text());}
                        if(m.id().equals(mark))((com.fasterxml.jackson.databind.node.ObjectNode)blocks.get(blocks.size()-1)).putObject("cache_control").put("type","ephemeral");
                    }
                    wire.set(root.toString());return request;
                }
            };
            ChatModel transport=new ChatModel(){public ChatResponse doChat(ChatRequest request){try{
                var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/v1/messages")).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(wire.get())).build(),HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode());return ok();
            }catch(Exception e){throw new IllegalStateException(e);}}};
            var runtime=new LayeredContextRuntime(budget,layers,ContextOptimizationPolicy.defaults(),evidence,states,json,adapter);
            for(int i=0;i<3;i++){var work=new ContextWork(scope.owner(),"s");runtime.wrap(transport,noSummary(),scope,work).chat(tools(3,1800));commit(work);}
            assertEquals(3,captured.size());assertFalse(captured.get(0).toString().contains("COMPACTED"));assertTrue(captured.get(1).toString().contains("COMPACTED"));assertEquals(captured.get(1),captured.get(2));
            for(var body:captured){int marks=0;var pending=new HashSet<String>();
                for(var message:body.path("messages"))for(var block:message.path("content")){
                    if(block.has("cache_control")){marks++;assertEquals("ephemeral",block.path("cache_control").path("type").asText());assertTrue(Set.of("text","tool_result").contains(block.path("type").asText()));}
                    if(block.path("type").asText().equals("tool_use"))assertTrue(pending.add(block.path("id").asText()));
                    if(block.path("type").asText().equals("tool_result"))assertTrue(pending.remove(block.path("tool_use_id").asText()));
                }assertEquals(1,marks);assertTrue(pending.isEmpty());assertFalse(body.has("cache_control"));
            }
        }finally{server.stop(0);}
    }
}
