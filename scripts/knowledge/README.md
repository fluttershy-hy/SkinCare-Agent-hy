# 知识导入与检索配置脚本

从仓库根目录执行。相对的输入、输出和 `data/` 路径仍以调用时工作目录为准；会自行切换到仓库根目录的脚本保持该行为。

| 文件 | 用途 |
| --- | --- |
| [ExtractEpub.java](ExtractEpub.java) | 提取本地 EPUB 文本 |
| [discover-literature.sh](discover-literature.sh) | 收集文献元数据（联网） |
| [index-books.sh](index-books.sh) | 生成本地书籍向量 |
| [ocr-books.sh](ocr-books.sh) | 本地 PDF OCR |
| [setup-reranker.ps1](setup-reranker.ps1) | 下载并配置本地重排模型（联网） |

[模块说明](../../docs/knowledge/README.md)

[返回脚本总览](../README.md)
