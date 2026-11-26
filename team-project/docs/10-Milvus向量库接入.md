# 10 · Milvus 向量库与语义向量接入

> 对应需求：FR-7.2（自建 RAG 知识库）、v2.0 §3.5
> 相关代码：`ai/rag/MilvusVectorStore.java`、`ai/rag/VectorStoreConfig.java`、`ai/rag/KbCorpusRegistry.java`、
> `ai/rag/OllamaEmbedding.java`、`ai/rag/EmbeddingService.java`、`ai/rag/HybridRanker.java`
> 相关测试：`MilvusVectorStoreTest`（6 项）、`OllamaEmbeddingTest`（4 项）、`HybridRankerTest`（5 项），均为离线可跑的 JDK HttpServer 模拟

## 1. 为什么要有这一层

项目最初的向量存储是 `JdbcVectorStore`：把片段向量存进 H2 的 `kb_chunk` 表，检索时全表取出来算余弦。
它零外部依赖、离线可跑，12 篇知识库、42 个片段时延迟可以忽略。但它有两个天花板：

- **数据量**：片段上万后，每次检索都要把所有向量搬进内存，延迟随片段数线性上升。
- **并发**：Java 侧单进程计算，无法水平扩展。

Milvus 把「向量索引 + 相似度计算」下沉到专用服务，应用只负责 embedding 和组装答案。所以引入 `VectorStore` 端口（接口）与两个实现：

```
RagService ──> VectorStore（接口）
                 ├── JdbcVectorStore    默认，零组件，离线可跑
                 └── MilvusVectorStore  REST v2，零 SDK 依赖
```

`VectorStoreConfig` 按 `a02.rag.store` 选择实现：选 `milvus` 时启动探测一次，**探测失败自动回退 JDBC 并打 WARN**，保证「向量库没起也能把演示跑完」。

## 2. 三个可独立切换的组件

| 组件 | 默认 | 可选 | 相关配置 |
| --- | --- | --- | --- |
| 向量存储 | `JdbcVectorStore` | `MilvusVectorStore`（REST v2） | `a02.rag.store=jdbc\|milvus` |
| 向量化 | `LocalEmbedding`（256 维哈希词袋） | `OllamaEmbedding`（qwen3-embedding，1024 维）/ 云端 | `a02.ai.embedding.provider=local\|ollama\|openai` |
| 检索排序 | 纯余弦 Top-K | 余弦 + 关键词覆盖加权重排 | `a02.rag.hybrid.*` |

三者互不强制绑定：可以「JDBC + 语义向量」，也可以「Milvus + 哈希向量」。

### 2.1 维度跟随 embedding（避免混库）

集合维度不再写死 256，而是取 `EmbeddingService.dimension()`。非 256 维时集合名自动加 `_d<dim>` 后缀，
例如用 qwen3-embedding 时集合是 `a02_kb_chunk_d1024`。换模型只需换 provider + 重建集合，旧集合不会被污染。

## 3. 数据模型（集合 schema）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | VarChar(64)，主键 | `docId_chunkNo`，如 `7_1`，便于幂等 upsert |
| `chunk_id` | Int64 | `docId * 100000 + chunkNo`，供检索结果回填与删除 |
| `doc_id` | Int64 | 知识库文档主键 |
| `doc_code` | VarChar(64) | 文档编码，如 `KB_JD_JAVA` |
| `doc_title` | VarChar(512) | 文档标题 |
| `chunk_no` | Int32 | 片段序号 |
| `content` | VarChar(8192) | 片段正文（切块 400 字 / 重叠 60 字） |
| `source` | VarChar(256) | 来源（URL 或出处） |
| `category` | VarChar(64) | 分类：岗位/政策/趋势/伦理/技能标准/资料 |
| `vector` | FloatVector(dim) | dim 由 embedding 决定：哈希 256 / qwen3 1024 |

索引：`metricType=COSINE`、`indexType=AUTOINDEX`；集合创建后 `load` 一次，检索前必须处于 loaded 状态。

## 4. 三种跑法

### 方案 A：本机 Docker Compose（推荐给有 Docker 的机器）

```bash
cd team-project
docker compose -f docker-compose.milvus.yml up -d
docker compose -f docker-compose.milvus.yml ps      # 三个容器都 healthy 再继续
```

然后切换存储：

```bash
set RAG_STORE=milvus
set MILVUS_URI=http://127.0.0.1:19530
set MILVUS_TOKEN=root:Milvus
```

启动应用，日志出现 `向量存储：MilvusVectorStore（... collection=a02_kb_chunk_d1024, dim=1024 ...）` 即接入成功。

> 本机现状（2026-11-26 核查）：没有 Docker、WSL 被拒绝访问、19530 未监听，因此方案 A 未在本机实测；
> 编排文件按官方单机部署结构编写，首次使用请以 `ps` 的 healthy 状态为准。

