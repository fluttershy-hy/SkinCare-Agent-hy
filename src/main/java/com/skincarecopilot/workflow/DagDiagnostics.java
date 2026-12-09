package com.skincarecopilot.workflow;

/** 诊断只传递分支与计数，不包含用户输入、画像、模型原文或密钥。 */
public interface DagDiagnostics {
    String workflowVersion();
    String branch();
}
