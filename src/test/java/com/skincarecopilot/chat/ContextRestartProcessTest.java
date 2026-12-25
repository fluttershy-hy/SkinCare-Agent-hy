package com.skincarecopilot.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skincarecopilot.context.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import static org.junit.jupiter.api.Assertions.*;

class ContextRestartProcessTest {
    @TempDir Path directory;
    @Test void aFreshJvmRestoresSummaryAndUncoveredMessagesFromDisk()throws Exception{
        for(String mode:List.of("write","read")){
            Path log=directory.resolve(mode+".log");
            String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
            var child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",cp,
                    ContextRestartProcessTest.class.getName(),mode,directory.resolve("history").toString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try{assertTrue(child.waitFor(30,TimeUnit.SECONDS),"restart probe timeout");assertEquals(0,child.exitValue(),Files.readString(log));}
            finally{if(child.isAlive())child.destroyForcibly();}
        }
    }
    public static void main(String[] args)throws Exception{
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:file:"+args[1]);ds.setUser("sa");
        var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper();var store=new ConversationStore(jdbc,json);
        if(args[0].equals("write")){
            new ResourceDatabasePopulator(new ClassPathResource("db/h2/schema.sql")).execute(ds);
            for(int i=0;i<4;i++)store.save("restart-user","s","chat","用户原话"+i,new ChatResponse("历史回答"+i));
            var turns=store.find("restart-user","s");
            var sections=new LinkedHashMap<String,List<ConversationSummary.Quote>>();ConversationSummary.FIELDS.forEach(f->sections.put(f,List.of()));
            var summary=new ConversationSummary(1,turns.get(2).id(),turns.subList(0,3).stream().map(t->new ConversationSummary.Statement(t.id(),t.question())).toList(),sections);
            store.saveChatWithSummary("restart-user","s","已保存",new ChatResponse("测试"),null,null,new ConversationSummary.Candidate(0,0,summary));
        }else{
            var context=new ConversationContextService(store,json,ContextPolicy.defaults());
            var plan=context.prepare("restart-user","s",new dev.langchain4j.model.chat.ChatModel(){});
            if(!plan.summary().contains("用户原话0")||plan.history().size()!=4||plan.candidate()!=null)
                throw new IllegalStateException("Fresh-process recovery lost summary or uncovered messages");
        }
    }
}
