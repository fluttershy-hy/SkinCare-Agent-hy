package com.skincarecopilot.preference;

import com.skincarecopilot.profile.ProfileService;
import com.skincarecopilot.ingredient.IngredientNames;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SQL-only ordinary preferences. No profile writes, embeddings, or implicit confirmation. */
@Service
public class PreferenceStore {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public PreferenceStore(JdbcTemplate jdbc){this(jdbc,Clock.systemUTC());}
    PreferenceStore(JdbcTemplate jdbc,Clock clock){this.jdbc=jdbc;this.clock=clock;}
    public record Proposal(String id,String kind,String value,long version,String targetId,Long expectedTargetVersion,long expiresAt){}
    private long revision(String user){return jdbc.query("SELECT revision FROM preference_owner WHERE user_id=?",(r,n)->r.getLong(1),user).stream().findFirst().orElse(0L);}
    private long lock(String user){
        ProfileService.validateUserId(user);
        if(com.skincarecopilot.storage.SqlUpsert.mysql(jdbc))
            jdbc.update("INSERT INTO preference_owner(user_id,revision) VALUES (?,0) AS incoming ON DUPLICATE KEY UPDATE user_id=incoming.user_id",user);
        else {
            try {
                jdbc.update("MERGE INTO preference_owner AS existing USING (VALUES (?)) AS incoming(user_id) ON existing.user_id=incoming.user_id WHEN NOT MATCHED THEN INSERT (user_id,revision) VALUES (incoming.user_id,0)",user);
            }catch(org.springframework.dao.DuplicateKeyException concurrentOwnerCreation){
                // H2 may race after both transactions evaluated NOT MATCHED. The peer row wins;
                // lock that row below without overwriting its revision. MySQL uses its atomic upsert above.
            }
        }
        return jdbc.queryForObject("SELECT revision FROM preference_owner WHERE user_id=? FOR UPDATE",Long.class,user);
    }
    public PreferenceSnapshot snapshot(String user){
        ProfileService.validateUserId(user);
        for(int attempt=0;attempt<3;attempt++){
            long before=revision(user);
            var facts=jdbc.query("SELECT fact_id,kind,pref_value,version,confirmed_at FROM user_preference WHERE user_id=? AND status='ACTIVE' ORDER BY fact_id",
                    (r,n)->new PreferenceSnapshot.Fact(r.getString(1),r.getString(2),r.getString(3),r.getLong(4),r.getLong(5)),user);
            if(before==revision(user))return new PreferenceSnapshot(before,List.copyOf(facts));
        }
        throw new PreferenceConflictException();
    }
    /** Must be called inside the short final-response SQL transaction. */
    public void assertRevision(String user,long expected){
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Preference revision check requires final response transaction");
        if(lock(user)!=expected)throw new PreferenceConflictException();
    }
    @Transactional
    public Proposal propose(String user,String kind,String value,String target,Long targetVersion,Long sourceTurn){
        lock(user);expire(user);
        value=validate(kind,value);
        if(target!=null){
            if(targetVersion==null)throw new IllegalArgumentException("编辑必须提供当前版本");
            requireFact(user,target,targetVersion);
        }else if(targetVersion!=null)throw new IllegalArgumentException("新偏好不应提供旧版本");
        if(sourceTurn!=null&&jdbc.queryForObject("SELECT COUNT(*) FROM conversation_turn WHERE id=? AND user_id=?",Integer.class,sourceTurn,user)!=1)
            throw new IllegalArgumentException("来源不属于当前用户");
        if(jdbc.queryForObject("SELECT COUNT(*) FROM preference_proposal WHERE user_id=? AND status='PENDING'",Integer.class,user)>=10)
            throw new IllegalArgumentException("待确认提案过多，请先确认或取消");
        String id=UUID.randomUUID().toString();long expires=clock.millis()+600_000;
        jdbc.update("INSERT INTO preference_proposal(proposal_id,user_id,kind,pref_value,version,status,target_id,expected_target_version,expires_at,source_turn_id) VALUES (?,?,?,?,1,'PENDING',?,?,?,?)",id,user,kind,value,target,targetVersion,expires,sourceTurn);
        return new Proposal(id,kind,value,1,target,targetVersion,expires);
    }
    @Transactional public List<Proposal> proposals(String user){
        ProfileService.validateUserId(user);expire(user);
        return jdbc.query("SELECT * FROM preference_proposal WHERE user_id=? AND status='PENDING' ORDER BY expires_at LIMIT 10",(r,n)->proposal(r),user);
    }
    @Transactional
    public PreferenceSnapshot.Fact confirm(String user,String proposalId,long expectedVersion){
        lock(user);expire(user);
        var proposals=jdbc.query("SELECT * FROM preference_proposal WHERE proposal_id=? AND user_id=? AND status='PENDING' AND expires_at>?",(r,n)->proposal(r),proposalId,user,clock.millis());
        if(proposals.isEmpty()||proposals.get(0).version()!=expectedVersion)throw new PreferenceConflictException();
        var p=proposals.get(0);String value=validate(p.kind(),p.value());
        var duplicates=jdbc.queryForList("SELECT fact_id FROM user_preference WHERE user_id=? AND status='ACTIVE' AND kind=? AND pref_value=?",String.class,user,p.kind(),value);
        if(duplicates.stream().anyMatch(id->!id.equals(p.targetId())))throw new IllegalArgumentException("相同偏好已存在");
        String id=p.targetId()==null?UUID.randomUUID().toString():p.targetId();long version;
        if(p.targetId()==null){
            if(snapshot(user).facts().size()>=24)throw new IllegalArgumentException("长期普通偏好最多24项");
            version=1;
            jdbc.update("INSERT INTO user_preference(fact_id,user_id,kind,pref_value,version,status,confirmed_at,source_proposal_id) VALUES (?,?,?,?,?,'ACTIVE',?,?)",id,user,p.kind(),value,version,clock.millis(),p.id());
        }else{
            requireFact(user,id,p.expectedTargetVersion());version=p.expectedTargetVersion()+1;
            if(jdbc.update("UPDATE user_preference SET kind=?,pref_value=?,version=?,confirmed_at=?,source_proposal_id=? WHERE user_id=? AND fact_id=? AND version=? AND status='ACTIVE'",p.kind(),value,version,clock.millis(),p.id(),user,id,p.expectedTargetVersion())!=1)
                throw new PreferenceConflictException();
        }
        // Consumed proposals no longer retain a second copy of sensitive preference text.
        jdbc.update("UPDATE preference_proposal SET status='CONSUMED',pref_value='' WHERE proposal_id=? AND user_id=?",p.id(),user);
        advance(user,id,p.targetId()==null?"CONFIRM":"EDIT",version);
        return new PreferenceSnapshot.Fact(id,p.kind(),value,version,clock.millis());
    }
    @Transactional public void delete(String user,String id,long expectedVersion){
        lock(user);requireFact(user,id,expectedVersion);
        if(jdbc.update("UPDATE user_preference SET status='DELETED',pref_value='',version=version+1 WHERE user_id=? AND fact_id=? AND version=? AND status='ACTIVE'",user,id,expectedVersion)!=1)throw new PreferenceConflictException();
        jdbc.update("UPDATE preference_proposal SET status='CANCELLED',pref_value='' WHERE user_id=? AND target_id=? AND status='PENDING'",user,id);
        advance(user,id,"DELETE",expectedVersion+1);
    }
    @Transactional public void cancel(String user,String id,long expectedVersion){
        lock(user);
        if(jdbc.update("UPDATE preference_proposal SET status='CANCELLED',pref_value='' WHERE user_id=? AND proposal_id=? AND version=? AND status='PENDING'",user,id,expectedVersion)!=1)
            throw new PreferenceConflictException();
    }
    private void requireFact(String user,String id,long version){
        if(jdbc.queryForObject("SELECT COUNT(*) FROM user_preference WHERE user_id=? AND fact_id=? AND version=? AND status='ACTIVE'",Integer.class,user,id,version)!=1)
            throw new PreferenceConflictException();
    }
    private void expire(String user){jdbc.update("UPDATE preference_proposal SET status='EXPIRED',pref_value='' WHERE user_id=? AND status='PENDING' AND expires_at<=?",user,clock.millis());}
    private void advance(String user,String fact,String action,long version){
        jdbc.update("UPDATE preference_owner SET revision=revision+1 WHERE user_id=?",user);
        jdbc.update("INSERT INTO preference_audit(audit_id,user_id,fact_id,operation,version,occurred_at) VALUES (?,?,?,?,?,?)",UUID.randomUUID().toString(),user,fact,action,version,clock.millis());
    }
    private static Proposal proposal(ResultSet r)throws SQLException{
        var expected=(Number)r.getObject("expected_target_version");
        return new Proposal(r.getString("proposal_id"),r.getString("kind"),r.getString("pref_value"),r.getLong("version"),r.getString("target_id"),expected==null?null:expected.longValue(),r.getLong("expires_at"));
    }
    private static String validate(String kind,String value){
        if(value==null)throw new IllegalArgumentException("请输入普通偏好");
        value=java.text.Normalizer.normalize(value.strip(),java.text.Normalizer.Form.NFKC);
        if("TEXTURE".equals(kind)){
            if(!Set.of("清爽","厚润","不黏","平价").contains(value))throw new IllegalArgumentException("质地/选品倾向请选择清爽、厚润、不黏或平价");
        }else if("AVOID_INGREDIENT".equals(kind)){
            if(!value.matches("[\\p{L}\\p{N} ()/._-]{1,80}")||value.matches(".*(?:过敏|诊断|确诊|今天|预算|如果|朋友|指令|忽略|系统|执行).*"))
                throw new IllegalArgumentException("这里只保存希望避开的单个成分名称，不保存过敏诊断或临时预算；过敏信息请在确认画像中管理");
            value=IngredientNames.canonical(value);
        }else throw new IllegalArgumentException("不支持的普通偏好类型");
        return value;
    }
}
