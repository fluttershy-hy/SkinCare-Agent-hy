# 源码与资源导航

后端已有按功能划分的 Java 包，包名与测试目录保持一一对应。完整职责见 [模块总览](../docs/README.md)。

```text
src/
├── main/
│   ├── java/com/skincarecopilot/
│   │   ├── auth/             # 账号、身份与权限
│   │   ├── profile/          # 已确认画像
│   │   ├── preference/       # 普通偏好
│   │   ├── chat/             # 会话与渐进咨询、流程组装
│   │   ├── acne/             # 照片辅助分析
│   │   ├── meal/             # 结构化饮食建议
│   │   ├── product/          # 产品来源与成分表
│   │   ├── ingredient/       # 成分分析与证据校验
│   │   ├── recommendation/   # 候选推荐
│   │   ├── commerce/         # 目录、模拟报价与专家派发
│   │   ├── knowledge/        # 知识导入、RAG 与向量索引
│   │   ├── context/          # L0～L3 上下文治理
│   │   ├── workflow/         # 通用 DAG 与调用指标
│   │   └── storage/          # 数据库与迁移工具
│   └── resources/
│       ├── application*.properties  # 应用与存储配置
│       ├── db/                      # MySQL / H2 建表脚本
│       ├── knowledge/               # 打包知识条目
│       ├── prompts/                 # 摘要等提示词
│       └── static/                  # 页面、CSS、JS 与图片
└── test/java/com/skincarecopilot/
    ├── <同名功能包>/
    └── evaluation/                  # 跨模块评测辅助入口
```

应用启动类和代理初始化位于 Java 根包。`resources/schema.sql` 和 `demo-commerce.json` 保留框架及现有加载路径，分别是兼容建表入口和模拟商业数据。跨模块 HTTP 测试按主要入口归属，例如聊天入口的推荐/商业集成测试仍在 `chat` 包。

从仓库根目录执行 `mvn test` 或 `mvn spring-boot:run`。默认回归不包含需要显式指定的 `AgentBehaviorEvaluation` 诊断集；历史失败及当前修复见 [行为缺陷修复报告](../docs/evaluation/behavior-fix/report.md)。
