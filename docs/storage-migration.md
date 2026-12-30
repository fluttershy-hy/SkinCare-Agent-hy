# MySQL + Qdrant 存储迁移

默认运行已切换为 MySQL 8.4.8 和 Qdrant 1.15.4 服务。Java、Spring Boot、LangChain4j、模型和 DAG 不变。

| 数据 | 当前存放位置 |
|---|---|
| 账号、确认画像、会话回复、排查/推荐状态、上传照片原件、产品资料及报价规则 | MySQL，沿用现有业务表 |
| 在线检索片段、来源、章节/页码、向量、索引版本 | Qdrant point + payload |
| 文档清单、索引任务、当前已发布版本 | MySQL knowledge_document / knowledge_index_job / knowledge_index_state |
| 旧书籍逐页向量 | MySQL book_page_index，作为迁移和重新构建的输入档案；默认在线语义检索不扫描它 |

Java 第一版使用 Qdrant HTTP API，不引入独立 Python 进程。Qdrant 的本地嵌入模式主要面向 Python 客户端；本项目采用 Docker 服务模式，Java 连接同一服务。

## 本机启动与迁移（PowerShell）

需要 Docker Desktop（启动 Linux 容器）、Java 17+、Maven。以下操作在项目根目录执行。首次拉镜像需要联网；迁移和索引不调用付费模型。

1. 停止旧 Spring Boot，保留 `data/`。在原 `.env` 末尾增加 `.env.example` 中数据库和 Qdrant 设置。不要用模板覆盖原密钥。Compose 与 Java 读取同一份配置。
2. 启动服务：

```powershell
docker compose up -d
docker compose ps
```

3. 迁移已有 H2，然后构建全文索引：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/storage-cli.ps1 migrate
powershell -ExecutionPolicy Bypass -File scripts/storage-cli.ps1 index
powershell -ExecutionPolicy Bypass -File scripts/storage-cli.ps1 status
mvn spring-boot:run
```

Linux 对应 `bash scripts/storage-cli.sh migrate data/skincare.mv.db`、`bash scripts/storage-cli.sh index` 和 `status`。

**新电脑必须有自己的数据文件。** Git 不包含书籍原件、全文向量、H2 数据库或 Docker 数据卷；只拉代码不会自动获得云端的书籍和用户数据。需要复制原有 `data/` 再迁移。空库也可以启动，但要导入自己的资料、构建索引后才能使用知识检索。

默认开发账号 `skincare / local_skincare_change_me`，服务端口仅绑定本机。修改密码应在首次建卷前配置；已有卷不能通过改 `.env` 自动改数据库用户密码。`SKINCARE_MYSQL_PORT`、`SKINCARE_QDRANT_PORT` 改端口后，必须同步调整 Java 的 URL。部署到其他机器时配置独立密码、TLS、备份与访问控制。

## 迁移如何保留数据

`StorageMigrationCli` 只读打开现有 H2（禁止不存在时新建），备份到 `data/backups/`，核验 SHA-256。按外键顺序迁移 15 张表，逐表事务：主键相同且内容相同则跳过；内容冲突就终止当前表，不覆盖目标。成功报告写入 `data/migration/`，再次运行可续传并保持幂等。源 H2 原件不修改，不自动删除。

照片使用 MySQL LONGBLOB，长文本 LONGTEXT；保留会话 JSON、原主键与引用。`SqlUpsert` 统一 MySQL/H2 方言，旧的 `MERGE INTO` 不直接发送给 MySQL。

## 索引发布与查询

`KnowledgeIndexCli` 复用既有 BGE-small-zh-v1.5 512 维向量和原切分；对整理条目补做同模型向量。核对旧索引所有 parts 与实际读取数量，不静默略过无法读取片段。

离线发布顺序：校验 → 按内容生成版本 → 新 collection 分批 upsert → 精确计数核验 → 更新文档元数据 → 切换 Qdrant alias → MySQL 提交当前版本。相同内容重复执行不新增索引；每个 chunk 的稳定 ID 保证重试不重复，内容更新进入新版本，删除的片段不出现在新版本。旧 collection 保留。

发布使用 MySQL 命名锁，避免并发发布。两个数据库之间没有分布式事务：线上查询以 MySQL 已提交的 collection 指针为准，不直接追随 alias；如果 alias 切换后 MySQL 提交失败，仍读取旧版本，下次发布恢复。一次查询固定一个不可变版本，避免混用两版片段。

`KnowledgeService` → `QdrantKnowledgeIndex` → Qdrant 分组语义检索；保留 BM25、RRF、原有重排与引用机制。BM25 目前仍在应用内，需要读取当前版本 payload 缓存，尚未迁移成外部全文搜索服务。Qdrant 不可用会报告不可用，不伪装成无依据结果或自动切回过期本地索引。

认证后 `GET /api/knowledge/index/status` 可查看版本、数量与就绪状态。

## 验证与回退

```powershell
mvn test
$env:SKINCARE_STORAGE_INTEGRATION='true'
mvn '-Dtest=StorageLiveIntegrationTest,StorageHttpIntegrationTest' test
Remove-Item Env:SKINCARE_STORAGE_INTEGRATION
```

默认测试使用隔离 H2 + 模拟 Qdrant；显式集成测试使用真实 MySQL/Qdrant，创建并清理独立测试用户，保留独立测试索引以便核查。不调用付费模型。真实执行结果见同目录 `evaluation/storage/`。

临时验证旧版可设置 `SPRING_PROFILES_ACTIVE=h2`；使用旧 `data/skincare.mv.db`，向量后端为 local。这是显式回退入口，不会将迁移后新增的 MySQL 记录反向同步到 H2；回退前先备份并停止应用。

Docker 命名卷在 `docker compose down` 后保留，**不要使用 `down -v` 清库**。MySQL 可通过 `mysqldump --single-transaction` 导出（同时备份照片），Qdrant 使用 collection snapshot API；恢复需连同 MySQL 索引指针一起核对。当前项目没有自动跨存储备份调度，不把服务已启动称为已完成线上运维。


## Windows 常见启动问题

### MySQL 无法绑定 3306

如果 Docker 提示 `ports are not available` / `forbidden by its access permissions`，说明主机端口不能使用，可能是已有服务占用或 Windows 保留端口；不代表数据卷损坏。

在原 `.env` 中修改已有项（不要留下重复配置），保留其他密钥：

```properties
SKINCARE_MYSQL_PORT=13306
SKINCARE_DB_URL=jdbc:mysql://localhost:13306/skincare?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC&allowPublicKeyRetrieval=true&sslMode=DISABLED
```

13306是替代端口示例，若仍无法绑定，需要再检查占用/保留范围。容器内MySQL仍用3306。随后执行 `docker compose up -d`、`docker compose ps`；MySQL为healthy后再迁移，不用删除数据卷。外部环境变量若设置过同名项，需同步更新或移除，以免覆盖文件设置。

### storage-cli.ps1 字符串缺少终止符

Windows PowerShell 5.1可能将无BOM UTF-8中文按本地编码读取，进而产生乱码及连带解析错误。迁移脚本现已采用纯ASCII字符串，兼容该读取方式。先拉取修复，不要只修改终端显示编码；该错误发生在Java迁移之前，不能据此判断数据库已迁移。当前云端未提供Windows PowerShell运行环境，脚本修复已做ASCII及差异检查，Windows实际执行需在本机确认。
