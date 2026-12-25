package com.skincarecopilot.context;

/** Stateful callers may handle L3; stateless callers must stop instead of summarizing safety inputs. */
public final class ContextEscalationRequired extends ContextLimitException {
    private final LayerDecision decision;
    public ContextEscalationRequired(LayerDecision decision){this.decision=decision;}
    public LayerDecision decision(){return decision;}
}
