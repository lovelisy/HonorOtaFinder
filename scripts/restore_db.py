#!/usr/bin/env python3
"""恢复扫描数据库 honor_img_index.db。

双通道，按可靠性优先：
  1) Actions artifact (honor-db)：上一轮扫描产出的库（含断点续传/内核进度）。
     取最近若干个候选，逐个下载并做完整性校验。
  2) 仓库 LFS 基线：checkout 时用 lfs:true 拉下来的库，冷启动兜底。

选库策略：在所有【有效】候选中选 packages 行数最多的那个，而不是最新的。
原因：手动 Kernel 误用旧库时也会上传 artifact，若只看"最新"会把旧库当成
最新进度，导致数据倒退。行数最多 = 数据最全，能自愈这种污染。

关键约定：
  - 任何拿到的库都要通过 SQLite 完整性校验（表存在 + integrity_check=ok），
    损坏的库一律不采用，避免带病扫描。
  - 正常路径不应静默降级；只有确实无 artifact 或全部损坏时才回退 LFS 基线，
    并打印清晰日志。base 库也损坏则直接失败，不再 continue-on-error 蒙混过关。

下载实现：用 curl -L 而非 urllib。urllib 跟随跨域重定向时会保留
Authorization header 到 blob 存储，触发 HTTP 401；curl 的 -L 跨域会自动
去掉 Authorization，能正确下载 artifact。

用法（在 GitHub Actions 中）：
    GITHUB_TOKEN=... GITHUB_REPOSITORY=... DB=honor_img_index.db \
        python3 scripts/restore_db.py
本地直接跑（无 token / 无 artifact）会校验并保留当前 LFS 基线库。
"""

import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

DB = os.environ.get("DB", "honor_img_index.db")
TOKEN = os.environ.get("GITHUB_TOKEN", "")
REPO = os.environ.get("GITHUB_REPOSITORY", "")
ART_NAME = "honor-db"
DB_BASENAME = os.path.basename(DB)


def log(msg):
    print(msg, flush=True)


def valid_db(path):
    """校验 path 是否为可用 SQLite 库，返回 (是否可用, packages 行数, 说明)。"""
    try:
        con = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
        try:
            row = con.execute("PRAGMA integrity_check").fetchone()
            if not row or row[0] != "ok":
                return False, -1, f"integrity_check={row[0] if row else '无结果'}"
            tables = {r[0] for r in con.execute(
                "SELECT name FROM sqlite_master WHERE type='table'")}
            if "packages" not in tables:
                return False, -1, "缺少 packages 表"
            n = con.execute("SELECT count(*) FROM packages").fetchone()[0]
            return True, n, f"packages={n}"
        finally:
            con.close()
    except Exception as e:
        return False, -1, f"打开失败: {e}"


def list_artifacts(limit):
    """返回最近的 honor-db artifact 列表（跳过已过期）。"""
    if not TOKEN or not REPO:
        return []
    url = (f"https://api.github.com/repos/{REPO}/actions/artifacts"
           f"?name={ART_NAME}&per_page={limit}")
    req = urllib.request.Request(url, headers={
        "Authorization": f"Bearer {TOKEN}",
        "Accept": "application/vnd.github+json",
    })
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            arts = json.load(resp).get("artifacts", [])
    except Exception as e:
        log(f"[artifact] 查询失败: {e}")
        return []
    usable = [a for a in arts if not a.get("expired")]
    skipped = len(arts) - len(usable)
    if skipped:
        log(f"[artifact] 跳过 {skipped} 个已过期 artifact")
    return usable


def download_db(art):
    """下载单个 artifact，取出其中的 db 到临时路径，返回路径或 None。"""
    art_id = art.get("id")
    if not art_id:
        return None
    # 用 /zip API 端点 + curl -L：curl 跨域重定向会自动去掉 Authorization，
    # 避免 urllib 保留 header 导致 blob 存储返回 401。
    url = f"https://api.github.com/repos/{REPO}/actions/artifacts/{art_id}/zip"
    tmpdir = tempfile.mkdtemp(prefix="dbrestore-")
    zpath = os.path.join(tmpdir, "art.zip")
    try:
        cp = subprocess.run([
            "curl", "-sL", "--retry", "2", "--max-time", "180",
            "-H", f"Authorization: Bearer {TOKEN}",
            "-H", "Accept: application/vnd.github+json",
            "-o", zpath, "-w", "%{http_code}", url,
        ], capture_output=True, text=True, timeout=200)
        if cp.returncode != 0 or cp.stdout.strip() != "200":
            log(f"[artifact] {art_id} 下载失败: HTTP {cp.stdout.strip()} "
                f"{cp.stderr.strip()[:120]}")
            shutil.rmtree(tmpdir, ignore_errors=True)
            return None
        with zipfile.ZipFile(zpath) as zf:
            # 取包内任意 .db 文件（artifact 里只放一个 db），不强求文件名一致
            names = [n for n in zf.namelist()
                     if n.lower().endswith(".db") and not n.endswith("/")]
            if not names:
                log(f"[artifact] {art_id} 内无 .db 文件")
                shutil.rmtree(tmpdir, ignore_errors=True)
                return None
            zf.extract(names[0], tmpdir)
            return os.path.join(tmpdir, names[0])
    except Exception as e:
        log(f"[artifact] {art_id} 下载/解压失败: {e}")
        shutil.rmtree(tmpdir, ignore_errors=True)
        return None


def main():
    # 收集所有有效候选：(packages 行数, 路径, 描述, 是否为临时下载)
    candidates = []

    # 通道 1：artifact，逐个下载校验
    arts = list_artifacts(limit=5)
    if arts:
        log(f"[artifact] 发现 {len(arts)} 个可用候选")
        for art in arts:
            art_id = art.get("id")
            log(f"[artifact] 尝试 {art_id} ({art.get('created_at')})")
            path = download_db(art)
            if not path:
                continue
            ok, count, detail = valid_db(path)
            if ok:
                log(f"[artifact] {art_id} 有效（{detail}）")
                candidates.append((count, path, f"artifact {art_id}", True))
            else:
                log(f"[artifact] {art_id} 校验不通过: {detail}")
                shutil.rmtree(os.path.dirname(path), ignore_errors=True)
    else:
        log("[artifact] 无可用 artifact")

    # 通道 2：仓库 LFS 基线（checkout lfs:true 已拉取）
    if os.path.exists(DB):
        ok, count, detail = valid_db(DB)
        if ok:
            log(f"[LFS] 基线有效（{detail}）")
            candidates.append((count, DB, "仓库 LFS 基线", False))
        else:
            log(f"[LFS] 基线校验不通过（{detail}）")
    else:
        log(f"[LFS] 错误：{DB} 不存在")

    if not candidates:
        log("[错误] 所有候选均不可用，无法恢复 db，终止")
        return 2

    # 选 packages 行数最多的库（数据最全，能自愈旧库污染）
    candidates.sort(key=lambda c: -c[0])
    count, path, desc, is_tmp = candidates[0]
    if path != DB:
        shutil.copyfile(path, DB)
    log(f"[恢复] 采用 {desc}（packages={count}，共 {len(candidates)} 个有效候选）")

    # 清理未选中的临时下载目录
    for _, p, _, tmp in candidates:
        if tmp and p != path and os.path.exists(os.path.dirname(p)):
            shutil.rmtree(os.path.dirname(p), ignore_errors=True)
    if is_tmp and os.path.exists(os.path.dirname(path)):
        shutil.rmtree(os.path.dirname(path), ignore_errors=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
