package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.ingredient.*;
import com.skincarecopilot.knowledge.KnowledgeService;
import com.skincarecopilot.product.ProductIngredientStore;
import com.skincarecopilot.profile.ProfileService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.lang.reflect.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContextEntryPointsTest {
    @Test void statelessIngredientAndMealRejectOversizedActualRequestsBeforeHttpAndDoNotInventL3()throws Exception{
        var calls=new AtomicInteger();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/v1/chat/completions",e->{calls.incrementAndGet();e.sendResponseHeaders(500,-1);e.close();});server.start();
        String base="http://127.0.0.1:"+server.getAddress().getPort()+"/v1";
        try{
            Class<?> mealClass=Class.forName("com.skincarecopilot.meal.OpenAiMealDraftGenerator");var constructor=mealClass.getDeclaredConstructor(String.class,String.class,String.class);constructor.setAccessible(true);Object meal=constructor.newInstance("test",base,"fixture");var generate=mealClass.getDeclaredMethod("generate",String.class);generate.setAccessible(true);
            var error=assertThrows(InvocationTargetException.class,()->generate.invoke(meal,"受保护资料".repeat(5000)));assertInstanceOf(ContextLimitException.class,error.getCause());assertEquals(0,calls.get());
            var profiles=mock(ProfileService.class);var knowledge=mock(KnowledgeService.class);
            var ingredient=new IngredientService(profiles,new ProductAnalysisPlanner(),new ProductEvidenceSelector(knowledge),new ProductAnswerValidator(),mock(CreatorArticleService.class),mock(ProductIngredientStore.class),new IngredientEvidenceService(),new ObjectMapper(),"test",base,"fixture");
            var work=ingredient.work(new IngredientRequest("test",new IngredientRequest.Product("A","水"),null,null,null,java.util.List.of(),false,"说明"));var prompt=work.getClass().getDeclaredField("prompt");prompt.setAccessible(true);prompt.set(work,"受保护资料".repeat(5000));
            assertThrows(ContextLimitException.class,()->ingredient.generate(work));assertEquals(0,calls.get());
        }finally{server.stop(0);}
    }
    @Test void completeRequestEstimateIncludesToolsSystemAndCurrentInputAndCacheAbsenceStaysUnknown(){
        var base=dev.langchain4j.model.chat.request.ChatRequest.builder().messages(dev.langchain4j.data.message.UserMessage.from("问")).build();
        var full=base.toBuilder().messages(dev.langchain4j.data.message.SystemMessage.from("规则".repeat(500)),dev.langchain4j.data.message.UserMessage.from("问"))
                .toolSpecifications(dev.langchain4j.agent.tool.ToolSpecification.builder().name("read").description("schema".repeat(300)).build()).build();
        assertTrue(ContextBudget.estimate(full)>ContextBudget.estimate(base)+2000);
        var observation=ContextUsageObservation.from(full,dev.langchain4j.model.chat.response.ChatResponse.builder().aiMessage(dev.langchain4j.data.message.AiMessage.from("答")).build());
        assertNull(observation.actualInputTokens());assertNull(observation.cacheReadTokens());assertNull(observation.cacheWriteTokens());assertNull(observation.estimateToActualRatio());
    }

    @Test void photoTextAndWireLimitsAreCheckedWithoutTreatingImageTokensAsZero()throws Exception{
        var json=new ObjectMapper();var constructor=com.skincarecopilot.acne.AcnePhotoService.class.getDeclaredConstructor(ProfileService.class,KnowledgeService.class,com.skincarecopilot.knowledge.KnowledgeRelevanceFilter.class,com.skincarecopilot.chat.ChatService.class,ObjectMapper.class,java.net.http.HttpClient.class,String.class,String.class,String.class);constructor.setAccessible(true);
        var service=constructor.newInstance(mock(ProfileService.class),mock(KnowledgeService.class),new com.skincarecopilot.knowledge.KnowledgeRelevanceFilter(),mock(com.skincarecopilot.chat.ChatService.class),json,java.net.http.HttpClient.newHttpClient(),"test","http://127.0.0.1:1/v1","fixture");
        var method=service.getClass().getDeclaredMethod("callModel",java.net.URI.class,com.fasterxml.jackson.databind.JsonNode.class);method.setAccessible(true);
        var body=json.createObjectNode();var content=body.putArray("messages").addObject().putArray("content");content.addObject().put("type","text").put("text","x".repeat(50000));content.addObject().put("type","image_url").putObject("image_url").put("url","data:image/png;base64,AAAA");
        var error=assertThrows(InvocationTargetException.class,()->method.invoke(service,java.net.URI.create("http://127.0.0.1:1/v1/chat/completions"),body));assertInstanceOf(ContextLimitException.class,error.getCause());
    }
}
