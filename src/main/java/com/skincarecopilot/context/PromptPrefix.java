package com.skincarecopilot.context;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Stable public prompt/schema manifest; never a claim of a provider cache hit. */
public final class PromptPrefix {
    private static final ObjectMapper JSON=new ObjectMapper();
    public static final String VERSION="prefix-v1";
    private PromptPrefix(){}
    public static ChatRequest normalize(ChatRequest request){
        if(request.toolSpecifications()==null||request.toolSpecifications().isEmpty())return request;
        var tools=request.toolSpecifications().stream().sorted(Comparator.comparing(ToolSpecification::name))
                .map(t->{try{return ToolSpecification.fromJson(canonical(JSON.readTree(t.toJson())).toString());}
                    catch(Exception e){throw new IllegalStateException("Cannot normalize tool schema",e);}}).toList();
        return request.toBuilder().toolSpecifications(tools).build();
    }
    public static String fingerprint(ChatRequest request){
        try{
            var manifest=JSON.createObjectNode();manifest.put("version",VERSION);
            manifest.set("system",JSON.valueToTree(request.messages().stream().filter(m->m instanceof SystemMessage)
                    .map(m->((SystemMessage)m).text()).toList()));
            var tools=manifest.putArray("tools");
            if(request.toolSpecifications()!=null)for(var t:request.toolSpecifications())tools.add(canonical(JSON.readTree(t.toJson())));
            manifest.put("model",String.valueOf(request.modelName()));
            manifest.put("responseFormat",String.valueOf(request.responseFormat()));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(manifest.toString().getBytes(StandardCharsets.UTF_8)));
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    private static JsonNode canonical(JsonNode node){
        if(node.isObject()){
            var out=JSON.createObjectNode();var keys=new ArrayList<String>();node.fieldNames().forEachRemaining(keys::add);Collections.sort(keys);
            for(String k:keys)out.set(k,canonical(node.get(k)));return out;
        }
        if(node.isArray()){var out=JSON.createArrayNode();node.forEach(n->out.add(canonical(n)));return out;}
        return node;
    }
}
