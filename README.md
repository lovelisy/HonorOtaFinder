# HonorOtaFinder

<p align="center">
  <a href="https://lovelisy.github.io/HonorOtaFinder/">
    <img src="https://lovelisy.github.io/HonorOtaFinder/stats.svg" alt="HonorOtaFinder 已收录全量包统计" width="760">
  </a>
</p>

<p align="center">
  <a href="https://lovelisy.github.io/HonorOtaFinder/"><img src="https://img.shields.io/badge/在线站点-立即打开-1a73e8?style=for-the-badge"></a>
  <a href="https://github.com/lovelisy/HonorOtaFinder/releases/latest"><img src="https://img.shields.io/github/v/release/lovelisy/HonorOtaFinder?style=for-the-badge&label=Android%20%E5%BA%94%E7%94%A8&logo=android&color=3ddc84"></a>
  <a href="https://github.com/lovelisy/HonorOtaFinder/blob/master/packages.json"><img src="https://img.shields.io/badge/数据-packages.json-2ea043?style=for-the-badge"></a>
  <a href="https://github.com/lovelisy/HonorOtaFinder/blob/master/LICENSE"><img src="https://img.shields.io/badge/协议-GPL--3.0-6f42c1?style=for-the-badge"></a>
</p>

荣耀 OTA 全量包索引站：自动扫描荣耀 OTA CDN、记录全量包元数据并从 boot 分区提取 Linux 内核版本；站点支持按 MagicOS 版本、机型与内核筛选、排序及直链下载，并内置「一键找包」（按本机内核 release + 机型 + 系统版本匹配官方全量包）。基于 [GPL-3.0](LICENSE) 开源。

Android 原生应用版（Kotlin + Jetpack Compose）见 [Releases](https://github.com/lovelisy/HonorOtaFinder/releases/latest)，源码位于 `app` 分支，支持筛选排序、一键找包、固件解析取分区与下载管理。

| 🔎 多维筛选 | 📦 全量包索引 | 🔄 每日更新 |
|:---:|:---:|:---:|
| 300+ 机型、上万版本，支持搜索、排序与分组 | 内核版本内联，直链与 curl 命令一键复制 | 定时扫描 CDN、提取内核并发布静态站点 |

## 数据与工作流

站点数据来自单一文件 `packages.json`，机型、内核与 Range 元信息全部内联，7 个字段：

`version_id` · `model` · `kernel` · `version` · `url` · `payload_offset` · `metadata_size`

`packages.json` 已内联机型与内核，不再单独提供 `models.json`。两个工作流分工明确：

| 工作流 | 触发 | 职责 |
|---|:---:|---|
| `HonorCdnFinder` | 定时（北京 12:00）/ 手动 | `scan all` 扫描 + 边扫边提取内核 → `export` 导出 → 构建发布站点。内置 20 小时门限（`scan-state.json`），一天最多真正扫描一次；**独占站点发布，一次运行只触发一次 Pages 构建** |
| `Kernel index` | 仅手动 | `scan kernel` 补内核，支持单个 versionID 查询、强制重解、重试失败项；结果提交 `packages.json` 并上传 db artifact，**不发布站点**（避免额外 Pages 构建） |

前端源码在 `gh-pages` 分支的 `web/`（`index.html` + `build.py`），构建前从该分支拉取；`honor_img_index.db` 由 Git LFS 跟踪，两个工作流之间用 artifact 传递。

### 手动触发 HonorCdnFinder

在 Actions 页点 `Run workflow` 时可填参数，常用的：

| 参数 | 作用 |
|---|---|
| `mode` | `incremental`（默认，从库里最高版本往上追新）/ `up` / `down` / `both` / `full`（全量）/ `kernel`（仅补内核）/ `export_only`（仅重新导出发布） |
| `force` | 忽略 20h 门限立即扫描（手动默认开） |
| `skip_crawl` | 跳过扫描，只重新导出并发布站点 |
| `threads` | 内核提取并发数（默认 20） |
| `rate` / `window` | 请求速率与在飞窗口；被限速时可调小 / 开代理池 |

> 注：GitHub 原生 `schedule` 的派发在不同仓库表现不一，若定时未生效，用手动触发或外部定时器调 `workflow_dispatch` 即可。

## 安装

Python 3.13+ 和 `curl`。

```bash
uv sync
uv run honor-img --help
```

## 用法

常用命令如下，各子命令完整参数见 `--help`（如 `honor-img scan all --help`），配置项见 `honor-img.example.toml`。

```bash
# 扫描 filelist（直连，默认 rate=10）
uv run honor-img scan list -s 960000 -r 10

# 扫描全量包并自动提取内核
uv run honor-img scan all -P .proxy/proxies.txt -r 8 -t 8 --stats

# 单独补全内核
uv run honor-img scan kernel

# 导出 packages.json（内核与元信息内联，站点唯一数据源）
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

- `honor_img_index.db`：SQLite 唯一数据源，Git LFS 跟踪（`git lfs install && git lfs pull`）。`scanned_ids` 只记可信的 200/404；`packages` 只收 `packageType=full`、`packageSolution=base` 且 ≥1GB 的包；`kernel` 三态：`NULL` 未处理、空串失败、非空为版本号
- `packages.json`：`honor-img export` 的导出结果，站点唯一数据源（7 字段，机型、内核与元信息内联）
- `kernel.json`：`honor-img export kernel` 的可选导出，供本地提取 boot 镜像用，不再发布到站点
- `scan-state.json`：上次扫描时间，供 20 小时门限判断
- `logs/`、`export/`、`backups/`：本地产物，已忽略

## 开发

```bash
uv run pytest -q
uv run ruff check src tests
```

```text
src/honor_img/
  cli.py            命令行入口
  config.py         TOML 配置与校验
  log.py            日志配置
  cdn.py            curl 封装与响应校验
  payload.py        payload.bin/protobuf、ZIP 尾部、boot 内核解析
  models.py         Package 数据模型
  storage/          SQLite 存储、导出、旧库迁移
  services/         scan/export/find 业务逻辑
  proxy/            代理池、Clash 构建、代理预检
```

## 开源协议

本项目采用 [GNU General Public License v3.0](LICENSE) 开源，可自由使用、修改与分发，但衍生作品须同样以 GPL-3.0 开源。
