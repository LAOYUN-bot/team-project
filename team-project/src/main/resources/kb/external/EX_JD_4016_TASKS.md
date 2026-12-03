---
job_code: "4016"
job_name: "运维开发工程师"
doc_type: "TASKS"
source_title: "O*NET OnLine: Network and Computer Systems Administrators"
source_url: "https://www.onetonline.org/link/summary/15-1244.00#Tasks"
author: "U.S. Department of Labor, O*NET OnLine"
retrieved_at: "2026-12-03"
license: "CC BY 4.0"
skill_codes: "LINUX,SHELL,PYTHON,DOCKER,KUBERNETES,CI_CD,MONITORING,NETWORK_BASIC,INCIDENT_RESPONSE,CLOUD_BASIC"
---

# 运维开发工程师 - 岗位任务与交付物

以下内容根据 O*NET OnLine「Network and Computer Systems Administrators」（15-1244.00）整理、改写，并结合 DevOps/SRE 方向的开发职责。O*NET 强调安装配置、系统监控、日志审查、备份恢复与访问控制。

## 岗位定位

运维开发工程师用代码和平台化手段保障系统稳定与交付效率：既负责服务器、网络、容器和中间件的运行，也开发自动化工具、流水线和监控体系，减少重复人工操作。

## 典型任务

- 规划并维护 Linux 服务器、容器集群、网络与存储资源。
- 建设 CI/CD 流水线，实现构建、测试、镜像扫描与发布自动化。
- 用脚本或平台管理配置、扩缩容、证书和权限，推动基础设施即代码。
- 配置指标、日志与链路追踪，建立告警分级和值班响应。
- 执行备份、容灾演练与故障恢复，验证 RPO/RTO。
- 处理线上事故，牵头定位、止损、复盘与改进项跟踪。

- 维护 Nginx、数据库、缓存、消息队列等中间件，做版本升级与参数调优。
- 制定备份、快照与容灾方案，定期演练恢复并记录 RPO/RTO。
- 落实主机与容器安全基线、证书续期和最小权限，配合安全扫描整改。
- 管理变更：评估影响、安排窗口、准备回滚，变更后验证并留痕。
- 做容量规划与成本优化，识别闲置资源和超配实例。

## 交付物

环境与架构文档、IaC 配置与流水线、监控看板与告警规则、备份恢复报告、事故复盘、容量与成本报告。

交付物强调可执行：架构图标注流量与依赖，runbook 写清告警处置步骤，演练报告记录耗时与暴露的问题，而不是只留一句“已处理”。

## 协作与验收

与开发确认发布方式和可观测性埋点，与安全确认基线与权限，与业务确认 SLA。验收看可用性、发布成功率、平均恢复时间、告警准确率和资源成本。
