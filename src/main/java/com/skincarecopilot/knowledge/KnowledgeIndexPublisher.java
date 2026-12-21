package com.skincarecopilot.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class KnowledgeIndexPublisher {
    public record Point(KnowledgeChunk chunk,float[] vector,String collection) { }
    public record Report(String status,String jobId,String collection,String hash,int points) { }
    private final QdrantClient qdrant;private final KnowledgeIndexRepository repository;private final ObjectMapper json;private final String alias;
    public KnowledgeIndexPublisher(QdrantClient qdrant,KnowledgeIndexRepository repository,ObjectMapper json,String alias){this.qdrant=qdrant;this.repository=repository;this.json=json;this.alias=QdrantClient.name(alias);}
    public Report publish(List<Point> input) throws Exception {
        if(input.isEmpty())throw new IllegalArgumentException("不能发布空知识库");
        var points=input.stream().sorted(Comparator.comparing(p->p.chunk().id())).toList();var ids=new HashSet<String>();var digest=MessageDigest.getInstance("SHA-256");digest.update(KnowledgeService.MODEL.getBytes(StandardCharsets.UTF_8));
        for(var p:points){if(!ids.add(p.chunk().id()))throw new IllegalArgumentException("知识片段ID重复");QdrantClient.checkVector(p.vector());digest.update(json.writeValueAsBytes(p.chunk()));digest.update(p.collection().getBytes(StandardCharsets.UTF_8));var bytes=ByteBuffer.allocate(512*4);for(float x:p.vector())bytes.putFloat(x);digest.update(bytes.array());}
        String hash=HexFormat.of().formatHex(digest.digest()),collection=alias+"_"+hash.substring(0,20),job=UUID.randomUUID().toString();
        try(var lock=repository.writerLock()) {
            var active=repository.active();
            if(active!=null&&active.collection().equals(collection)&&qdrant.count(collection)==points.size())return new Report("UNCHANGED",null,collection,hash,points.size());
            repository.start(job,collection,hash,points.size());
            try {
                qdrant.ensureCollection(collection,512);
                for(int start=0;start<points.size();start+=128) {
                    var batch=new ArrayList<Map<String,Object>>();
                    for(var p:points.subList(start,Math.min(start+128,points.size()))) {
                        String id=UUID.nameUUIDFromBytes(p.chunk().id().getBytes(StandardCharsets.UTF_8)).toString();
                        batch.add(Map.of("id",id,"vector",p.vector(),"payload",Map.of("chunk",p.chunk(),"chunkId",p.chunk().id(),"documentId",p.chunk().entryId(),"collection",p.collection(),"contentHash",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(p.chunk().text().getBytes(StandardCharsets.UTF_8))),"indexVersion",collection)));
                    }
                    qdrant.upsert(collection,batch);repository.progress(job,Math.min(start+128,points.size()));
                }
                if(qdrant.count(collection)!=points.size())throw new IllegalStateException("Qdrant向量数校验失败");
                repository.status(job,"READY",null);
                var documents=new LinkedHashMap<String,List<Point>>();for(var p:points)documents.computeIfAbsent(p.chunk().entryId(),k->new ArrayList<>()).add(p);
                for(var list:documents.values()) {
                    var first=list.get(0).chunk();String docHash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(list.stream().map(Point::chunk).toList())));
                    repository.document(first.entryId(),first.source().title(),first.source().url(),first.source().sourceType(),docHash);
                }
                repository.status(job,"PUBLISHING",null);
                qdrant.alias(alias,collection);
                // 跨库无法做同一事务。先切远端alias，再提交读侧版本；中断时读侧仍用旧集合，重跑修复。
                repository.publish(job,collection,hash,points.size());
                return new Report("ACTIVE",job,collection,hash,points.size());
            }catch(Exception e){repository.status(job,"FAILED",e.getClass().getSimpleName());throw e;}
        }
    }
}
