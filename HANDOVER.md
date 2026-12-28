# SkinCare Agent 交接文档

> 最新行为修复：历史保留的 R05/R08/R11/R12/W02/W03 现已通过，独立诊断21/21、定向37/37；默认回归282项（269通过、13条件跳过、0失败）。紧急检查移到业务分流之前，补齐路由表达；W03画像合并原已存在，本轮补强断言和文案。诊断使用本机固定模型协议，未发真实供应商请求。见 [修复报告](docs/evaluation/behavior-fix/report.md)。目录整理与本轮修复随本次提交纳入 `feature/context-management`；实际提交和推送状态以 Git 本地记录及远端分支为准。

> 目录整理：散落文档和脚本已按现有功能模块归类，入口见 [模块总览](docs/README.md) 与 [脚本导航](scripts/README.md)。49 个旧路径的迁移表见 [文件映射](docs/project/file-moves.json)。目录整理阶段保留了源码包、运行资源和历史评测原始内容。随后按用户要求修复历史行为诊断缺陷，详见 [修复与回归](docs/evaluation/behavior-fix/report.md)；仍未实施完整主任务 Agent Loop。

> 本次提交整理：上下文与偏好治理实现、分层验证、12/24轮真实对照、内容复核及STAR面试讲稿纳入 `feature/context-management`。下文“未提交/未推送”均为阶段快照，当前发布状态以Git提交和远端分支为准。完整用户任务的Agent Loop与用户体验指标改造仍属后续规划，现有实现包含局部工具循环，未替换主流程架构。

> 最新内容审阅补充：逐条检查24轮评测132份最终答复与2份摘要，见 [内容复核](docs/context-management/evaluation/live-24turn-v1/content-review.md)。多输入主要是旧窗口丢弃历史而当前保留、独立摘要6956输入Token及答案回填；共同前12轮相对完整历史输入确有9.34%减少。质量有局部场景保留收益，但普通回答相近，C工具第4轮对已知Parfum的说法矛盾（压缩前），两份摘要10/12摘录仅7/8个唯一来源正文组合；第二份摘要漏掉B含Parfum关联，摘要后即时视图已无该词。五字段核对不足以证明全部商品风险事实保留。原始日志、生产实现及提示词均未改动，未新增收费调用。

> 最新长对话补测：独立24轮三组真实对照已结束。当前两场景均完成24轮且核对通过；原20消息窗口完成24轮但两次无法确认原始身体护理条件；完整历史知识24轮，工具组第13轮因应用保守输入估计30226>29696停止（不是模型原生上下文上限）。实际132轮有最终回答，166次供应商请求；当前工具组在16、24轮成功摘要，后12轮总读取69.00%，主回答75.72%，两次摘要1.84%，摘要耗时合计5.253秒。共同完成的前12轮工具对照中，当前比完整历史输入少9.34%，耗时多4.64%；未证明普遍提速/降本。见 [24轮实测](docs/context-management/evaluation/live-24turn-v1/report.md) 和 [真实问答](docs/context-management/evaluation/live-24turn-v1/dialogues.md)。未改生产实现/阈值，旧12轮数据保留。

> 性能评测最新补充：已完成独立的12轮真实对话对照（两条新轨迹×三组，共72轮，91次真实供应商请求，19次工具往返，摘要0次）。三组均完成12轮；旧20条消息窗口两次遗漏初始“身体护理”条件，完整历史和当前方案保留。工具场景当前方案相对完整历史输入少9.67%，耗时多4.52%，缓存读取79.83% vs 88.48%，不能宣称整体提速或降本。当前方案两场景合计缓存读取率80.38%；不可与下方旧数据集49.81%直接同比。新实验只新增测试/脚本/报告，没有修改生产代码；转发已停止。见 [12轮实测报告](docs/context-management/evaluation/live-12turn-v1/report.md) 与 [真实问答原文](docs/context-management/evaluation/live-12turn-v1/dialogues.md)。

