package com.skincarecopilot.context;

/** Measurements must come from the same assembled request and counter. */
public record LayerDecision(Action action,String reason,int before,int after,int inputBudget,int l2At,int l3At,String countMethod) {
    public enum Action { NORMAL,L2_PLAN,L2_APPLY,L3_REQUIRED,STOP }
    public static LayerDecision decide(int before,int after,boolean eligible,boolean compacted,boolean waiting,
            int inputBudget,LayeredPolicy policy){
        if(before<0||after<0||inputBudget<=0)throw new IllegalArgumentException("Invalid context measurement");
        int l2=policy.l2At(inputBudget),l3=policy.l3At(inputBudget);Action action;String reason;
        if(after>=l3){action=Action.L3_REQUIRED;reason=eligible?"L2_RECLAIM_INSUFFICIENT":"NATURAL_HISTORY_PRESSURE";}
        else if(compacted){action=Action.L2_APPLY;reason="L2_RECLAIM_SUFFICIENT";}
        else if(waiting){action=Action.L2_PLAN;reason="PROTECT_PREFIX_ONE_REQUEST";}
        else {action=Action.NORMAL;reason=before<l2?"BELOW_L2_THRESHOLD":"NO_ELIGIBLE_RESULTS_SAFE";}
        return new LayerDecision(action,reason,before,after,inputBudget,l2,l3,ContextBudget.METHOD);
    }
    public boolean needsSummary(){return action==Action.L3_REQUIRED;}
}
