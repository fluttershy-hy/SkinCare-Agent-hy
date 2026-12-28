# 项目模块导航

项目沿用单个 Maven / Spring Boot 应用，按现有功能包组织。模块是代码职责划分，不代表各自独立部署或独立 Maven 子项目。

## 按功能查找

| 模块 | 职责 | 文档入口 | 源码 | 测试 |
| --- | --- | --- | --- | --- |
| `auth` | 账号与权限 | [说明](auth/README.md) | [Java](../src/main/java/com/skincarecopilot/auth/) | [测试](../src/test/java/com/skincarecopilot/auth/) |
| `profile` | 已确认画像 | [说明](profile/README.md) | [Java](../src/main/java/com/skincarecopilot/profile/) | [测试](../src/test/java/com/skincarecopilot/profile/) |
| `preference` | 普通偏好 | [说明](preference/README.md) | [Java](../src/main/java/com/skincarecopilot/preference/) | [测试](../src/test/java/com/skincarecopilot/preference/) |
| `chat` | 会话与咨询 | [说明](chat/README.md) | [Java](../src/main/java/com/skincarecopilot/chat/) | [测试](../src/test/java/com/skincarecopilot/chat/) |
| `acne` | 照片辅助护理 | [说明](acne/README.md) | [Java](../src/main/java/com/skincarecopilot/acne/) | [测试](../src/test/java/com/skincarecopilot/acne/) |
| `meal` | 结构化饮食建议 | [说明](meal/README.md) | [Java](../src/main/java/com/skincarecopilot/meal/) | [测试](../src/test/java/com/skincarecopilot/meal/) |
| `product` | 产品资料 | [说明](product/README.md) | [Java](../src/main/java/com/skincarecopilot/product/) | [测试](../src/test/java/com/skincarecopilot/product/) |
| `ingredient` | 成分与适用性分析 | [说明](ingredient/README.md) | [Java](../src/main/java/com/skincarecopilot/ingredient/) | [测试](../src/test/java/com/skincarecopilot/ingredient/) |
| `recommendation` | 候选推荐 | [说明](recommendation/README.md) | [Java](../src/main/java/com/skincarecopilot/recommendation/) | [测试](../src/test/java/com/skincarecopilot/recommendation/) |
| `commerce` | 目录与商业协作 | [说明](commerce/README.md) | [Java](../src/main/java/com/skincarecopilot/commerce/) | [测试](../src/test/java/com/skincarecopilot/commerce/) |
| `knowledge` | 知识检索 | [说明](knowledge/README.md) | [Java](../src/main/java/com/skincarecopilot/knowledge/) | [测试](../src/test/java/com/skincarecopilot/knowledge/) |
| `context` | 上下文管理 | [说明](context-management/README.md) | [Java](../src/main/java/com/skincarecopilot/context/) | [测试](../src/test/java/com/skincarecopilot/context/) |
| `workflow` | 执行编排 | [说明](workflow/README.md) | [Java](../src/main/java/com/skincarecopilot/workflow/) | [测试](../src/test/java/com/skincarecopilot/workflow/) |
| `storage` | 存储与迁移 | [说明](storage/README.md) | [Java](../src/main/java/com/skincarecopilot/storage/) | [测试](../src/test/java/com/skincarecopilot/storage/) |

## 其他入口

- [项目运行说明](../README.md) 与 [当前交接记录](../HANDOVER.md)。
- [源码与运行资源布局](../src/README.md)。
- [按模块分类的脚本](../scripts/README.md)。
- [跨模块行为与历史评测](evaluation/README.md)。
- [面试材料](interview/README.md)。
- [项目历史交付](project/README.md)。
- [本次文件迁移映射](project/file-moves.json)。

## 目录约定

- `src/main/java/com/skincarecopilot/<模块>` 放后端实现；`src/test/java/com/skincarecopilot/<模块>` 放对应测试，`evaluation` 包放跨模块评测辅助入口。
- `docs/<模块>` 放模块说明；`scripts/<模块>` 放运维、导入、评测与汇总脚本。上下文模块的文档和脚本目录统一使用 `context-management`。
- `docs/evaluation/<模块>` 和 `docs/context-management/evaluation` 保留已归档实验的原位置、日志和源码指纹。历史记录中的旧脚本路径可用迁移映射查询。
- `src/main/resources` 沿用 Spring Boot 的运行时资源约定；配置、数据库脚本、知识资料、提示词和前端静态资源分别存放。
- `target/` 是 Maven 生成物，`data/` 是本机数据；不作为源码或文档整理，也不提交数据库、密钥和原书文件。

目录整理之后，已另外完成历史行为诊断缺陷的修复与回归，见 [行为缺陷修复报告](evaluation/behavior-fix/report.md)。完整的用户任务 Agent Loop 仍属后续规划。
