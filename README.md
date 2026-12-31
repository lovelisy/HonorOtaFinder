# HonorOtaFinder

<p align="center">
  <a href="https://lovelisy.github.io/HonorOtaFinder/">
    <img src="https://lovelisy.github.io/HonorOtaFinder/stats.svg" alt="HonorOtaFinder 已收录全量包统计" width="760">
  </a>
</p>

<p align="center">
  <a href="https://lovelisy.github.io/HonorOtaFinder/"><img src="https://img.shields.io/badge/在线站点-立即打开-1a73e8?style=for-the-badge"></a>
  <a href="https://github.com/lovelisy/HonorOtaFinder/releases/latest"><img src="https://img.shields.io/github/v/release/lovelisy/HonorOtaFinder?style=for-the-badge&label=Android%20%E5%BA%94%E7%94%A8&logo=android&color=3ddc84"></a>
  <a href="https://github.com/lovelisy/HonorOtaFinder/blob/master/LICENSE"><img src="https://img.shields.io/badge/协议-GPL--3.0-6f42c1?style=for-the-badge"></a>
</p>

荣耀 OTA 全量包索引站：自动扫描荣耀 OTA CDN，记录全量包元数据并提取内核版本；支持按 MagicOS 版本、机型与内核筛选、排序及直链下载，内置「一键找包」。

Android 应用版（Kotlin + Jetpack Compose + Material 3，单 Activity、纯 Compose 界面）见 [Releases](https://github.com/lovelisy/HonorOtaFinder/releases/latest)，源码位于 `app` 分支，支持筛选排序、一键找包、固件取分区与下载管理。

## 数据与工作流

站点数据来自 `packages.json`，7 个字段内联机型、内核与元信息：
`version_id` · `model` · `kernel` · `version` · `url` · `payload_offset` · `metadata_size`

| 工作流 | 触发 | 职责 |
|---|:---:|---|
| `HonorCdnFinder` | 定时（北京 12:00）/ 手动 | 扫描并提取内核 → 导出 → 发布站点；20 小时门限，每天最多扫描一次 |
| `Kernel index` | 仅手动 | 补内核（可按 versionID 查询、强制重解、重试失败项），结果提交 `packages.json`，不发布站点 |

前端源码在 `gh-pages` 分支的 `web/`；`honor_img_index.db` 由 Git LFS 跟踪，工作流之间用 artifact 传递。

手动触发 `HonorCdnFinder` 时常用参数：

| 参数 | 作用 |
|---|---|
| `mode` | `incremental`（默认）/ `up` / `down` / `both` / `full` / `kernel` / `export_only` |
| `force` | 忽略 20h 门限立即扫描（手动默认开） |
| `skip_crawl` | 跳过扫描，只重新导出并发布 |
| `threads` | 内核提取并发数（默认 20） |
| `rate` / `window` | 请求速率与在飞窗口，被限速时可调小或开代理池 |

## 安装

Python 3.13+ 和 `curl`。

```bash
uv sync
uv run honor-img --help
```

## 用法

各子命令完整参数见 `--help`（如 `honor-img scan all --help`），配置项见 `honor-img.example.toml`。

```bash
# 扫描 filelist（直连，默认 rate=10）
uv run honor-img scan list -s 960000 -r 10

# 扫描全量包并自动提取内核
uv run honor-img scan all -P .proxy/proxies.txt -r 8 -t 8 --stats

# 单独补全内核
uv run honor-img scan kernel

# 导出 packages.json（站点唯一数据源）
uv run honor-img export

# 单独导出 kernel.json（供本地提取 boot 镜像用，非站点数据）
uv run honor-img export kernel

# 导出 boot / init_boot 镜像
uv run honor-img export boot 977725
uv run honor-img export init_boot 977725

# 按系统版本补全内核并筛选构建号
uv run honor-img find kernel 11.0.0.125 ge59d9bc7b81b

# 探测 CDN 当前最大有效 versionId
uv run honor-img find max
```

## 配置

默认值开箱可用。需要调整时，把 `honor-img.example.toml` 复制为 `honor-img.toml`（已忽略，勿提交）。

## 数据

- `honor_img_index.db`：SQLite 唯一数据源，Git LFS 跟踪（`git lfs install && git lfs pull`）
- `packages.json`：`honor-img export` 的导出结果，站点唯一数据源
- `kernel.json`：`honor-img export kernel` 的可选导出，供本地提取 boot 镜像
- `scan-state.json`：上次扫描时间，供 20 小时门限判断

## 开发

```bash
uv run pytest -q
uv run ruff check src tests
```

## 开源协议

[GNU General Public License v3.0](LICENSE)
