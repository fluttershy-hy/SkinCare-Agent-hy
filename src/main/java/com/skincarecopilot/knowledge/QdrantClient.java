package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** 使用已核对的Qdrant 1.15.4 REST契约；不依赖Python或另外一套Agent SDK。 */
public class QdrantClient {
    private final String base,key;private final ObjectMapper json;private final HttpClient http;
    public QdrantClient(String base,String key,ObjectMapper json) {
        URI uri=URI.create(base);
        if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)
            throw new IllegalArgumentException("Qdrant地址无效");
        this.base=base.replaceAll("/+$","");this.key=key;this.json=json;
        http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }
    static String name(String name) {
        if(name==null||!name.matches("[a-zA-Z0-9_-]{1,150}"))throw new IllegalArgumentException("Qdrant集合名称无效");return name;
    }
    JsonNode request(String method,String path,Object body,boolean allowMissing) {
        try {
            var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(15)).header("Content-Type","application/json");
            if(!key.isBlank())b.header("api-key",key);
            b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            var response=http.send(b.build(),HttpResponse.BodyHandlers.ofString());
            if(allowMissing&&response.statusCode()==404)return null;
            if(response.statusCode()<200||response.statusCode()>=300)throw new IllegalStateException("Qdrant请求失败，HTTP "+response.statusCode());
            return json.readTree(response.body()).path("result");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException("Qdrant请求中断",e);}
        catch(java.io.IOException e){throw new IllegalStateException("Qdrant连接或响应异常",e);}
    }
    public void ensureCollection(String collection,int dimensions) {
        var info=request("GET","/collections/"+name(collection),null,true);
        if(info==null) {request("PUT","/collections/"+collection,Map.of("vectors",Map.of("size",dimensions,"distance","Cosine")),false);return;}
        var vectors=info.path("config").path("params").path("vectors");
        if(vectors.path("size").asInt()!=dimensions||!vectors.path("distance").asText().equals("Cosine"))
            throw new IllegalStateException("Qdrant集合维度或距离算法不兼容");
    }
    public void upsert(String collection,List<Map<String,Object>> points) {
        if(points.size()>128)throw new IllegalArgumentException("每批最多128个向量点");
        request("PUT","/collections/"+name(collection)+"/points?wait=true",Map.of("points",points),false);
    }
    public long count(String collection){return request("POST","/collections/"+name(collection)+"/points/count",Map.of("exact",true),false).path("count").asLong();}
    public void alias(String alias,String collection) {
        name(alias);name(collection);var aliases=request("GET","/aliases",null,false).path("aliases");String current=null;
        for(var a:aliases)if(a.path("alias_name").asText().equals(alias))current=a.path("collection_name").asText();
        if(collection.equals(current))return;
        var actions=new ArrayList<Object>();if(current!=null)actions.add(Map.of("delete_alias",Map.of("alias_name",alias)));
        actions.add(Map.of("create_alias",Map.of("alias_name",alias,"collection_name",collection)));
        request("POST","/collections/aliases",Map.of("actions",actions),false);
    }
    public List<KnowledgeService.SearchHit> search(String collection,float[] vector,int limit,String group,boolean curated,double threshold) {
        checkVector(vector);var body=new LinkedHashMap<String,Object>();body.put("query",vector);body.put("limit",limit);body.put("with_payload",true);
        body.put("score_threshold",curated?2*threshold-1:threshold);
        Map<String,Object> term=Map.of("key","collection","match",Map.of("value",group==null?"curated":group));
        body.put("filter",group==null&&!curated?Map.of("must_not",List.of(term)):Map.of("must",List.of(term)));
        var matches=new ArrayList<KnowledgeService.SearchHit>();
        for(var point:request("POST","/collections/"+name(collection)+"/points/query",body,false).path("points")) {
            double score=point.path("score").asDouble();matches.add(new KnowledgeService.SearchHit(curated?(score+1)/2:score,chunk(point.path("payload"))));
        }
        return List.copyOf(matches);
    }
    public List<KnowledgeChunk> chunks(String collection) {
        var result=new ArrayList<KnowledgeChunk>();JsonNode offset=null;var seen=new HashSet<String>();
        do {
            var body=new LinkedHashMap<String,Object>();body.put("limit",256);body.put("with_payload",true);body.put("with_vector",false);if(offset!=null)body.put("offset",offset);
            var page=request("POST","/collections/"+name(collection)+"/points/scroll",body,false);
            for(var point:page.path("points"))result.add(chunk(point.path("payload")));
            if(result.size()>200000)throw new IllegalStateException("知识片段超过当前本地BM25加载上限");
            offset=page.get("next_page_offset");
            if(offset!=null&&!offset.isNull()&&!seen.add(offset.toString()))throw new IllegalStateException("Qdrant分页未推进");
        }while(offset!=null&&!offset.isNull());return List.copyOf(result);
    }
    KnowledgeChunk chunk(JsonNode payload) {
        try{return json.treeToValue(payload.path("chunk"),KnowledgeChunk.class);}catch(Exception e){throw new IllegalStateException("Qdrant片段载荷无效",e);}
    }
    static void checkVector(float[] vector) {
        if(vector==null||vector.length!=512)throw new IllegalArgumentException("向量维度必须为512");
        double norm=0;for(float v:vector){if(!Float.isFinite(v))throw new IllegalArgumentException("向量包含非有限值");norm+=v*v;}
        if(norm==0)throw new IllegalArgumentException("不能导入全零向量");
    }
}
