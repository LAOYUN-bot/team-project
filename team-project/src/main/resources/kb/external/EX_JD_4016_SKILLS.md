---
job_code: "4016"
job_name: "运维开发工程师"
doc_type: "SKILLS"
source_title: "O*NET OnLine: Network and Computer Systems Administrators"
source_url: "https://www.onetonline.org/link/summary/15-1244.00#SoftwareSkills"
author: "U.S. Department of Labor, O*NET OnLine"
retrieved_at: "2026-12-03"
license: "CC BY 4.0"
skill_codes: "LINUX,SHELL,PYTHON,DOCKER,KUBERNETES,CI_CD,MONITORING,NETWORK_BASIC,INCIDENT_RESPONSE,CLOUD_BASIC"
---

# 运维开发工程师 - 技能与知识要求

以下内容参考 O*NET OnLine「Network and Computer Systems Administrators」（15-1244.00）的软件技能、必要技能与知识条目，结合运维开发岗位要求改写。

## 系统与网络

Linux 是核心：进程、内存、文件系统、权限、systemd、网络栈和常见排障命令要熟练。理解 TCP/IP、DNS、HTTP、负载均衡、防火墙与 TLS；能抓包分析连接失败。Shell 脚本用于日常自动化，Python 用于平台与工具开发。

## 容器与云

掌握 Docker 镜像、网络、卷与多阶段构建；熟悉 Kubernetes 的 Pod、Deployment、Service、Ingress、ConfigMap 和资源限制，能排查调度失败、探针失败和 OOM。了解至少一家云厂商的计算、存储、网络与 IAM，理解成本模型。

## CI/CD 与可观测性

能搭 Jenkins/GitLab CI/Argo CD 流水线，做版本管理、制品仓库和灰度发布。监控方面掌握 Prometheus、Grafana、ELK/Loki 等，能设计指标与告警阈值，避免告警风暴。理解 SLO、错误预算和事后复盘方法。

## 知识与协作

O*NET 列出计算机与电子学、客户与个人服务、行政管理等知识。运维开发需要强责任心、文档习惯和跨团队沟通能力；变更前评估影响，变更后验证并记录。

理解最小权限、密钥管理、网络隔离和镜像扫描；知道常见入侵路径与应急隔离手段。备份要区分全量与增量、本地与异地，定期做恢复演练而不是只看备份成功日志。故障处理遵循先止损、再定位、后复盘，保留时间线与证据。

工具组合包括 Terraform/Ansible 做基础设施即代码、Argo CD 做 GitOps 发布、Prometheus 与 Grafana 做监控；能写出可复用的模块，比会点平台按钮更进一步。

## 学习建议

从一台 Linux 主机开始，练习部署、监控、备份和故障恢复；再进入容器与集群。每引入一个平台组件，先写清它替代了哪些手工步骤、失败时如何回退。
