# 上下文管理与缓存评测脚本

从仓库根目录执行。相对的输入、输出和 `data/` 路径仍以调用时工作目录为准；会自行切换到仓库根目录的脚本保持该行为。

| 文件 | 用途 |
| --- | --- |
| [cache-evaluation-gateway.py](cache-evaluation-gateway.py) | 真实模型评测采集转发器 |
| [check-deepseek-summary-thinking.py](check-deepseek-summary-thinking.py) | 真实模型摘要思考模式探测 |
| [check-summary-cache-mode.py](check-summary-cache-mode.py) | 真实模型摘要缓存模式探测 |
| [check-tail-source-fallback.py](check-tail-source-fallback.py) | 真实模型摘要来源回退探测 |
| [check-tail-user-cache.py](check-tail-user-cache.py) | 真实模型末尾摘要缓存探测 |
| [diagnose-summary-budget.py](diagnose-summary-budget.py) | 真实模型摘要输出预算探测 |
| [evaluate-layered-provider-gateway.py](evaluate-layered-provider-gateway.py) | 分层协议与真实供应商评测转发器 |
| [live-24turn-gateway.py](live-24turn-gateway.py) | 24 轮真实对照转发器 |
| [live-long-dialogue-gateway.py](live-long-dialogue-gateway.py) | 12 轮真实对照转发器 |
| [preflight-tail-summary.py](preflight-tail-summary.py) | 真实模型摘要协议预检 |
| [probe-prompt-cache.py](probe-prompt-cache.py) | 真实模型 Prompt Cache 探测 |
| [render-cache-report.py](render-cache-report.py) | 渲染已有缓存结果 |
| [report-layered-context.py](report-layered-context.py) | 汇总已有分层验收与回归 |
| [report-live-24turn.py](report-live-24turn.py) | 汇总已有 24 轮真实对照 |
| [report-live-long-dialogue.py](report-live-long-dialogue.py) | 汇总已有 12 轮真实对照 |
| [report-summary-thinking-java.py](report-summary-thinking-java.py) | 汇总已有 Java 摘要模式结果 |
| [report-tail-summary.py](report-tail-summary.py) | 汇总已有末尾摘要结果 |
| [requirements-cache-evaluation.txt](requirements-cache-evaluation.txt) | 历史缓存评测的 Python 依赖 |
| [summarize-cache-evaluation.py](summarize-cache-evaluation.py) | 聚合已有缓存调用日志 |

`check-*`、`diagnose-*`、`preflight-*`、`probe-*` 及通过转发器发出的请求可能消耗真实模型额度；目录整理验证不会执行这些调用。汇总脚本可能覆盖指定评测目录，复跑前应另存历史结果。

[设计与历史评测](../../docs/context-management/README.md)

[返回脚本总览](../README.md)
