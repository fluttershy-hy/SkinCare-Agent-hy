package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.*;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

class LayeredStateRestartTest {
    @TempDir Path directory;
    @Test void freshJvmsRestorePendingThenProtectedBoundaryAndDurableEvidence()throws Exception{
        String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        for(String phase:List.of("pending","apply","verify")){
            Path log=directory.resolve(phase+".log");var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",cp,LayeredStateRestartTest.class.getName(),phase,directory.resolve("checkpoint").toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try{assertTrue(process.waitFor(30,TimeUnit.SECONDS));assertEquals(0,process.exitValue(),Files.readString(log));}finally{if(process.isAlive())process.destroyForcibly();}
        }
    }
    public static void main(String[] args){
        var ds=new DriverManagerDataSource("jdbc:h2:file:"+args[1],"sa","");var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper();
        if(args[0].equals("pending"))new ResourceDatabasePopulator(new ClassPathResource("db/h2/schema.sql")).execute(ds);
        var states=new ContextStateStore(jdbc,json);var evidence=new EvidenceStore(jdbc,json);var scope=new ContextScope("restart-user","s","task","RESEARCH","1");var previous=states.load(scope);
        if(args[0].equals("verify")){
            if(previous.version()!=2||previous.data().pendingCompactStart()!=null||previous.data().protectedPrefixEnd()==null)throw new IllegalStateException("Lost protected state");
            String id=previous.data().evidenceByMessage().get("tool:c0");if(id==null||evidence.read(id,scope,0,4096,List.of()).status()!=EvidenceStore.Status.AVAILABLE)throw new IllegalStateException("Lost evidence");return;
        }
        if(args[0].equals("apply")&&(previous.version()!=1||previous.data().pendingCompactStart()==null))throw new IllegalStateException("Lost pending state");
        var messages=new ArrayList<ChatMessage>();messages.add(UserMessage.from("比较产品"));for(int i=0;i<3;i++){var call=ToolExecutionRequest.builder().id("c"+i).name("searchCatalog").arguments("{}").build();messages.add(AiMessage.from(call));messages.add(ToolExecutionResultMessage.from(call,"x".repeat(1800)));}
        var budget=new ContextPolicy(true,16384,512,512,4096,8192,3,16,2048,512);
        var runtime=new LayeredContextRuntime(budget,new LayeredPolicy(.25,.85,512,32,32),new ContextOptimizationPolicy(true,1,.25,"AUTOMATIC_PREFIX",true),evidence,states,json);
        var work=new ContextWork(scope.owner(),"s");ChatModel main=new ChatModel(){public ChatResponse doChat(ChatRequest r){return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();}};
        ChatModel never=new ChatModel(){public ChatResponse doChat(ChatRequest r){throw new IllegalStateException("Unexpected summary");}};
        runtime.wrap(main,never,scope,work).chat(ChatRequest.builder().messages(messages).build());new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(s->work.commit(states));work.completed();
    }
}
