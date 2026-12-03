---
job_code: "4007"
job_name: "服务端开发工程师"
doc_type: "SKILLS"
source_title: "O*NET OnLine: Software Developers"
source_url: "https://www.onetonline.org/link/summary/15-1252.00#EssentialSkills"
author: "U.S. Department of Labor, O*NET OnLine"
retrieved_at: "2026-12-03"
license: "CC BY 4.0"
skill_codes: "JAVA,GO,RESTFUL,HTTP,MYSQL,REDIS,MICROSERVICE,DOCKER,KUBERNETES,LINUX,MONITORING,CI_CD"
---

# 服务端开发工程师 - 技能与知识要求

以下内容参考 O*NET OnLine「Software Developers」（15-1252.00）的必要技能、软件技能与工作活动条目，结合服务端岗位实际要求改写。

## 语言与协议

至少精通一门服务端语言（Java、Go 或 Node.js），理解其并发模型、内存管理和错误处理风格。要能把 HTTP 讲清楚：方法语义、状态码、缓存头、连接复用、超时与重试；了解 gRPC、WebSocket 的适用场景。RESTful 设计之外，还需理解接口版本演进和向后兼容。

## 数据与中间件

熟悉 MySQL 的索引、事务、隔离级别和慢查询优化，能根据读写比例选择分库分表或读写分离。Redis 用于缓存与计数时要考虑一致性、过期和热 key；消息队列要理解投递语义、重复消费和积压处理。对象存储、搜索、定时任务属于常见补充。

## 稳定性工程

能设计限流、熔断、降级、补偿和幂等方案；会看 CPU、内存、GC、连接池和线程池指标；能用日志与链路追踪定位跨服务问题。Docker 与 Kubernetes 用于交付和弹性伸缩，CI/CD 保证构建可重复。Linux 下的排障命令是日常基本功。

## 知识基础

计算机网络、操作系统、数据库原理和分布式基础（CAP、一致性、共识的直观理解）构成判断力。O*NET 强调复杂问题解决、批判性思维和系统分析，这些直接体现在故障定位与技术选型上。

服务端工程师要能说清 CAP、BASE 与一致性取舍，理解注册发现、负载均衡、熔断限流和分布式追踪。会设计幂等键、消息去重与最终一致方案，能用压测和混沌演练验证容量假设。遇到故障先止损再定位，保留现场与时间线。

排障工具要形成组合：Arthas 看方法耗时与线程，JProfiler 看内存与热点，Prometheus 与链路追踪看服务间调用。会读 GC 日志和慢查询日志，比背框架配置更实用。

## 学习建议

从“能写接口”进阶到“能保证接口在依赖故障时仍可用”。建议按“单服务→多服务→压测与故障演练”的顺序练习，每引入一个中间件都写清它解决什么问题、失败时怎么办。
