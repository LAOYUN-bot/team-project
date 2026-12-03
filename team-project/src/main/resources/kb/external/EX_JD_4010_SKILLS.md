---
job_code: "4010"
job_name: "算法工程师"
doc_type: "SKILLS"
source_title: "O*NET OnLine: Data Scientists"
source_url: "https://www.onetonline.org/link/summary/15-2051.00#SoftwareSkills"
author: "U.S. Department of Labor, O*NET OnLine"
retrieved_at: "2026-12-03"
license: "CC BY 4.0"
skill_codes: "PYTHON,MACHINE_LEARNING,DEEP_LEARNING,PYTORCH,TENSORFLOW,FEATURE_ENGINEERING,MODEL_EVALUATION,STATISTICS,NLP"
---

# 算法工程师 - 技能与知识要求

以下内容参考 O*NET OnLine「Data Scientists」（15-2051.00）的软件技能、必要技能与知识条目，结合算法岗位的招聘要求改写。

## 数学与编程

需要扎实的概率统计、线性代数和微积分基础，理解偏差方差、正则化、极大似然和梯度下降。Python 是主力语言，熟练使用 NumPy、Pandas、scikit-learn；工程能力包括模块化代码、单元测试和 Git 协作。

## 模型与框架

掌握经典模型（线性模型、树模型、集成方法）与深度学习基础（CNN、RNN、Transformer）；至少熟练 PyTorch 或 TensorFlow 之一，能写训练循环、自定义损失和数据加载。NLP、CV、推荐等方向需有对应领域的任务理解和常用网络结构。

## 特征与评估

特征工程是效果的关键：分箱、编码、归一化、交叉特征、时间窗口聚合，需警惕数据泄漏。评估要会选指标（AUC、F1、Recall@K、NDCG）、做交叉验证、显著性检验和误差分析；理解离线与线上不一致的原因。

## 工程与协作

能把模型导出并封装为推理服务，理解批处理与实时推理的差异、GPU 资源与显存管理。O*NET 强调复杂问题解决、批判性思维与主动学习，算法工作大量时间花在定义问题和分析失败样本上，而不是调包。

除掌握模型原理，更要会选指标：分类看精确率召回率与 AUC 的取舍，排序看 NDCG，生成看人工评估与自动指标的结合。理解过拟合、数据泄漏、类别不平衡和分布漂移，能设计合理的离线验证集，避免“离线涨点、线上掉点”。

工具栈通常包括 scikit-learn、PyTorch/TensorFlow、分布式训练框架和 ONNX/TensorRT 等推理优化工具；能把模型稳定部署并监控，是落地的分水岭。

## 学习建议

先复现一篇经典论文或一个 Kaggle 方案，再针对业务做特征与评估；不要只追新模型，先证明基线和数据质量。每次实验记录假设、变量和结果，避免“调着调着忘了为什么”。
