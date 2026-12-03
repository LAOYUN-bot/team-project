---
job_code: "4008"
job_name: "数据工程师"
doc_type: "SKILLS"
source_title: "O*NET OnLine: Data Scientists"
source_url: "https://www.onetonline.org/link/summary/15-2051.00#SoftwareSkills"
author: "U.S. Department of Labor, O*NET OnLine"
retrieved_at: "2026-12-03"
license: "CC BY 4.0"
skill_codes: "PYTHON,SQL,SQL_ANALYSIS,DATA_PIPELINE,ETL,SPARK,DATA_WAREHOUSE,CLOUD_BASIC,LINUX,KAFKA,AIRFLOW"
---

# 数据工程师 - 技能与知识要求

以下内容参考 O*NET OnLine「Data Scientists」（15-2051.00）的软件技能与工作活动条目，结合数据工程岗位的技术要求改写。

## 编程与 SQL

Python 或 Scala/Java 是主力语言，要能写可维护的批处理程序、处理异常与重试、组织配置。SQL 要求高于分析师：需要掌握窗口函数、复杂关联、执行计划、分区裁剪和倾斜处理，能判断一条查询为什么会慢。

## 数据平台

熟悉一种数仓（如 Hive、ClickHouse、Doris、Snowflake、BigQuery）和一种计算引擎（Spark 为主，实时场景用 Flink）。理解批流差异、Exactly-Once 语义、水位线和状态管理。消息队列 Kafka 用于实时采集，对象存储用于原始数据归档。调度工具如 Airflow、DolphinScheduler 要能配置依赖、重跑和 SLA 告警。

## 建模与质量

掌握维度建模、缓慢变化维、事实表与宽表设计，理解范式与反范式的取舍。能设计数据质量规则并落地为监控：完整性、唯一性、及时性、一致性、有效性。数据血缘和元数据管理是排查问题的关键。

## 工程基础

Linux 命令、Shell 脚本、Git、Docker 是日常工具；云上还要理解对象存储、IAM、托管计算与成本控制。O*NET 强调系统分析、复杂问题解决和技术文档能力，数据工程尤其需要把“这条表从哪来、怎么算”讲清楚。

理解维度建模、缓慢变化维、分层（ODS/DWD/DWS/ADS）与宽表取舍；能写高效的 Spark SQL 或 Flink 作业，理解分区、分桶、Shuffle 和资源调优。熟悉数据湖表格式与 Iceberg/Hudi 的基本概念更佳，但先弄清批与流各自保证什么语义。

调度与质量工具是日常：Airflow、DolphinScheduler 管依赖与重跑，Great Expectations 或自研规则做校验，数据地图与血缘平台用于排查口径问题。

## 学习建议

从一条端到端管道做起：采集→清洗→入仓→调度→监控→补数。每加一层都问：失败怎么办、重复跑会不会脏数据、下游能否感知延迟。
