#!/usr/bin/env python3
"""恢复扫描数据库 honor_img_index.db。

双通道，按可靠性优先：
  1) Actions artifact (honor-db)：上一轮扫描产出的最新库（含断点续传/内核进度）。
     取最近若干个候选，逐个下载并做完整性校验，第一个有效者胜出。
  2) 仓库 LFS 基线：checkout 时用 lfs:true 拉下来的库，冷启动兜底。

关键约定：
  - 任何拿到的库都要通过 SQLite 完整性校验（表存在 + integrity_check=ok），
    损坏的库一律不采用，避免带病扫描。
  - 正常路径不应静默降级；只有确实无 artifact 或全部损坏时才回退 LFS 基线，
    并打印清晰日志。base 库也损坏则直接失败，不再 continue-on-error 蒙混过关。

用法（在 GitHub Actions 中）：
    GITHUB_TOKEN=... GITHUB_REPOSITORY=... DB=honor_img_index.db \
        python3 scripts/restore_db.py
本地直接跑（无 token / 无 artifact）会校验并保留当前 LFS 基线库。
"""

import io
import json
import os
import shutil
import sqlite3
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
    """校验 path 是否为可用的 SQLite 库（含 packages 表且完整性检查通过）。"""
    try:
        con = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
        try:
            row = con.execute("PRAGMA integrity_check").fetchone()
            if not row or row[0] != "ok":
                return False, f"integrity_check={row[0] if row else '无结果'}"
            tables = {r[0] for r in con.execute(
                "SELECT name FROM sqlite_master WHERE type='table'")}
            if "packages" not in tables:
                return False, "缺少 packages 表"
            n = con.execute("SELECT count(*) FROM packages").fetchone()[0]
            return True, f"packages={n}"
        finally:
            con.close()
    except Exception as e:
        return False, f"打开失败: {e}"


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
    """下载单个 artifact，取出其中的 db 文件到临时路径，返回路径或 None。"""
    dl_url = art.get("archive_download_url")
    if not dl_url:
        return None
    req = urllib.request.Request(dl_url, headers={
        "Authorization": f"Bearer {TOKEN}",
    })
    try:
        with urllib.request.urlopen(req, timeout=180) as resp:
            blob = resp.read()
        tmpdir = tempfile.mkdtemp(prefix="dbrestore-")
        with zipfile.ZipFile(io.BytesIO(blob)) as zf:
            names = [n for n in zf.namelist() if os.path.basename(n) == DB_BASENAME]
            if not names:
                log(f"[artifact] {art.get('id')} 内无 {DB_BASENAME}")
                shutil.rmtree(tmpdir, ignore_errors=True)
                return None
            zf.extract(names[0], tmpdir)
            return os.path.join(tmpdir, names[0])
    except Exception as e:
        log(f"[artifact] {art.get('id')} 下载/解压失败: {e}")
        return None


def main():
    # 通道 1：artifact，逐个候选校验，选第一个有效的
    arts = list_artifacts(limit=5)
    if arts:
        log(f"[artifact] 发现 {len(arts)} 个可用候选")
        for art in arts:
            log(f"[artifact] 尝试 {art.get('id')} ({art.get('created_at')})")
            path = download_db(art)
            if not path:
                continue
            ok, detail = valid_db(path)
            if ok:
                shutil.copyfile(path, DB)
                log(f"[artifact] 已恢复 db：{art.get('id')}（{detail}）")
                return 0
            log(f"[artifact] {art.get('id')} 校验不通过: {detail}，换下一个")
            shutil.rmtree(os.path.dirname(path), ignore_errors=True)
        log("[artifact] 所有候选均不可用，回退仓库 LFS 基线")
    else:
        log("[artifact] 无可用 artifact，回退仓库 LFS 基线")

    # 通道 2：仓库 LFS 基线（checkout lfs:true 已拉取）
    if not os.path.exists(DB):
        log(f"[LFS] 错误：{DB} 不存在，无法恢复")
        return 2
    ok, detail = valid_db(DB)
    if not ok:
        log(f"[LFS] 错误：基线 db 校验不通过（{detail}），终止扫描")
        return 2
    log(f"[LFS] 使用仓库基线 db（{detail}）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
