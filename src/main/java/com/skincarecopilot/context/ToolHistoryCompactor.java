package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.request.ChatRequest;
import java.util.*;

/** Request-local expert history only. Commit compaction decisions after a successful provider call. */
public final class ToolHistoryCompactor {
    private static final ObjectMapper JSON=new ObjectMapper();
    private final Set<String> committed=new HashSet<>();
    public record Plan(ChatRequest request,Set<String> compacted,int beforeBytes,int afterBytes){}
    public Plan plan(ChatRequest request,ContextPolicy budget,ContextOptimizationPolicy options){
        var groups=new ArrayList<List<ToolExecutionResultMessage>>();
        Map<String,String> pending=new LinkedHashMap<>();Set<String> seen=new HashSet<>();
        List<ToolExecutionResultMessage> group=null;
        for(var message:request.messages()){
            if(message instanceof AiMessage ai&&ai.hasToolExecutionRequests()){
                if(!pending.isEmpty())throw new ContextLimitException();
                group=new ArrayList<>();groups.add(group);
                for(var call:ai.toolExecutionRequests()){
                    if(call.id()==null||!seen.add(call.id()))throw new ContextLimitException();
                    pending.put(call.id(),call.name());
                }
            }else if(message instanceof ToolExecutionResultMessage result){
                if(!pending.containsKey(result.id())||!Objects.equals(pending.remove(result.id()),result.toolName()))throw new ContextLimitException();
                group.add(result);
            }else if(!pending.isEmpty())throw new ContextLimitException();
        }
        if(!pending.isEmpty())throw new ContextLimitException();
        if(!options.compactEnabled())return new Plan(request,Set.of(),ContextBudget.estimate(request),ContextBudget.estimate(request));
        var chosen=new HashSet<>(committed);chosen.retainAll(seen);
        boolean pressure=ContextBudget.estimate(request)>budget.inputLimit()*options.triggerRatio();
        if(pressure)for(int i=0;i<groups.size()-options.recentToolGroups();i++)for(var r:groups.get(i))
            if(!"getConfirmedProfile".equals(r.toolName())&&r.hasSingleText()&&ContextBudget.estimate(r.text())>512)chosen.add(r.id());
        var messages=new ArrayList<ChatMessage>();
        for(var m:request.messages()){
            if(m instanceof ToolExecutionResultMessage r&&chosen.contains(r.id())){
                try{
                    var node=JSON.createObjectNode();node.put("status","COMPACTED");node.put("toolCallId",r.id());node.put("tool",r.toolName());
                    node.put("warning","旧工具结果已从模型视图清理，不代表无结果或检查通过。必要时按原任务允许的工具重新补查；历史引用仅在所属任务内有效。");
                    messages.add(ToolExecutionResultMessage.builder().id(r.id()).toolName(r.toolName()).text(node.toString()).isError(r.isError()).attributes(r.attributes()).build());
                }catch(Exception e){throw new IllegalStateException(e);}
            }else messages.add(m);
        }
        var out=request.toBuilder().messages(messages).build();
        return new Plan(out,Set.copyOf(chosen),ContextBudget.estimate(request),ContextBudget.estimate(out));
    }
    public void commit(Plan plan){committed.addAll(plan.compacted());}
    public int committedCount(){return committed.size();}
}