### 方案 B：远程 / 托管 Milvus（Zilliz Cloud）

Zilliz Cloud 免费档与 Milvus 使用同一套 REST v2 协议，本客户端不需要改代码，只改 URI 与 token：

```bash
set MILVUS_URI=https://in03-xxxx.serverless.ali-cn-hangzhou.cloud.zilliz.com
set MILVUS_TOKEN=<用户名>:<密码>          # 或 API Key
set RAG_STORE=milvus
```

注意两点：

1. **必须 TLS**：托管实例只开 443，URI 用 `https://`（客户端同时支持 http/https）。
2. **新建集合要建索引**：Zilliz 免费档对「未建索引的集合」会拒绝 load；本项目创建集合时已带 `AUTOINDEX + COSINE`，正常无需手工操作。

> **本机实测（2026-11-26）**：Zilliz Cloud Serverless 免费实例已联调通过 —— 
> 集合 `a02_kb_chunk_d1024`（dim=1024、COSINE、AUTOINDEX）由客户端自动创建并 load，
> 摄取 12 份文档 / 42 个片段，`POST /api/kb/eval` 复跑 Recall@5=100%、
> Recall@1=90.4%、MRR=0.935、failures=0。两个与托管实例相关的坑已写进代码：
>
> 1. **冷启动慢 + 超时**：首次 `collections/create` 可能 >30s，默认 3000ms 超时会直接回退 JDBC，
>    请显式设 `MILVUS_TIMEOUT_MS=60000`（客户端对空串/非数字也会回落到 3000，不会启动失败）。
> 2. **search 响应是扁平数组**：单条 query 时 Zilliz 返回 `data:[{...},{...}]`，而本地 mock 返回
>    `data:[[{...}]]`；客户端现在两种形态都兼容（`MilvusVectorStore.search`），否则会出现
>    「摄取成功、统计正常、检索恒为空」的假象。
>
> 另注：本机 PowerShell 的 HTTPS 不可用（`SEC_E_NO_CREDENTIALS`，schannel 栈问题），
> 用 `Invoke-WebRequest` 测 Zilliz 会误判成「网络被拦」；Java / Node 自带 TLS 栈可正常访问。

### 方案 C：不装 Milvus（默认，零组件）

保持 `a02.rag.store=jdbc` 即可。功能、接口、评测口径与 Milvus 模式一致，只是规模上限低。
答辩演示可以只用这一档，把 Milvus 作为「可切换的扩展实现」讲清楚。

## 5. 语义向量（Ollama qwen3-embedding）

`LocalEmbedding` 是哈希词袋，只能匹配字面；「薪资」与「报酬」这类同义表达匹配不上。
本机装有 Ollama 与 `qwen3-embedding:0.6b`（1024 维、CPU 可跑、约 610 MB），因此新增 `OllamaEmbedding`：

- 端点：`POST {base-url}/api/embed`，批量入参 `{"model":..., "input":[...]}`，一次请求处理整篇文档的片段；
- 归一化：返回向量统一做 L2 归一化，与 COSINE 口径一致；
- 维度：首次响应确定维度并校验后续一致，不一致直接报错（避免半库 1024、半库 256）；
- 降级：请求失败由 `EmbeddingService` 逐条回退 `LocalEmbedding`，但**维度不同必须重建集合**，否则检索会报维度不匹配。

```bash
set EMBEDDING_PROVIDER=ollama
set OLLAMA_EMBED_BASE_URL=http://127.0.0.1:11434
set OLLAMA_EMBED_MODEL=qwen3-embedding:0.6b
```

实测（本机 CPU）：冷启动约 21 s，热态单条约 230 ms，12 篇文档 42 个片段整库摄取约 4–18 s（取决于是否冷启动）。

## 6. 混合检索（修 Recall 的关键）

纯向量召回对「短问句 + 长片段」不友好：一个 30 字的提问与 400 字的片段做余弦，片段里大量与问题无关的内容会把分数压低；
反过来纯关键词又处理不了同义表达。因此 `HybridRanker` 做两路融合：

1. 按 `k × candidate-factor`（默认 `5 × 8 = 40`，且不少于 20）召回候选；
2. 过滤余弦低于 `min-score`（0.12）的片段——保证 `topScore` 语义不变、`ask()` 的拒答判据不被干扰；
3. 融合分 = `cos / maxCos + keywordWeight × 关键词覆盖`，取前 k。

关键词覆盖 = 问题实词在「标题 + 正文」中的命中比例，标题命中权重 ×2；实词来自 `LocalEmbedding.tokenize` 的二元组，
去掉停用词，并**丢弃含虚词的碎片**（「程的」「构怎」这类跨词边界二元组永远匹配不上，只会稀释分母）。

