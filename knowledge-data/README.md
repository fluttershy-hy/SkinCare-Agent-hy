# 本地知识资料包

`SkinCare-Book-Knowledge.zip` 包含本项目已有的书籍文本与对应512维向量：3720个文本页面、3720个逐页向量档案、31138个书籍片段。不包含账号、聊天记录、数据库、模型密钥或原始PDF。

此文件按用户要求随当前仓库交付；不是知识质量重新审定，也不是新增OCR。各书分组、文件大小和SHA-256见ZIP内的 `KNOWLEDGE-TRANSFER-MANIFEST.json`。完整包约86MiB，不使用Git LFS，普通git pull即可取得。

## Windows导入

在项目根目录执行（先启动Docker，确保MySQL healthy、Qdrant运行正常）：

```powershell
git pull origin main
Get-FileHash knowledge-data/SkinCare-Book-Knowledge.zip -Algorithm SHA256
Expand-Archive -LiteralPath knowledge-data/SkinCare-Book-Knowledge.zip -DestinationPath . -Force
Test-Path data/book-text
Test-Path data/book-vectors
powershell -ExecutionPolicy Bypass -File scripts/storage-cli.ps1 index
powershell -ExecutionPolicy Bypass -File scripts/storage-cli.ps1 status
```

校验值见同目录 `.sha256` 文件。解压只提供 `data/book-text`、`data/book-vectors` 和两份说明/清单，不替换 `.env` 或数据库。若本机这两个书籍目录已自行修改，先备份再用 `-Force` 解压。

按目前仓库41个整理片段，预期 `sourcePages=3720`、`bookChunks=31138`、总 `points=31179`、`ready=true`。资料条目将来更新后总数可能改变。已有向量直接复用，不必重新OCR；不需要为此重新执行H2业务迁移。

只想下载这个文件时，在GitHub打开ZIP文件页，选择下载原始文件（Download raw file）。不要依赖ChatGPT云端预览页面。
