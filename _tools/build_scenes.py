# -*- coding: utf-8 -*-
"""把已截好的真实页面帧合成为演示视频的 15 个场景图（1280x720 PNG）。

每张图 = 真实截图 + 底部渐变遮罩 + 字幕；片头/技术卡/片尾为程序绘制。
"""
import os
import math
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FRAMES = os.path.join(ROOT, 'docs', 'assets', 'video', 'frames')
OUT = os.path.join(ROOT, 'docs', 'assets', 'video', 'render')
W, H = 1280, 720

FONT_BOLD = 'C:/Windows/Fonts/msyhbd.ttc'
FONT_REG = 'C:/Windows/Fonts/msyh.ttc'

SCENES = [
    ('title', 9, ''),
    ('s2_home.png', 20, '今日：把「成为 Java 后端工程师」拆成今天能做的一件事'),
    ('s3_radar.png', 17, '能力雷达：八维能力，与目标岗位逐项对照'),
    ('s4_ability.png', 18, '第 3 次评估（匹配度 67.3%），支持与历史版本对比'),
    ('s4_formula.png', 15, '每一分都能解释：自评问卷 / 练习表现 / 学习完成率'),
    ('s5_compare.png', 16, '第 1 次 → 第 4 次：7 个维度全部提升（60.0 → 68.5）'),
    ('s6_path.png', 20, '职业路径：5 个阶段、每周有具体动作'),
    ('s6_plan.png', 15, '学习计划：本周任务与预计耗时'),
    ('s7_chat.png', 22, '情景练习：AI 扮演需求方，多轮对话练沟通'),
    ('s7_feedback.png', 20, '练习反馈：83.4 分，建议具体到「下一轮怎么说」'),
    ('s8_partner.png', 18, '职业伙伴：提示注入被拒，边界不随临时指令改写'),
    ('s9_library.png', 24, '资料问答：12 份资料，答案带 5 条出处'),
    ('s10_settings.png', 12, '设置：隐私自决，可导出 / 删除全部数据'),
    ('tech', 22, ''),
    ('end', 10, ''),
]


def font(size, bold=True):
    return ImageFont.truetype(FONT_BOLD if bold else FONT_REG, size)


def wrap(draw, text, fnt, max_w):
    lines, cur = [], ''
    for ch in text:
        if draw.textlength(cur + ch, font=fnt) <= max_w:
            cur += ch
        else:
            lines.append(cur)
            cur = ch
    if cur:
        lines.append(cur)
    return lines


def add_caption(img, text):
    img = img.convert('RGB')
    scrim = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(scrim)
    top = H - 170
    for y in range(top, H):
        a = int(210 * (y - top) / (H - top))
        d.line([(0, y), (W, y)], fill=(6, 10, 20, a))
    img = Image.alpha_composite(img.convert('RGBA'), scrim).convert('RGB')
    d = ImageDraw.Draw(img)
    f = font(30)
    lines = wrap(d, text, f, W - 130)[:2]
    y = H - 34 - len(lines) * 44
    for ln in lines:
        d.text((64, y + 2), ln, font=f, fill=(0, 0, 0))
        d.text((64, y), ln, font=f, fill=(255, 255, 255))
        y += 44
    return img


def navy_bg():
    img = Image.new('RGB', (W, H), (11, 17, 32))
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / H
        d.line([(0, y), (W, y)], fill=(int(11 + 10 * t), int(17 + 16 * t), int(32 + 30 * t)))
    for x in range(0, W, 64):
        d.line([(x, 0), (x, H)], fill=(255, 255, 255, 6))
    for y in range(0, H, 64):
        d.line([(0, y), (W, y)], fill=(255, 255, 255, 6))
    return img


def logo_box(d, x, y, size=64):
    d.rounded_rectangle([x, y, x + size, y + size], radius=14, fill=(37, 99, 235))
    f = font(int(size * 0.55))
    txt = '灯'
    tw = d.textlength(txt, font=f)
    d.text((x + (size - tw) / 2, y + size * 0.14), txt, font=f, fill=(255, 255, 255))


def title_card():
    img = navy_bg()
    d = ImageDraw.Draw(img)
    logo_box(d, 96, 250)
    d.text((96, 350), '灯塔 · 职业成长', font=font(64), fill=(255, 255, 255))
    d.text((98, 440), 'A02 AI 职业导航与终身学习伙伴系统', font=font(30, False), fill=(160, 178, 205))
    d.text((98, 610), '团队规范项目实训 · 原型演示（4 分 18 秒）', font=font(24, False), fill=(120, 140, 170))
    return img


def tech_card():
    img = navy_bg()
    d = ImageDraw.Draw(img)
    logo_box(d, 96, 96, 52)
    d.text((176, 106), '技术栈与关键指标', font=font(40), fill=(255, 255, 255))
    rows = [
        ('后端', 'Spring Boot 4.0.8 · H2（可切 MySQL）· 11 个 Controller / 86 个接口'),
        ('前端', '原生 ES Modules + fetch，零构建依赖'),
        ('RAG', 'Milvus / Zilliz + qwen3-embedding 1024 维 + 混合检索'),
        ('语料', '12 份 / 42 片段（内置 6 篇 + O*NET / ESCO / 政策 6 篇）'),
        ('效果', 'Recall@5 100% · Recall@1 90.4% · MRR 0.935 · failures 0'),
        ('测试', '1004 项检查（63 单测 + 60 接口 + 862 图表断言 + 6 静态 + 13 MCP）'),
        ('安全', '提示注入拒绝 · 拒答阈值 0.6 · 数据导出与删除'),
    ]
    y = 190
    for k, v in rows:
        d.text((100, y), k, font=font(26), fill=(96, 165, 250))
        d.text((200, y), v, font=font(26, False), fill=(226, 232, 240))
        y += 64
    return img


def end_card():
    img = navy_bg()
    d = ImageDraw.Draw(img)
    logo_box(d, 96, 250)
    d.text((96, 350), '谢谢观看', font=font(56), fill=(255, 255, 255))
    d.text((98, 436), 'github.com/LAOYUN-bot/team-project', font=font(30, False), fill=(147, 197, 253))
    d.text((98, 500), '课程材料见仓库 docs/ 与 team-project/docs/', font=font(24, False), fill=(120, 140, 170))
    return img


def main():
    os.makedirs(OUT, exist_ok=True)
    for i, (name, dur, cap) in enumerate(SCENES, 1):
        if name == 'title':
            img = title_card()
        elif name == 'tech':
            img = tech_card()
        elif name == 'end':
            img = end_card()
        else:
            img = Image.open(os.path.join(FRAMES, name)).convert('RGB')
            if img.size != (W, H):
                img = img.resize((W, H), Image.LANCZOS)
            img = add_caption(img, cap)
        path = os.path.join(OUT, 'scene_%02d.png' % i)
        img.save(path)
        print('scene_%02d.png  %ss  %s' % (i, dur, name))
    with open(os.path.join(OUT, 'list.txt'), 'w', encoding='utf-8') as fh:
        for i, (name, dur, cap) in enumerate(SCENES, 1):
            fh.write("file 'scene_%02d.png'\nduration %d\n" % (i, dur))
        fh.write("file 'scene_%02d.png'\n" % len(SCENES))
    print('total', sum(s[1] for s in SCENES), 'seconds')


if __name__ == '__main__':
    main()
