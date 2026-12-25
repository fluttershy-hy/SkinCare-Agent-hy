package com.skincarecopilot.context;

import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/context")
public class ContextCapabilitiesController {
    private final ContextOptimizationPolicy options;
    private final ContextPolicy policy;
    public ContextCapabilitiesController(ContextOptimizationPolicy options,ContextPolicy policy){this.options=options;this.policy=policy;}
    @GetMapping("/capabilities") public Map<String,Object> capabilities(){return Map.of(
            "prefixVersion",PromptPrefix.VERSION,"cacheMode",options.cacheMode(),"cacheHitVerified",false,
            "explicitBreakpoints",false,"cacheReadTokensAvailable",false,"countMethod",ContextBudget.METHOD,
            "toolCompaction",policy.enabled()&&options.compactEnabled());}
}
