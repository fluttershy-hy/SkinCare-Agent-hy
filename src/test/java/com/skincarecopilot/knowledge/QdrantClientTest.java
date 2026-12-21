package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class QdrantClientTest {
    HttpServer server;QdrantClient client;ObjectMapper json=new ObjectMapper();List<JsonNode> bodies=new ArrayList<>();boolean fail;int scrolls;
    KnowledgeChunk chunk(){var e=new KnowledgeEntry("source","AAD","测试来源","https://example.test","测试位置","2026-01-01","摘录","测试正文");return new KnowledgeChunk("source:0","source",0,4,"测试正文",e);}
    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",ex->{try {
            byte[] raw=ex.getRequestBody().readAllBytes();JsonNode body=raw.length==0?json.createObjectNode():json.readTree(raw);bodies.add(body);
            if(fail){ex.sendResponseHeaders(503,-1);return;}
            String path=ex.getRequestURI().getPath();Object result=Map.of();
            if(path.endsWith("/points/query"))result=Map.of("points",List.of(Map.of("score",0.6,"payload",Map.of("chunk",chunk()))));
            else if(path.endsWith("/points/count"))result=Map.of("count",1);
            else if(path.endsWith("/points/scroll")){scrolls++;var page=new LinkedHashMap<String,Object>();page.put("points",scrolls==1?List.of(Map.of("payload",Map.of("chunk",chunk()))):List.of());page.put("next_page_offset",scrolls==1?"00000000-0000-0000-0000-000000000001":null);result=page;}
            else if(path.equals("/aliases"))result=Map.of("aliases",List.of());
            else if(ex.getRequestMethod().equals("GET"))result=Map.of("config",Map.of("params",Map.of("vectors",Map.of("size",512,"distance","Cosine"))));
            byte[] response=json.writeValueAsBytes(Map.of("result",result));ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(200,response.length);ex.getResponseBody().write(response);
        }finally{ex.close();}});server.start();client=new QdrantClient("http://127.0.0.1:"+server.getAddress().getPort(),"",json);
    }
    @AfterEach void close(){server.stop(0);}
    @Test void queryPreservesSourceAndConvertsCuratedScoreWithCorrectFilter() {
        float[] v=new float[512];v[0]=1;var hits=client.search("test",v,3,"curated",true,0.6);
        assertEquals(0.8,hits.get(0).score());assertEquals("https://example.test",hits.get(0).chunk().source().url());
        assertEquals(0.2,bodies.get(0).path("score_threshold").asDouble(),1e-9);assertEquals("curated",bodies.get(0).at("/filter/must/0/match/value").asText());
        client.search("test",v,3,null,false,0.6);assertTrue(bodies.get(1).path("filter").has("must_not"));
    }
    @Test void scrollAdvancesAndCountIsExact() {
        assertEquals(1,client.chunks("test").size());assertEquals(2,scrolls);assertTrue(bodies.get(1).has("offset"));
        assertEquals(1,client.count("test"));assertTrue(bodies.get(2).path("exact").asBoolean());
    }
    @Test void failuresAreExplicitAndBadVectorsNeverCallRemote() {
        assertThrows(IllegalArgumentException.class,()->client.search("test",new float[3],3,null,false,0.6));assertTrue(bodies.isEmpty());
        fail=true;assertThrows(IllegalStateException.class,()->client.count("test"));
    }
}