> 当前最新：已完成 L0～L3 分层接入、持久证据与作用域补读、L2 三段/N+1/CAS/恢复、L3 有界来源及最多一次结构修复。回归汇总275项（264通过、11条件跳过），120组本地回放完成；真实工具8/8、自然语言6/6（末段恢复补测）。全部真实尝试37次，已报告输入62189、输出4169，读缓存比例49.81%仅为观测值，不是降本结论；真实显式断点未配置，九项语义仍有限制。逐项结果见 [实施报告](docs/context-management/evaluation/layered-implementation/report.md) 与 [30项清单](docs/context-management/evaluation/layered-implementation/progress.md)。临时服务已停止，未提交/推送。下方旧批次保留为历史，不再描述当前触发逻辑。

> 最新审查：当前仍缺原文件要求的统一L2→L3预算递进调度与持久L2状态，不能把旧测试通过当作四级完整验收。本轮仅完成差距审计和增量测试方案，未运行新测试、未调用模型或修改业务代码。方案见 `docs/context-management/layered-test-plan.md`（11项复用证据、30项计划场景及原文四组离线回放）。以下实现和数据为历史阶段记录，尚未纠正该总调度缺口。

> 历史批次（已被分层实现替代）：九项定义已完善，摘要要求作为末尾USER指令追加，保留原主请求system/tools/消息并禁止工具执行。64轮实测4/4摘要入库，但摘要缓存读取仍全为0，总输入增加，不能宣称降本。已加入连续两次已知零命中后15分钟暂停前缀复用。完整回归241项：232通过、9跳过。详细结果见 `docs/context-management/evaluation/summary-tail-prefix/report.md`，下面旧结果保留为历史。未提交/推送。

> 后续修复验证：摘要客户端现已按配置关闭DeepSeek Flash思考，64次业务请求实测中7次摘要reasoning为0、4个会话最终均成功写入SQL；3次非原文摘录被拒绝。完整默认回归230项：221通过、9跳过。报告见 `docs/context-management/evaluation/summary-thinking-java-round1/report.md`。以下“摘要16次全部失败”是修复前第一轮历史结果；当前仍未解决连续失败退避及批次优化，未提交/推送。

> 最新本地评测：上下文Prompt Cache第一轮已完成，结果见 `docs/context-management/evaluation/cache-round1/report.md`。C组命中率52.00%，但摘要16次均因输出被reasoning耗尽而失败，尚未证实降本；当前不要宣称摘要压缩已在真实模型验证成功。测量服务已停止，未提交/推送。

> 后续本地更新：上下文阶段一至四已在独立工作目录 `/workspace/SkinCare-Agent-context`、分支 `feature/context-management` 实施，尚未提交／推送。当前入口、配置、测试及限制见 `docs/context-management/phase34.md` 和同目录handover.md。下文存储迁移记录仍作为历史基线，不代表这些后续功能已在GitHub main发布。

> 提交与推送状态更新：工作区源码、测试、报告和交接文档已在 `cf0abb3` 提交，并已推送 GitHub `origin/main`。本条状态更新随之后的文档提交一起推送。下文“未提交/未推送”均为编写交接时的历史状态，已由此说明取代。新会话请先 `git fetch origin`，核对并读取远端最新 `main`，不要依据旧工作区快照继续开发。

> 写给没有任何会话上下文的新会话。更新于本轮存储迁移完成后；写入时分支 `work`，HEAD `f860243`。先核对真实工作区，不根据聊天描述推定代码已提交或服务仍在运行。

## 1. 用户、项目与当前任务

用户有 Java 基础，项目用于学习和实习简历，需要中文解释、可运行代码和真实验证。仓库为 `fluttershy-hy/SkinCare-Agent-hy`，当前路径 `/workspace/SkinCare-Agent-hy`。

项目是综合护肤助手：账号认证、已确认画像、聊天与渐进排查、知识 RAG、成分解读、照片辅助护理、产品推荐，以及真实产品资料配模拟报价的按需多 Agent 协作。不是单纯商品评分器。沿用 Java 17、Spring Boot、LangChain4j，不重建项目，不迁移 Python 运行框架。

**最新获授权且已经实施的开发任务：** 将业务数据从 H2 迁移到 MySQL，将线上知识片段与向量检索切换到 Qdrant 服务。用户随后要求结束会话前写本交接文档；本轮不新增业务功能。

