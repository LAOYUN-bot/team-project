---
job_code: "1004"
job_name: "AI 应用工程师"
doc_type: "SKILLS"
source_title: "O*NET OnLine: Data Scientists"
source_url: "https://www.onetonline.org/link/summary/15-2051.00#SoftwareSkills"
author: "U.S. Department of Labor, O*NET OnLine"
retrieved_at: "2026-12-03"
license: "CC BY 4.0"
skill_codes: "PYTHON,LLM_API,RAG,PROMPT_ENGINEERING,NLP,SQL,FASTAPI,DOCKER,MODEL_EVALUATION"
---

# AI 应用工程师 - 技能与知识要求

以下内容参考 O*NET OnLine「Data Scientists」（15-2051.00）的软件技能、必要技能与知识条目，结合 AI 应用岗位的实际要求改写。

## 编程与模型接入

Python 是主力语言，需熟练使用 requests、异步 IO、Pydantic 和 FastAPI 构建服务；了解 Transformer 与注意力机制的基本原理，知道上下文窗口、温度、top-p 对输出的影响。能调用主流模型 API，也能部署开源模型，理解 token 计费与配额限制。

## 检索与提示工程

RAG 要求掌握文档解析、分块策略、embedding、向量库（如 FAISS、Milvus、pgvector）、混合检索与重排。提示词要能约束格式、减少幻觉、支持多轮与工具调用；结构化输出优先用 schema 校验，而不是靠自然语言祈祷。

## 评测与工程化

能构造覆盖典型与边界的评测集，定义准确率、召回率、事实一致性、拒答率等指标；会用 LLM-as-judge 但知道其偏差。应用要接入日志、追踪与成本统计，用 Docker 交付，具备灰度、缓存、限流和降级能力。SQL 用于取业务数据与构造评测样本。

## 知识与合规

O*NET 强调数据分析、复杂问题解决与主动学习。AI 应用还需了解数据隐私、版权、内容安全与行业监管要求；知道哪些数据不能出域、哪些输出必须人工复核。

要理解大模型的能力边界：上下文长度、知识截止、指令遵循与不确定性。会做提示设计、函数调用、结构化输出校验和流式返回；能搭建检索增强链路并评估召回质量。知道何时用规则、何时用模型，避免用提示词硬扛业务规则。

常见工具链包括 LangChain/LlamaIndex 等编排框架、Milvus 或 pgvector 等向量库、以及自建的评测与标注平台；框架会变，检索质量与评测方法才是核心。

## 学习建议

先做一个带引用溯源的问答应用，再补评测和成本优化；不要停留在调提示词，要把检索质量、失败案例和线上指标做成闭环。
