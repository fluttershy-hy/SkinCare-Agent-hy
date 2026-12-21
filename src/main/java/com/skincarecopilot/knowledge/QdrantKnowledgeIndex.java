package com.skincarecopilot.knowledge;

import java.util.*;

/** 读侧以MySQL已提交的版本为准，每个请求固定一个集合，避免双写窗口混用新旧片段。 */
public final class QdrantKnowledgeIndex {
    public record Snapshot(String collection,List<KnowledgeChunk> chunks) { }
    private final QdrantClient qdrant;private final KnowledgeIndexRepository repository;
    private volatile Snapshot cache;
    public QdrantKnowledgeIndex(QdrantClient qdrant,KnowledgeIndexRepository repository){this.qdrant=qdrant;this.repository=repository;}
    public synchronized Snapshot snapshot() {
        var active=repository.active();if(active==null)throw new IllegalStateException("知识索引尚未发布，请先运行KnowledgeIndexCli");
        if(cache==null||!cache.collection().equals(active.collection())) {
            var chunks=qdrant.chunks(active.collection());if(chunks.size()!=active.points())throw new IllegalStateException("知识索引片段数与已发布版本不符");
            cache=new Snapshot(active.collection(),chunks);
        }return cache;
    }
    public List<KnowledgeService.SearchHit> semantic(Snapshot s,float[] query,int limit) {
        var hits=new ArrayList<>(qdrant.search(s.collection(),query,limit,"curated",true,0.60));
        hits.addAll(qdrant.search(s.collection(),query,limit,null,false,0.60));hits.sort(Comparator.comparingDouble(KnowledgeService.SearchHit::score).reversed());return hits;
    }
    public List<KnowledgeService.SearchHit> books(Snapshot s,float[] query,int limit,String group,double score){return qdrant.search(s.collection(),query,limit,group,false,score);}
    public Map<String,Object> status(){
        var report=new LinkedHashMap<>(repository.status());var active=repository.active();
        if(active!=null)try {long count=qdrant.count(active.collection());report.put("remotePoints",count);
            if(count!=active.points()){report.put("ready",false);report.put("error","POINT_COUNT_MISMATCH");}}
        catch(IllegalStateException unavailable){report.put("ready",false);report.put("error","QDRANT_UNAVAILABLE");}
        return report;
    }
}