原计划提到 Qdrant 嵌入模式，但 Java 项目采用 Docker 服务模式更适合，已实施 MySQL + Qdrant Docker 服务；没有引入 Python。

## 2. 首先注意：工作区有大量未提交代码

执行 `git status --short` 会看到大量修改与未跟踪目录。这些不全是存储迁移新增，还包括更早已完成的推荐、多 Agent、派发评估、前端和面试文档。

- **本轮未 commit、未 push。不要告诉用户已经上 GitHub。**
- 不要 `git reset --hard`、`git clean -fd`、覆盖已有文件，或丢弃看起来不属于本轮的改动。
- 需要提交时先逐项检查，区分敏感配置、数据文件和源码；不能只提交存储文件而遗漏其依赖的未跟踪商品模块。
- `.env`、书籍、原数据库、向量档案、Docker 数据卷不随 Git 推送。
- 云端完成迁移，不等于用户 Windows 本机已迁移。用户本机路径历史为 `D:\SkinCare-Agent\SkinCare-Agent-hy`。

## 3. 已完成的存储架构

### 默认配置

- MySQL `8.4.8`：账号、画像、过敏原、会话回复、排查与推荐状态、图片原件、产品、成分、模拟商业规则。
- Qdrant `1.15.4`：向量 + chunk 正文 + 来源 + 章节/页码等 payload。
- 新增 MySQL 知识元数据表：`knowledge_document`、`knowledge_index_job`、`knowledge_index_state`。
- `book_page_index` 从旧 H2 保留到 MySQL，作为旧逐页向量档案及索引重建输入；默认在线语义检索不扫描该表。
- H2 依赖保留用于只读迁移、隔离测试和显式回退，不是默认业务数据库。
- 默认配置为 `application.properties` 的 MySQL + Qdrant；`application-h2.properties` 是显式回退入口。

### 数据已经真实迁移

原 H2 文件 `data/skincare.mv.db` 约 272 MiB，只读打开、备份并校验 SHA-256；迁移前后原件未改变。

| 原有表 | 已迁移记录数 |
|---|---:|
| app_account | 3 |
| user_profile | 6 |
| user_allergen | 3 |
| user_product_ingredients | 0 |
| conversation_turn | 15 |
| conversation_photo | 0 |
| consultation_state | 3 |
| book_page_index | 3720 |
| catalog_product | 2110 |
| catalog_ingredient | 44874 |
| catalog_import | 2 |
| demo_warehouse | 3 |
| demo_offer | 4978 |
| demo_shipping_rule | 15 |
| demo_tax_rule | 5 |

重复执行全量迁移：各表新增均为 0、相同记录跳过。冲突记录拒绝覆盖，当前表事务回滚；不是清空后重灌。

### Qdrant 已真实导入

- 源索引页面：3720。
- 书籍 chunks：31138。
- 整理条目 chunks：41。
- 总计：**31179**。
- 当前 collection：`skincare_knowledge_d3bd3650486878d3d027`。
- alias：`skincare_knowledge`。
- 复用 BGE-small-zh-v1.5 512 维旧向量与原切分；整理条目用同模型本地计算，不调用付费模型。
- 重复构建返回 `UNCHANGED`，数量与版本一致。
- **覆盖口径仅为现有逐页索引的全部 parts，不是重新核对所有上传原书每一页。不能声称本轮重新完成全部原书 OCR。**

## 4. 改动与代码入口

### 基础设施、数据库、工具

