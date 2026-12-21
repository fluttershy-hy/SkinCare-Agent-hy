package com.skincarecopilot.knowledge;

import com.skincarecopilot.storage.SqlUpsert;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

public final class KnowledgeIndexRepository {
    public record Active(String collection,String hash,int points) { }
    private final JdbcTemplate jdbc;private final String alias;
    private static final Map<String,ReentrantLock> LOCAL_LOCKS=new ConcurrentHashMap<>();
    public KnowledgeIndexRepository(JdbcTemplate jdbc,String alias){QdrantClient.name(alias);this.jdbc=jdbc;this.alias=alias;}
    public Active active() {
        return jdbc.query("SELECT active_collection,corpus_hash,point_count FROM knowledge_index_state WHERE alias_name=?",(r,n)->new Active(r.getString(1),r.getString(2),r.getInt(3)),alias).stream().findFirst().orElse(null);
    }
    public AutoCloseable writerLock() throws Exception {
        // MySQL命名锁绑定专用连接；进程退出会释放，不冒充跨进程的JVM锁。
        if(SqlUpsert.mysql(jdbc)) {
            Connection c=Objects.requireNonNull(jdbc.getDataSource()).getConnection();String name="skincare-index-"+Integer.toHexString(alias.hashCode());
            try(var ps=c.prepareStatement("SELECT GET_LOCK(?,0)")){ps.setString(1,name);try(var r=ps.executeQuery()){if(!r.next()||r.getInt(1)!=1)throw new IllegalStateException("已有知识索引发布任务运行");}}
            catch(Exception e){c.close();throw e;}
            return ()->{try(var ps=c.prepareStatement("SELECT RELEASE_LOCK(?)")){ps.setString(1,name);ps.execute();}finally{c.close();}};
        }
        var lock=LOCAL_LOCKS.computeIfAbsent(alias,k->new ReentrantLock());if(!lock.tryLock())throw new IllegalStateException("已有知识索引发布任务运行");return lock::unlock;
    }
    public void start(String id,String collection,String hash,int size) {
        jdbc.update("INSERT INTO knowledge_index_job(job_id,alias_name,collection_name,corpus_hash,status,expected_points,written_points,started_at) VALUES (?,?,?,?,?,?,?,?)",id,alias,collection,hash,"BUILDING",size,0,Instant.now().toString());
    }
    public void progress(String id,int written){jdbc.update("UPDATE knowledge_index_job SET written_points=? WHERE job_id=?",written,id);}
    public void status(String id,String status,String error){jdbc.update("UPDATE knowledge_index_job SET status=?,error_code=?,finished_at=? WHERE job_id=?",status,error,Instant.now().toString(),id);}
    public void document(String id,String title,String url,String type,String hash) {
        SqlUpsert.write(jdbc,"knowledge_document",List.of("document_id","title","source_url","source_type","content_hash","updated_at"),List.of("document_id"),id,title,url,type,hash,Instant.now().toString());
    }
    public void publish(String id,String collection,String hash,int points) {
        new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource()))).executeWithoutResult(tx->{
            SqlUpsert.write(jdbc,"knowledge_index_state",List.of("alias_name","active_collection","corpus_hash","embedding_model","dimensions","point_count","updated_at"),List.of("alias_name"),alias,collection,hash,KnowledgeService.MODEL,512,points,Instant.now().toString());
            status(id,"ACTIVE",null);
        });
    }
    public Map<String,Object> status() {
        var a=active();var report=new LinkedHashMap<String,Object>();report.put("backend","qdrant");report.put("ready",a!=null);report.put("activeCollection",a==null?null:a.collection());report.put("points",a==null?0:a.points());
        var jobs=jdbc.queryForList("SELECT job_id,status,expected_points,written_points,error_code FROM knowledge_index_job WHERE alias_name=? ORDER BY started_at DESC LIMIT 1",alias);report.put("lastJob",jobs.isEmpty()?null:jobs.get(0));return report;
    }
}
