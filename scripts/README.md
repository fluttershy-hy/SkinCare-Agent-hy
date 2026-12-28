# 模块脚本导航

所有命令默认从仓库根目录执行。脚本已移入功能子目录，详见 [旧路径到新路径映射](../docs/project/file-moves.json)。

| 模块 | 内容 |
| --- | --- |
| [context-management](context-management/README.md) | 上下文管理与缓存评测 |
| [knowledge](knowledge/README.md) | 知识导入与检索配置 |
| [commerce](commerce/README.md) | 目录数据与派发评测 |
| [workflow](workflow/README.md) | DAG 对照评测 |
| [storage](storage/README.md) | 存储迁移与索引运维 |
| [preference](preference/README.md) | 普通偏好页面验证 |

## 常用命令

```bash
# 存储状态（会连接配置的数据库与向量服务）
bash scripts/storage/storage-cli.sh status

# 本地书籍向量（需要已经准备好的本机资料）
bash scripts/knowledge/index-books.sh

# DAG 评测帮助，不发出模型请求
python3 scripts/workflow/evaluate-dag.py --help

# 已有派发结果汇总的参数说明
python3 scripts/commerce/report-dispatch-evaluation.py --help
```

```powershell
# Windows，本机存储状态
.\scripts\storage\storage-cli.ps1 status

# 配置本地重排器，点调用保留当前窗口的环境变量
. .\scripts\knowledge\setup-reranker.ps1
```

历史评测日志和源码指纹中的旧脚本路径保持原样；当前脚本互相调用、仓库根目录定位和当前文档命令已更新。