- `compose.yaml`：MySQL/Qdrant 固定版本、命名卷、本机端口绑定。
- `pom.xml`：加入 Boot 管理的 MySQL Connector/J；本次实际解析版本 9.7.0。
- `.env.example`：新增 DB/Qdrant 环境配置，不能覆盖用户已有 `.env` 密钥。
- `src/main/resources/application.properties`：默认 MySQL/Qdrant。
- `src/main/resources/application-h2.properties`：旧存储回退。
- `src/main/resources/db/mysql/schema.sql`：MySQL DDL。
- `src/main/resources/db/h2/schema.sql` 与保留的 `schema.sql`：H2 DDL。
- `src/main/java/com/skincarecopilot/storage/SqlUpsert.java`：MySQL/H2 方言适配。
- 同包 `DatabaseSettings.java`：离线 CLI 与应用使用同名配置，读取环境或 `.env`。
- 同包 `BusinessDataMigrator.java`：15 表迁移、相同跳过、冲突拒绝、逐表事务。
- 同包 `StorageMigrationCli.java`：备份、只读 H2、哈希、迁移报告。
- `scripts/storage/storage-cli.sh`、`scripts/storage/storage-cli.ps1`：编译并运行迁移/索引/状态 CLI。

已替换 ProfileService、ProductIngredientStore、ConversationStore、BookVectorIndex、CatalogImporter 中 H2 特有 MERGE。CatalogStore 拼接改为 `CONCAT`，避免 MySQL 把 `||` 当逻辑运算。

### 知识检索

目录 `src/main/java/com/skincarecopilot/knowledge/`：

- `QdrantClient.java`：JDK HTTP 客户端；建集合、512维校验、128条批量 upsert、exact count、alias、query、scroll。
- `KnowledgeIndexRepository.java`：MySQL 元数据、发布状态与命名锁。
- `KnowledgeIndexPublisher.java`：内容版本化、幂等发布、失败保留旧版。
- `KnowledgeIndexCli.java`：离线构建、核对旧 parts 全量读取、导入、状态。
- `QdrantKnowledgeIndex.java`：读侧固定版本、payload 缓存、分组查询、就绪状态。
- `KnowledgeService.java`：默认改为远端语义检索，保留 BM25、RRF、重排与引用。
- `KnowledgeController.java`：新增认证后的 `GET /api/knowledge/index/status`；不可用错误对外返回503。

### 发布一致性，不要误解

发布：校验 → 新版本 collection → 分批写 → 核对数量 → 文档元数据 → Qdrant alias → MySQL 提交当前版本。

MySQL 与 Qdrant **没有分布式事务**。线上以 MySQL 已提交的 collection 指针为准，不直接追随 alias。即使 alias 已切换而 SQL 提交失败，读侧仍读旧 collection；重跑可恢复。单次检索固定一个版本，旧集合暂保留。MySQL 命名锁阻止多进程同时发布。

chunk ID 转稳定 UUID；同内容版本重复不新增，内容更改发布新集合。不是原地删除再写导致空窗。

## 5. 已执行的验证及证据

全部结果是本轮真实运行，不沿用参考项目指标。

1. `mvn test`：186项，**179通过、7跳过、0失败**，55个测试类。
2. 随后新增“远端数量不匹配不能 ready”校验，定向重跑 `mvn -Dtest=KnowledgeIndexPublisherTest test`：4项全通过。与上面部分重复，不相加宣称总通过数。
3. `SKINCARE_STORAGE_INTEGRATION=true mvn -Dtest=StorageLiveIntegrationTest,StorageHttpIntegrationTest test`：真实 MySQL/Qdrant 2项全部通过。
4. `mvn -DskipTests package`：成功。
5. 默认配置运行 `target/skincare-copilot-0.1.0-SNAPSHOT.jar`：连接 MySQL 成功，首页与 CSRF 接口 HTTP200。验证后已停止该测试应用，不能假设服务还在。
6. 原 H2 全量迁移与重复迁移都成功；原件不变、重复新增0。
7. 全文索引重复发布 UNCHANGED。
8. `git diff --check` 通过。

真实集成涵盖：迁移幂等/冲突、画像别名、图片二进制原样读回、向量 payload 来源、版本更新、发布锁、HTTP 注册与 CSRF、知识检索、三轮推荐状态。

HTTP 回放：`找保湿面霜，收货华东` → `到手预算150元以内` → `配送地区改到偏远`。需求版本1→2→3，后两轮复用资料，模型调用0；保存3条最终回复、1份会话状态；确认过敏原没有被自动改动。该回放只证明新存储与确定性工具链路，不能证明真实模型质量或多Agent更优。

