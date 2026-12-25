package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.util.*;

/** Model-view projection only. Never mutate the original safety-check data or invent evidence IDs. */
public final class ToolOutputLimiter {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Set<String> IMPORTANT=Set.of("id","productId","offerId","name","status","sourceUrl",
            "specificationKey","evidenceRef","unconfirmed","gaps","simulated","total","currency","version");
    private ToolOutputLimiter(){}
    public static String limit(String raw,int budget){
        if(ContextBudget.estimate(raw)<=budget)return raw;
        ObjectNode result=JSON.createObjectNode();
        result.put("status","PARTIAL");result.put("truncated",true);
        result.put("warning","仅为受限模型视图；缺失字段不能视为不存在。需按现有授权工具缩小范围补查；Java保留完整原数据。");
        try { result.set("data",project(JSON.readTree(raw),0)); }
        catch(Exception e){result.put("excerpt",ContextBudget.prefix(raw,Math.max(0,budget/3)));}
        if(ContextBudget.estimate(result.toString())>budget){
            result.remove("data");result.remove("excerpt");
            result.put("status","OUTPUT_TOO_LARGE");
            result.put("warning","结果过大，未注入详情；请通过现有授权工具缩小查询或字段范围，不能推断缺失事实。");
        }
        if(ContextBudget.estimate(result.toString())>budget)throw new ContextLimitException();
        return result.toString();
    }
    private static JsonNode project(JsonNode n,int depth){
        if(n==null)return NullNode.instance;
        if(depth>5)return TextNode.valueOf("[omitted]");
        if(n.isTextual())return TextNode.valueOf(ContextBudget.prefix(n.asText(),600)+(ContextBudget.estimate(n.asText())>600?"[truncated]":""));
        if(n.isArray()){var a=JSON.createArrayNode();for(int i=0;i<Math.min(5,n.size());i++)a.add(project(n.get(i),depth+1));return a;}
        if(n.isObject()){
            var o=JSON.createObjectNode();n.fields().forEachRemaining(e->{if(IMPORTANT.contains(e.getKey()))o.set(e.getKey(),project(e.getValue(),depth+1));});
            n.fields().forEachRemaining(e->{if(o.size()<18&&!o.has(e.getKey()))o.set(e.getKey(),project(e.getValue(),depth+1));});return o;
        }
        return n;
    }
}
