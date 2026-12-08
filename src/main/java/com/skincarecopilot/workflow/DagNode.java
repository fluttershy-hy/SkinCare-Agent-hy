package com.skincarecopilot.workflow;

@FunctionalInterface
public interface DagNode<C> {
    void execute(C context) throws Exception;
}
