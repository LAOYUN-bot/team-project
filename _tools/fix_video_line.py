# -*- coding: utf-8 -*-
import io
import os

p = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                 'team-project', 'docs', '11-对照课程方案自检说明.md')
s = io.open(p, encoding='utf-8').read()
start = s.find('- 制作方式（可复现）：')
end = s.find('\n', start)
assert start != -1 and end != -1, (start, end)
new = ('- 制作方式（可复现）：`docs/assets/video/frames/`（35 张 1280×720）→ '
       '`_tools/build_scenes.py`（PIL 合成「截图 + 字幕」）→ '
       '`_tools/build_audio.py`（32 秒循环和弦垫）→ ffmpeg 离线编码'
       '（`-f concat` 定时 + `-stream_loop` 铺底音乐，H.264/AAC），完整命令见 `脚本.md`；'
       '素材帧由真实运行实例逐页截取（不是手绘 mock）。'
       '**说明：本机 TTS 不可用（SAPI / WinRT 均报错），视频无旁白，采用全程字幕 + 轻量背景音，已在此如实标注。**')
s = s[:start] + new + s[end:]
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ok', len(new))
