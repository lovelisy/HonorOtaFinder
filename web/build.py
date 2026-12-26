#!/usr/bin/env python3
"""组装可发布的 site/ 目录。

数据文件（单一数据源）：
- packages.json：6 字段 version_id/kernel/version/url/payload_offset/metadata_size
  （kernel 与内核 Range 元信息全部内联，前端只读这一个文件）
- models.json：机型映射（前端机型筛选/标签用）

另外生成：
- stats.svg：带 SMIL 动画的统计卡片，README 直接引用（数据不变则内容不变）
"""

import json
import os
import shutil
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "packages.json")
WEB = os.path.join(ROOT, "web")
SITE = os.path.join(ROOT, "site")

SVG_TEMPLATE = '''<svg xmlns="http://www.w3.org/2000/svg" width="760" height="200" viewBox="0 0 760 200" role="img" aria-label="已收录 {total} 个全量包">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#0b1220"/>
      <stop offset="1" stop-color="#1b2335"/>
    </linearGradient>
    <linearGradient id="num" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="#fb923c"/>
      <stop offset="0.45" stop-color="#f43f5e"/>
      <stop offset="1" stop-color="#a855f7"/>
      <animate attributeName="x1" values="0;1;0" dur="8s" repeatCount="indefinite"/>
      <animate attributeName="x2" values="1;2;1" dur="8s" repeatCount="indefinite"/>
    </linearGradient>
    <linearGradient id="shine" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="#ffffff" stop-opacity="0"/>
      <stop offset="0.5" stop-color="#ffffff" stop-opacity="0.08"/>
      <stop offset="1" stop-color="#ffffff" stop-opacity="0"/>
    </linearGradient>
    <clipPath id="clip"><rect width="760" height="200" rx="22"/></clipPath>
  </defs>

  <rect width="760" height="200" rx="22" fill="url(#bg)"/>
  <rect x="0.75" y="0.75" width="758.5" height="198.5" rx="22" fill="none" stroke="#ffffff" stroke-opacity="0.08"/>

  <!-- 扫光动画 -->
  <g clip-path="url(#clip)">
    <rect x="-220" y="0" width="220" height="200" fill="url(#shine)">
      <animate attributeName="x" values="-220;760" dur="4.5s" repeatCount="indefinite"/>
    </rect>
  </g>

  <!-- LIVE 呼吸圆点 -->
  <circle cx="48" cy="46" r="6" fill="#22c55e">
    <animate attributeName="opacity" values="1;0.2;1" dur="1.8s" repeatCount="indefinite"/>
    <animate attributeName="r" values="6;7.5;6" dur="1.8s" repeatCount="indefinite"/>
  </circle>
  <text x="64" y="51" font-family="'PingFang SC','Microsoft YaHei',system-ui,sans-serif" font-size="13" fill="#94a3b8" letter-spacing="2">LIVE · 已收录全量包</text>

  <!-- 大数字（渐变色流动） -->
  <text x="42" y="140" font-family="'SF Pro Display','Segoe UI',system-ui,sans-serif" font-size="82" font-weight="800" fill="url(#num)">{total:,}</text>
  <text x="{unit_x}" y="140" font-family="'PingFang SC','Microsoft YaHei',system-ui,sans-serif" font-size="20" fill="#94a3b8">个</text>

  <line x1="474" y1="34" x2="474" y2="166" stroke="#ffffff" stroke-opacity="0.08"/>

  <text x="502" y="80" font-family="'PingFang SC','Microsoft YaHei',system-ui,sans-serif" font-size="12" fill="#64748b">内核已解析</text>
  <text x="502" y="110" font-family="'SF Pro Display','Segoe UI',system-ui,sans-serif" font-size="24" font-weight="700" fill="#e2e8f0">{kernels:,}</text>
  <text x="638" y="80" font-family="'PingFang SC','Microsoft YaHei',system-ui,sans-serif" font-size="12" fill="#64748b">最高 versionId</text>
  <text x="638" y="110" font-family="'SF Pro Display','Segoe UI',system-ui,sans-serif" font-size="24" font-weight="700" fill="#e2e8f0">{max_vid:,}</text>
  <text x="502" y="152" font-family="'PingFang SC','Microsoft YaHei',system-ui,sans-serif" font-size="11" fill="#475569">数据随扫描工作流自动更新 · HonorOtaFinder</text>
</svg>
'''


def write_stats(pkgs, inline_k):
    """写出 stats.svg（只依赖数据，无时间戳，便于无变化时跳过推送）。"""
    total = len(pkgs)
    max_vid = max(
        (int(p.get("version_id") or 0) for p in pkgs if isinstance(p, dict)),
        default=0,
    )
    # 根据数字位数估算大数字宽度，给“个”留出位置
    digits = len(f"{total:,}")
    unit_x = 42 + int(digits * 47) + 16
    svg = SVG_TEMPLATE.format(total=total, kernels=inline_k, max_vid=max_vid, unit_x=unit_x)
    with open(os.path.join(SITE, "stats.svg"), "w", encoding="utf-8") as f:
        f.write(svg)
    return {"packages": total, "kernels": inline_k, "max_version_id": max_vid}


def main():
    if os.path.isdir(SITE):
        shutil.rmtree(SITE)
    os.makedirs(SITE)

    shutil.copy(SRC, os.path.join(SITE, "packages.json"))
    shutil.copy(os.path.join(WEB, "index.html"), os.path.join(SITE, "index.html"))

    for extra in ("announcement.json", "favicon.ico", "favicon-16.png",
                  "favicon-32.png", "favicon-48.png", "favicon-180.png",
                  "favicon-192.png", "favicon-256.png", "favicon-512.png",
                  "models.json"):
        fp = os.path.join(WEB, extra)
        if os.path.exists(fp):
            shutil.copy(fp, os.path.join(SITE, extra))

    with open(SRC, encoding="utf-8") as f:
        pkgs = json.load(f)
    # kernel 与 Range 元信息已内联在 packages.json，直接统计非空内核
    inline_k = sum(1 for p in pkgs if p.get("kernel"))
    write_stats(pkgs, inline_k)
    print("site: %s 条 · 内核 %s（内联）· %s"
          % (len(pkgs), inline_k, time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())))


if __name__ == "__main__":
    main()
