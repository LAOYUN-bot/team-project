# -*- coding: utf-8 -*-
import io
import sys

sys.stdout.reconfigure(encoding='utf-8')
p = 'docs/AI使用记录.md'
s = io.open(p, encoding='utf-8-sig').read()

anchor = ('| 11 | RAG 升级：Milvus REST 客户端、Ollama 语义向量、混合检索 | **高** | '
          '生成 REST v2 零 SDK 客户端、`/api/embed` 解析、混合打分公式与 15 条离线测试 | '
          '先让断言失败再改实现（RRF 用例 `expected 3 but was 1` → 改分数加权）；'
          '52 条评测集复测 Recall@1 63.5%→92.3%、MRR 0.783→0.951 |\n')
assert anchor in s, 'row 11 not found'

row12 = ('| 12 | Zilliz Cloud 真实实例联调与拒答判据修复 | **高** | '
         '定位「摄取成功但检索恒为空」、重写拒答覆盖率判据、补 2 条单测 | '
         '用 Node 直连 Zilliz 对照同一个集合做 `entities/search`，确认服务端有数据后，'
         '发现真实响应是**扁平数组** `data:[{...}]` 而 mock 是 `data:[[{...}]]` → 两种都兼容；'
         '再用 7 个问题实测覆盖率，发现二元组口径把相关问句判得比跑题问句还低 → 改字符级覆盖率、阈值校准 0.6，'
         '相关问句 0.80–0.87、跑题 0.25–0.40，`/api/kb/eval` 仍 100%/92.3%/0.951 |\n')

s = s.replace(anchor, anchor + row12, 1)

retro_anchor = '这条经验写进了 `docs/10-Milvus向量库接入.md` §6：**算法选型不能只看「是否常见」，要看指标是否真的动**。'
retro = retro_anchor + (
    '\n\n**一次「环境判断错误」的复盘：**\n'
    '我先用 `Invoke-WebRequest` 测 Zilliz，得到「基础连接已经关闭: 接收时发生错误」，'
    '据此在文档里写了「HTTPS 被校园网拦截、Zilliz 无法直连」。'
    '换 `curl.exe -v` 后才看到真正原因：`schannel: AcquireCredentialsHandle failed: SEC_E_NO_CREDENTIALS`，'
    '是本机 Windows TLS 栈的问题，不是网络。随后用 Node（自带 OpenSSL）与 Java（自带 TLS）都能正常访问。\n'
    '**教训**：报错信息要追到根因再写进文档；把「我的工具链不行」写成「网络不行」，就是在给后续的人挖坑。'
    '现在 `docs/10` §4 方案 B 已改成「本机 PowerShell HTTPS 不可用，Java/Node 可正常访问」，并附上实测证据。'
)
if '一次「环境判断错误」的复盘' not in s:
    s = s.replace(retro_anchor, retro, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('AI record updated')
