package com.skincarecopilot.context;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Per-model deployment configuration. Counts are conservative estimates, not provider usage. */
@Component
public record ContextPolicy(boolean enabled, int windowTokens, int outputTokens, int marginTokens,
                            int toolTokens, int allToolTokens, int recentTurns, int batchTurns,
                            int summaryTokens, int summaryOutputTokens) {
    @Autowired
    public ContextPolicy(@Value("${SKINCARE_CONTEXT_ENABLED:true}") boolean enabled,
            @Value("${SKINCARE_CONTEXT_WINDOW:32768}") int windowTokens,
            @Value("${SKINCARE_CONTEXT_OUTPUT:2048}") int outputTokens,
            @Value("${SKINCARE_CONTEXT_MARGIN:1024}") int marginTokens,
            @Value("${SKINCARE_CONTEXT_TOOL:8192}") int toolTokens,
            @Value("${SKINCARE_CONTEXT_ALL_TOOLS:16384}") int allToolTokens,
            @Value("${SKINCARE_CONTEXT_RECENT_TURNS:8}") int recentTurns,
            @Value("${SKINCARE_CONTEXT_BATCH_TURNS:16}") int batchTurns,
            @Value("${SKINCARE_CONTEXT_SUMMARY:8192}") int summaryTokens,
            @Value("${SKINCARE_CONTEXT_SUMMARY_OUTPUT:1024}") int summaryOutputTokens) {
        if(windowTokens<4096||outputTokens<64||marginTokens<128||outputTokens+marginTokens>=windowTokens
                ||toolTokens<512||allToolTokens<toolTokens||allToolTokens>windowTokens
                ||recentTurns<1||recentTurns>10||batchTurns<1||batchTurns>40
                ||summaryTokens<512||summaryTokens>=windowTokens-outputTokens-marginTokens
                ||summaryOutputTokens<128||summaryOutputTokens>outputTokens)
            throw new IllegalArgumentException("Invalid context budget configuration");
        this.enabled=enabled;this.windowTokens=windowTokens;this.outputTokens=outputTokens;
        this.marginTokens=marginTokens;this.toolTokens=toolTokens;this.allToolTokens=allToolTokens;
        this.recentTurns=recentTurns;this.batchTurns=batchTurns;this.summaryTokens=summaryTokens;
        this.summaryOutputTokens=summaryOutputTokens;
    }
    public static ContextPolicy defaults(){return new ContextPolicy(true,32768,2048,1024,8192,16384,8,16,8192,1024);}
    public int inputLimit(){return windowTokens-outputTokens-marginTokens;}
}