> 为什么不用 RRF：RRF 只按名次相加，向量第 1 名与关键词第 1 名的差距被压得很小，
> 「向量略高但完全不相关」的片段仍会留在前面。本项目实测中这正是 Recall@1 偏低的原因，故改为按分数加权。

## 7. 验证步骤

```bash
# 0) 登录取 token（除 stats 外都需要 JWT）
curl -s -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d "{\"username\":\"demo\",\"password\":\"demo1234\"}"

# 1) 存储实现、embedding、片段数
curl -s http://localhost:8080/api/kb/stats

# 2) 重建知识库（切块 + 向量化 + 入库；幂等）
curl -s -X POST http://localhost:8080/api/kb/ingest -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d "{}"

# 3) 检索
curl -s -X POST http://localhost:8080/api/kb/search -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d "{\"query\":\"Java 后端需要哪些技能\",\"k\":5}"

# 4) 评测（Recall@5 / Recall@1 / MRR / 关键词命中率 / 拒答率）
curl -s -X POST http://localhost:8080/api/kb/eval -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d "{}"
```

### 7.1 实测结果（52 条评测集，2026-11-26）

| 配置 | Recall@5 | Recall@1 | MRR | 关键词命中 | 拒答率 |
| --- | --- | --- | --- | --- | --- |
| JDBC + 哈希 256（初始） | 100% | 63.5% | 0.783 | 98.1% | 0% |
| Milvus(mock) + 哈希 256（扩语料后，未加混合检索） | 92.3% | 53.8% | 0.682 | 92.3% | 0% |
| Milvus + qwen3 1024 + 混合检索（10 篇 / 32 片段） | 100% | 92.3% | 0.951 | 100% | 0% |
| **Milvus + qwen3 1024 + 混合检索（12 篇 / 42 片段，含 ESCO）** | **100%** | **90.4%** | **0.935** | **100%** | 0% |

语义向量 + 混合检索是当前默认推荐组合：Recall@1 从 53.8% 回到 90%+，52 条全部命中期望文档。新增 ESCO 两份语料后 Recall@1 由 92.3% 小幅降至 90.4%，属语料竞争，需在下一次扩语料时重新标定 `keywordWeight`。

> 注意第二行的下降是真实回归而非 bug：语料从 6 篇扩到 10 篇后，外部资料（O*NET / 技能框架）与内置 JD 语义重叠，
> 纯向量 Top-5 互相挤占。这也正是引入混合检索的直接动因。

## 8. 写入与幂等

`replaceDoc(docId, code, title, chunks, vectors, source, category)` 的实现顺序是：

1. `POST /v2/vectordb/entities/delete`，filter `doc_id == <id>` —— 先清掉该文档的旧片段；
2. `POST /v2/vectordb/entities/insert` —— 批量写入新片段。

这样「同一文档重复 ingest」不会产生重复片段。注意 Milvus 的 delete 是标记删除，后台 compaction 前空间不会立即释放。

## 9. 失败与回退

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 日志 `Milvus 不可用（...），已回退 JdbcVectorStore` | 服务未启动 / 端口不通 / token 错 | 检查容器与 19530；确认 token；或就用 JDBC |
| 检索结果为空但 stats 显示 chunks>0 | 集合未 load | `POST /v2/vectordb/collections/load` |
| 报维度不匹配 | `dimension` 与 embedding 维度不一致 | 换 provider 后重建集合（集合名带 `_d<dim>` 会自动区分） |
| 启动很慢 | 首次建集合 + 首次 embedding 冷启动 | 属正常，`timeout-ms` 只约束探测，不约束导入 |
| 评测 Recall 下降 | 语料扩容后语义重叠 | 开混合检索（默认开）或补语料区分度 |

## 10. 安全与合规

- Milvus 默认账号 `root:Milvus` 只用于本机；对外暴露必须改密码并加网络隔离。
- token 走环境变量，不写进仓库（`application.yml` 里是占位默认值）。
- 入库内容遵循 `EX_JD_SOURCE_CATALOG.md` 的规范：只存必要字段，含个人信息的文本先脱敏。
- 外部语料的版权与许可逐篇标注（O*NET CC BY 4.0、生成式AI办法为官方公开文件摘编）。

## 11. 待确认项

- Zilliz Cloud 免费档的实际 endpoint 与 token（需成员在可访问 HTTPS 的环境创建后填入，本机 TLS 被拦无法验证）。
- 是否引入 gRPC SDK（`io.milvus:milvus-sdk-java`）替代 REST：REST 零依赖、够用；gRPC 吞吐更高但需联网拉包，当前环境装不上。
- `keywordWeight` 的最优值：当前 2.0（12 篇语料上 Recall@5=100%、Recall@1=90.4%），语料继续扩容后需重新标定。
