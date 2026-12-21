package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

/** 真OBF目录＋已生成模拟报价，走真实认证及聊天HTTP，多轮不调用模型。 */
@EnabledIfEnvironmentVariable(named="SKINCARE_COMMERCE_HTTP",matches="true")
@SpringBootTest(useMainMethod=SpringBootTest.UseMainMethod.ALWAYS,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={ "spring.config.import=optional:file:./.env[.properties]",
 "spring.datasource.url=${SKINCARE_DB_URL:jdbc:mysql://localhost:3306/skincare?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED}",
 "spring.datasource.username=${SKINCARE_DB_USERNAME:skincare}","spring.datasource.password=${SKINCARE_DB_PASSWORD:local_skincare_change_me}",
 "spring.sql.init.schema-locations=classpath:db/mysql/schema.sql","skincare.vector.backend=qdrant",
 "skincare.qdrant.url=${SKINCARE_QDRANT_URL:http://localhost:6333}","skincare.qdrant.api-key=${SKINCARE_QDRANT_API_KEY:}",

        "SKINCARE_COLLAB_MODE=direct","SKINCARE_RERANK_AUTO=false",
        "SKINCARE_BOOK_TEXT_DIR=/tmp/commerce-http-empty-books","SKINCARE_BOOK_VECTOR_DIR=/tmp/commerce-http-empty-vectors"})
class CommercialHttpLiveTest {
    @LocalServerPort int port;
    final ObjectMapper json=new ObjectMapper();
    final HttpClient client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
    String csrfHeader,csrf;
    HttpResponse<String> send(String method,String path,Object body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).timeout(java.time.Duration.ofSeconds(60));
        if(body==null)request.GET();
        else request.header("Content-Type","application/json").header(csrfHeader,csrf).method(method,HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    void csrf() throws Exception {
        var value=json.readTree(send("GET","/api/auth/csrf",null).body());csrfHeader=value.path("header").asText();csrf=value.path("token").asText();
    }
    @Test void realImportedDataMultiturnThroughHttp() throws Exception {
        csrf();var registration=send("POST","/api/auth/register",Map.of("username","demo_"+UUID.randomUUID().toString().substring(0,8),"password","demo-only-Password123"));
        assertEquals(200,registration.statusCode());String user=json.readTree(registration.body()).path("userId").asText();csrf();
        assertEquals(200,send("PUT","/api/profiles/"+user,Map.of("skinType","干皮","allergens",List.of(),"confirmed",true)).statusCode());
        var outputs=new ArrayList<Map<String,Object>>();int revision=0;
        for(String message:List.of("找基础保湿面霜，收货华东","避开香精","到手预算150元以内","配送地区改到偏远","查看最终推荐")) {
            long start=System.nanoTime();
            var response=send("POST","/api/chat",Map.of("userId",user,"sessionId","commerce-http","message",message));
            assertEquals(200,response.statusCode());var body=json.readTree(response.body());
            assertEquals("RECOMMENDATION",body.path("route").asText());assertTrue(body.at("/recommendation/requirements/revision").asInt()>=revision);
            revision=body.at("/recommendation/requirements/revision").asInt();
            assertEquals(0,body.at("/recommendation/collaboration/modelCalls").asInt());
            assertEquals(revision,body.at("/recommendation/collaboration/requirementVersion").asInt());
            for(var quote:body.at("/recommendation/collaboration/quotes"))assertTrue(quote.path("simulated").asBoolean());
            if(message.contains("偏远")||message.contains("最终")) {
                assertTrue(body.at("/recommendation/requirements/market").isNull());
                assertTrue(body.at("/recommendation/reused").asBoolean());
            }
            outputs.add(Map.of("input",message,"elapsedMs",(System.nanoTime()-start)/1_000_000,"response",body));
        }
        var profile=json.readTree(send("GET","/api/profiles/"+user,null).body());assertTrue(profile.path("allergens").isEmpty());
        Files.createDirectories(Path.of("target/commerce-evaluation"));
        Files.writeString(Path.of("target/commerce-evaluation/real-http-multiturn.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(outputs));
    }
}
