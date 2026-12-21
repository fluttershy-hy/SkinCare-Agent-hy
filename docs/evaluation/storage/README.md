# 存储迁移实测（2026-12-18）

环境：本云工作区 Linux，JDK 21.0.9（项目目标 Java17），Spring Boot3.5.16，Boot 管理 MySQL Connector/J9.7.0，MySQL8.4.8、Qdrant1.15.4 Docker 服务。没有调用付费模型。

## 数据迁移

- 原 H2 只读、备份哈希一致，迁移后原件 SHA-256 未改变。
- 15 张旧表共保留账号3、画像6、过敏原3、对话15、排查状态3、书籍页3720、真实产品2110、成分44874、导入任务2、仓库3、模拟报价4978、运费规则15、税费规则5；另外两表原先为空。
- 第一次逐表报告：`migration-first.json`。
- 再次执行的新增记录全部为0：`migration-repeat.json`。同主键不同内容冲突拒绝行为另有测试，不覆盖目标。
- Qdrant：3720个源页面的31138个书籍片段，以及41个整理片段，总计31179。该覆盖只针对工作区已有的逐页索引，不表示重新OCR验证了每本原书的所有页面。
- 重复发布返回UNCHANGED，版本和数量一致：`qdrant-import.json`。

## 实际验证命令

```bash
mvn test
mvn -Dtest=KnowledgeIndexPublisherTest test
SKINCARE_STORAGE_INTEGRATION=true mvn -Dtest=StorageLiveIntegrationTest,StorageHttpIntegrationTest test
java -cp '<编译class及Maven依赖>' com.skincarecopilot.storage.StorageMigrationCli data/skincare.mv.db
java -cp '<编译class及Maven依赖>' com.skincarecopilot.knowledge.KnowledgeIndexCli
```

日常可使用 `scripts/storage-cli.sh` 或 `.ps1` 代替最后两个长命令。

`default-tests.json` 是本次默认测试汇总；默认没有执行以 Evaluation 结尾的历史评估类，仓库旧报告不混入此次统计。`live-roundtrip.json` 是真实 MySQL/Qdrant 回读、发布、命名锁与幂等断言；`http-roundtrip.json` 保存真实登录后的知识检索与三轮推荐响应（只用临时虚构账号，测试后清理）。商品和报价仍沿用已有真实产品/模拟商业数据标记。

固定三轮 HTTP 输入：找保湿面霜，收货华东 → 到手预算150元以内 → 配送地区改到偏远。实际需求版本1→2→3，后两轮复用资料，三轮模型调用均为0，MySQL最终保存3条回复、1份会话状态；确认过敏原没有被推荐流程修改。此测试验证存储链路和确定性工具，不作为真实模型回答质量或多Agent优越性证据。

额外新增的就绪状态测试验证远端片段计数不匹配和服务离线时不能报告ready；结果另记在 `status-tests.json`。

未做本轮数据库高并发压测、真实模型质量对照、跨存储自动备份恢复演练、重新OCR。没有据此宣称性能提升或全部书籍原件覆盖。已有性能报告属于迁移前版本。

最终结果：默认回归186项，179通过、7项条件跳过、0失败；新增就绪状态校验后定向重跑KnowledgeIndexPublisherTest共4项全部通过；显式真实服务集成2项全部通过。`mvn -DskipTests package`成功，默认配置启动可执行jar后首页和CSRF接口均HTTP200，见`packaged-startup.json`。