证据目录 `docs/evaluation/storage/`：

- `README.md`：环境、命令与结论。
- `default-tests.json`、`status-tests.json`。
- `migration-first.json`、`migration-repeat.json`：逐表数量与源哈希。
- `qdrant-import.json`：源页/chunk数量、版本和UNCHANGED结果。
- `live-roundtrip.json`、`http-roundtrip.json`：真实服务断言和回放。
- `packaged-startup.json`：可执行jar启动验证。

原始日志在 `/workspace/attachments/storage-*.log`；本地迁移/备份在忽略的 `data/migration/`、`data/backups/`。不要把原始数据库或含个人数据的日志提交Git。

## 6. 当前卡在哪里，哪些没有完成

**当前开发没有未解决的硬性阻塞。** 云端迁移、导入、回归已结束。后续交付还有：

1. 本轮及先前的工作区改动均未提交推送。等用户明确要求提交时，先审查完整依赖和敏感文件，再提交；不要声称用户 pull 就能拿到当前成果。
2. 用户 Windows 本机尚需 Docker、DB/Qdrant配置与本地数据迁移。默认端口3306/6333需可用。
3. 没有做迁移后高并发/延迟对比、真实模型质量对照、跨存储备份恢复演练。
4. BM25 仍在应用内，冷加载会读取当前版本全部 payload；不能把接入 Qdrant 描述为全部检索已外部化。并发会话锁仍沿用原 JVM 机制，没有本轮改成分布式会话锁。
5. 旧 Word/PDF 面试手册中的 H2/本地向量章节过时，`docs/interview/README.md` 已加说明，但尚未重生成 Word/PDF。
6. 原书页数、扫描质量、缺页等仍需单独核对，本轮只保证既有索引 parts 没被迁移漏掉。

## 7. 下一步建议顺序

1. 新会话先读本文件、`docs/storage/storage-migration.md`、实际git diff；按需读AGENTS规范。
2. 检查服务状态，避免盲目重跑长流程或重新导入全部数据。
3. 用户要提交时，做源码/配置/报告审查，确认不会推送 `.env`、密钥、数据库、整本书或Docker卷。保留先前未提交功能。
4. 帮用户按说明在本机迁移；本地H2及书籍档案不能从代码仓库自动获得。
5. 如用户要求继续优化，先建立迁移后的相同任务集基线，再做性能/并发测试；优先测冷加载、知识检索延迟与会话一致性。
6. 更新面试手册数据库章节，明确 MySQL 处理业务事务，Qdrant 处理向量相似检索，二者职责不同。

## 8. 启动、迁移与测试命令

用户 PowerShell，项目根目录：

```powershell
docker compose up -d
powershell -ExecutionPolicy Bypass -File scripts/storage/storage-cli.ps1 migrate
powershell -ExecutionPolicy Bypass -File scripts/storage/storage-cli.ps1 index
powershell -ExecutionPolicy Bypass -File scripts/storage/storage-cli.ps1 status
mvn spring-boot:run
```

先将 `.env.example` 的 DB/Qdrant 相关段合并到原 `.env`，**不要覆盖原文件**。Compose 与 Java 都读取同名参数。默认开发配置仅用于本机，正式部署要换密码与访问配置。已有MySQL卷的密码不能通过改 `.env` 自动改变。

Linux：`bash scripts/storage/storage-cli.sh migrate data/skincare.mv.db`、`bash scripts/storage/storage-cli.sh index`、`bash scripts/storage/storage-cli.sh status`。

云端工具：Maven `/workspace/.tools/bin/mvn`，Java `/workspace/.tools/jdk-21/bin/java`，实际JDK21.0.9，项目目标Java17。`target/storage-classpath.txt` 是当前机器classpath，不能照搬到Windows。

当前环境此前 Docker 实测成功的方式：

```bash
env -u DOCKER_HOST -u DOCKER_CONTEXT -u DOCKER_TLS -u DOCKER_TLS_VERIFY -u DOCKER_CERT_PATH docker --host=unix:///var/run/docker.sock compose ps
```

