package com.skincarecopilot.context;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

@Component
public record ContextOptimizationPolicy(boolean compactEnabled,int recentToolGroups,double triggerRatio,String cacheMode,boolean prefixEnabled) {
    @Autowired public ContextOptimizationPolicy(@Value("${SKINCARE_CONTEXT_COMPACT_ENABLED:true}") boolean compactEnabled,
            @Value("${SKINCARE_CONTEXT_RECENT_TOOL_GROUPS:1}") int recentToolGroups,
            @Value("${SKINCARE_CONTEXT_COMPACT_TRIGGER:0.60}") double triggerRatio,
            @Value("${SKINCARE_PROMPT_CACHE_MODE:UNSUPPORTED}") String cacheMode,
            @Value("${SKINCARE_CONTEXT_PREFIX_ENABLED:${SKINCARE_CONTEXT_ENABLED:true}}") boolean prefixEnabled){
        if(recentToolGroups<1||recentToolGroups>8||!Double.isFinite(triggerRatio)||triggerRatio<0.1||triggerRatio>0.95
                ||!(cacheMode.equals("UNSUPPORTED")||cacheMode.equals("AUTOMATIC_PREFIX")))
            throw new IllegalArgumentException("Unsupported context optimization/cache configuration; explicit breakpoints are not implemented");
        this.compactEnabled=compactEnabled;this.recentToolGroups=recentToolGroups;this.triggerRatio=triggerRatio;this.cacheMode=cacheMode;this.prefixEnabled=prefixEnabled;
    }
    public ContextOptimizationPolicy(boolean compactEnabled,int recentToolGroups,double triggerRatio,String cacheMode){
        this(compactEnabled,recentToolGroups,triggerRatio,cacheMode,true);
    }
    public static ContextOptimizationPolicy defaults(){return defaults(true);}
    public static ContextOptimizationPolicy defaults(boolean prefixEnabled){return new ContextOptimizationPolicy(true,1,0.60,"UNSUPPORTED",prefixEnabled);}
}
