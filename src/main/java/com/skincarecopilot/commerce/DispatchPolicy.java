package com.skincarecopilot.commerce;

import com.skincarecopilot.recommendation.Recommendation.Requirements;
import java.util.*;

/** 只决定执行资格与路径，不生成产品事实。模型在 MODEL_CHOICE 资格内选择工具或专家。 */
public final class DispatchPolicy {
    public static final String VERSION="dispatch-v1";
    public enum Path { DIRECT_TOOL, MODEL_CHOICE, WORKER, REUSE, SKIP, NEEDS_INPUT }
    public record Decision(String traceId,int requirementVersion,String stage,Path path,String worker,
            String source,List<String> reasons,String policyVersion) { }
    public Decision research(String trace,int revision,String mode,String request,Requirements needs) {
        if(needs.productId()!=null)return decision(trace,revision,"RESEARCH",Path.DIRECT_TOOL,null,"JAVA", "已指定产品，目录读取即可");
        if(mode.equals("direct"))return decision(trace,revision,"RESEARCH",Path.DIRECT_TOOL,null,"CONFIG", "显式直接工具模式");
        if(mode.equals("single"))return decision(trace,revision,"RESEARCH",Path.MODEL_CHOICE,null,"CONFIG", "单Agent对照保留相同工具");
        String text=request+" "+needs.goal()+" "+String.join(" ",needs.preferences());
        if(text.matches("(?s).*(?:比较|对比|研究|查证|查依据|证据|补充资料|补查|调整查询|详情|版本差异).*"))
            return decision(trace,revision,"RESEARCH",Path.MODEL_CHOICE,"PRODUCT_RESEARCH","JAVA", "存在比较或补证探索需求", "主模型可在受限工具和研究专家间选择");
        return decision(trace,revision,"RESEARCH",Path.DIRECT_TOOL,null,"JAVA", "基础类别筛选可由目录与规则完成", "没有要求多步证据研究");
    }
    public Decision quote(String trace,int revision,String mode,String request,int products,int offers,boolean reused) {
        if(products==0)return decision(trace,revision,"QUOTE",Path.SKIP,null,"JAVA", "Java约束检查后没有可报价候选");
        if(mode.equals("single"))return decision(trace,revision,"QUOTE",Path.MODEL_CHOICE,null,"CONFIG", "同工具单Agent对照");
        if(mode.equals("direct")||products==1)return decision(trace,revision,"QUOTE",Path.DIRECT_TOOL,null,"JAVA", "单产品或显式工具模式，Java直接计算");
        if(reused&&!request.matches("(?s).*(?:比较商家|补查|最低到手|再比较|多商家).*"))
            return decision(trace,revision,"QUOTE",Path.DIRECT_TOOL,null,"JAVA", "仅更新现有条件，复用资料并重算报价");
        if(offers>3&&request.matches("(?s).*(?:比较|对比|研究|补查|最低到手|多商家).*"))
            return decision(trace,revision,"QUOTE",Path.MODEL_CHOICE,"QUOTE_AGENT","JAVA", "多候选、多报价且有比较需求", "主模型决定是否派发报价专家");
        return decision(trace,revision,"QUOTE",Path.DIRECT_TOOL,null,"JAVA", "有限本地报价可直接批量计算", "未满足多步报价探索条件");
    }
    static Decision decision(String trace,int revision,String stage,Path path,String worker,String source,String...reasons) {
        return new Decision(trace,revision,stage,path,worker,source,List.of(reasons),VERSION);
    }
}