仅在环境的Docker配置确实需要时使用，不清掉Docker认证配置，不擅自启动另一套daemon。服务是否仍运行要重查。两个命名卷为 `skincare-storage_mysql-data` 和 `skincare-storage_qdrant-data`。

## 9. 踩过的坑：绝对不要再踩

1. **Qdrant API key 空字符串陷阱。** 直接设置 `QDRANT__SERVICE__API_KEY=""` 也可能启用认证并返回401。Compose 已改为仅非空时导出该配置，不要改回无条件空值。
2. **不能给 MySQL 直接发 H2 MERGE。** 使用 `SqlUpsert`；MySQL 字符串拼接用 CONCAT。DDL保留两种方言；照片要LONGBLOB、长文本LONGTEXT，索引长度要符合utf8mb4限制。
3. **不能边运行旧H2边复制迁移。** 先停止应用，只读打开已有文件，备份并核对哈希。不要删除原库，不允许冲突覆盖，不使用会悄悄创建空库的源URL。
4. **不要重复OCR/Embedding已有全量书籍。** 本轮已有512维向量，直接复用；数量核对失败必须定位，不静默跳过后宣称“全部导入”。
5. **不把MySQL+Qdrant说成一个原子事务。** SQL指针是线上读侧权威，alias与SQL间窗口已显式处理；不擅自改为在线直接读alias。
6. **测试报告会残留历史失败。** `target/surefire-reports` 有旧 `AgentBehaviorEvaluation` 报告，本次默认 `mvn test` 不执行该命名类。统计要限定本次运行，不把旧xml混进来，也不能删掉/掩盖旧报告假装从未失败。以已存本轮报告为准。
7. **测试配置会覆盖主配置。** `src/test/resources/application.properties` 默认是隔离H2/local。真实MySQL/Qdrant测试必须显式配置，不能见测试通过就说生产后端验证过。现有真实服务测试已明确覆盖。
8. **正确jar名称**是 `skincare-copilot-0.1.0-SNAPSHOT.jar`，不是 `0.0.1-SNAPSHOT`。先查实际产物。
9. **不能同时跑多个Maven写同一target。** 等一个编译/测试结束后再开始下一次；CLI独立读取已有class不等于并行Maven。
10. **不要 `docker compose down -v`。** 会删除新数据库和向量卷。数据卷不是Git备份，迁移原库也不会自动反向同步新记录。
11. **Windows不能直接输入 KEY=value 当命令。** 持久配置用项目 `.env`；临时PowerShell用 `$env:NAME='value'`。曾有用户贴出真实key，不要重新引用，也不要写入交接/源码/日志。
12. **网络失败先检查配置与权限。** 用户非常反感没有告知缺什么配置就反复重试。环境曾短暂 unavailable，随后普通工具能访问；先核实当前工具状态，不沿用旧故障结论。
13. **不能为了迁移破坏已有追问。** 跨轮继续用原 `SkinConsultation` 与已保存状态；模型决定是否追问、Java校验，最多一次纠错。不要新增平行事实来源、固定问卷、观察记录结尾或重复追问已知部位。
14. **不要把模拟商业数据包装成真报价。** 产品事实与商家/库存/运费/税费模拟字段仍分离；真实模型对比没做就直说，不能挪用参考项目数据。

## 10. 用户沟通偏好与业务边界

- 用户希望直接执行已授权工作，不反复问是否继续；需要配置提前一次讲清。
- 完成后说清改了什么、实际测试、未提交/未验证内容；不要只交方案。
- 解释用中文，面向有Java基础但Agent初学者，举具体调用链。
- 回答先提供有用分析和建议，必要的限制放最后。不要到处堆“不能证明/无法判断”。但不编造资料、功效、价格、测试数据或工具成功。
- 已确认过敏原必须由Java规则处理，模型推断不能自动写长期画像。图片只作辅助观察与护理信息，不提供确定诊断或药物剂量。
- 不固定邀请“继续排查/观察记录”；保留渐进追问及会话状态；来源放回答下方，避免反复“某作者说”的机械正文。
- 当前没有新的业务开发授权：最新请求只是写这份交接。写完即可交付，不自动推送或扩展项目。
