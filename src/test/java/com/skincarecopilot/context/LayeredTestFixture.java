package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

abstract class LayeredTestFixture {
    final ObjectMapper json=new ObjectMapper();JdbcTemplate jdbc;EvidenceStore evidence;ContextStateStore states;TransactionTemplate tx;
    final ContextScope scope=new ContextScope("layered-user","s","task","RESEARCH","1");
    @BeforeEach void setup(){
        var ds=new DriverManagerDataSource("jdbc:h2:mem:layered-"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");
        new ResourceDatabasePopulator(new ClassPathResource("db/h2/schema.sql")).execute(ds);
        jdbc=new JdbcTemplate(ds);evidence=new EvidenceStore(jdbc,json);states=new ContextStateStore(jdbc,json);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }
    final ContextPolicy budget=new ContextPolicy(true,16384,512,512,4096,8192,3,16,2048,512);
    final LayeredPolicy layers=new LayeredPolicy(.25,.85,512,32,32);
    LayeredContextRuntime runtime(String mode){return new LayeredContextRuntime(budget,layers,new ContextOptimizationPolicy(true,1,.25,mode,true),evidence,states,json);}
    ChatResponse ok(){return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();}
    ChatModel noSummary(){return new ChatModel(){public ChatResponse doChat(ChatRequest r){fail("Unexpected summary");return ok();}};}
    ChatRequest tools(int count,int size){var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("比较产品，预算250；UNKNOWN不得当通过"));
        for(int i=0;i<count;i++){var c=ToolExecutionRequest.builder().id("c"+i).name("searchCatalog").arguments("{}").build();messages.add(AiMessage.from(c));messages.add(ToolExecutionResultMessage.from(c,"{\"status\":\"UNKNOWN\",\"data\":\""+"x".repeat(size)+"\"}"));}
        return ChatRequest.builder().messages(messages).build();}
    void commit(ContextWork work){tx.executeWithoutResult(s->work.commit(states));work.completed();}
}
