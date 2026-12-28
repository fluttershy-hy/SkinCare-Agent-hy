# DAG 对照评测脚本

从仓库根目录执行。相对的输入、输出和 `data/` 路径仍以调用时工作目录为准；会自行切换到仓库根目录的脚本保持该行为。

| 文件 | 用途 |
| --- | --- |
| [evaluate-dag.py](evaluate-dag.py) | DAG 模拟对照；显式 --live 才请求真实模型 |
| [report-dag-evaluation.py](report-dag-evaluation.py) | 汇总已有 DAG 结果 |

[模块说明](../../docs/workflow/README.md)

[返回脚本总览](../README.md)
