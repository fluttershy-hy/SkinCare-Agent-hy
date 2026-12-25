package com.skincarecopilot.context;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Thresholds are fractions of usable INPUT budget, never conversation-turn counts. */
@Component
public record LayeredPolicy(double l2Trigger,double l3Trigger,int recentWindowBudget,int historyPageSize,int maxHistoryPages) {
    public LayeredPolicy(@Value("${SKINCARE_CONTEXT_L2_TRIGGER:${SKINCARE_CONTEXT_COMPACT_TRIGGER:0.60}}") double l2Trigger,
            @Value("${SKINCARE_CONTEXT_L3_TRIGGER:0.85}") double l3Trigger,
            @Value("${SKINCARE_CONTEXT_RECENT_BUDGET:8192}") int recentWindowBudget,
            @Value("${SKINCARE_CONTEXT_HISTORY_PAGE_SIZE:64}") int historyPageSize,
            @Value("${SKINCARE_CONTEXT_HISTORY_MAX_PAGES:64}") int maxHistoryPages){
        if(!Double.isFinite(l2Trigger)||!Double.isFinite(l3Trigger)||l2Trigger<=0||l3Trigger<=l2Trigger||l3Trigger>=1
                ||recentWindowBudget<256||historyPageSize<1||historyPageSize>100||maxHistoryPages<1||maxHistoryPages>256)
            throw new IllegalArgumentException("Invalid layered context policy");
        this.l2Trigger=l2Trigger;this.l3Trigger=l3Trigger;this.recentWindowBudget=recentWindowBudget;
        this.historyPageSize=historyPageSize;this.maxHistoryPages=maxHistoryPages;
    }
    public static LayeredPolicy defaults(){return new LayeredPolicy(.60,.85,8192,64,64);}
    public int l2At(int inputBudget){return (int)Math.ceil(inputBudget*l2Trigger);}
    public int l3At(int inputBudget){return (int)Math.ceil(inputBudget*l3Trigger);}
}
