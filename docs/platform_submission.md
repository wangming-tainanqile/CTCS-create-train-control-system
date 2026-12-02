# CurseForge / Modrinth 发布材料

当前环境没有这两站的账号或 API token，无法代你登录提交。本文件把发布所需信息整理好，并提供一条命令完成上传；填好环境变量后运行即可。

---

## 1. 发布前准备

1. 如果两站还没有项目，先在网页上创建项目（CurseForge 作者中心 / Modrinth 创建项目）。项目创建涉及账号身份验证，必须本人完成。
2. 生成 API token：
   - CurseForge：作者中心 → API Tokens，生成后记为 `CURSEFORGE_TOKEN`；项目页 URL 中的数字是 `CURSEFORGE_PROJECT_ID`。
   - Modrinth：用户设置 → Personal Access Tokens，需要 `VERSION_CREATE` 权限，生成后记为 `MODRINTH_TOKEN`；项目页 URL 里的 slug 或项目 ID 都可作为 `MODRINTH_PROJECT_ID`（脚本建议用 ID）。
3. 准备 256×256 的 PNG/JPG 图标（仓库里的 `docs/banner.svg` 是横幅，不适合做项目图标）。

## 2. 上传命令

脚本按自身所在位置定位仓库和 `CHANGELOG.md`，**在任意目录运行都可以**（Python 3.10+，仅用标准库）。下面的路径按本机仓库位置写，换成你自己的即可：

```bash
# bash / Git Bash
export CURSEFORGE_TOKEN="..."
export CURSEFORGE_PROJECT_ID="..."
export MODRINTH_TOKEN="..."
export MODRINTH_PROJECT_ID="..."
python "D:/Project/CSTC/scripts/publish_platforms.py"
```

只发其中一个站：

```bash
python "D:/Project/CSTC/scripts/publish_platforms.py" --platforms curseforge
python "D:/Project/CSTC/scripts/publish_platforms.py" --platforms modrinth
```

先看元数据、不发请求：

```bash
python "D:/Project/CSTC/scripts/publish_platforms.py" --dry-run
```

如果 jar 不在默认位置，用 `--jar` 指定绝对路径，例如 `--jar "D:/Project/CSTC/build/libs/cstc-1.0.0.jar"`。

脚本从 `CHANGELOG.md` 自动截取 `v1.1.8` 段落作为更新日志，游戏版本填 `1.21.1`，加载器填 `neoforge`，CurseForge 会标注 `create` 为必需依赖。若提示版本号已存在，把 `--version` 改成新版本号并确保 `CHANGELOG.md` 有对应段落。

## 3. 表单字段

| 字段 | 建议填写 |
| --- | --- |
| 名称 | CTCS Train Control（中文名：CTCS 列车控制） |
| Mod ID | `cstc` |
| 游戏版本 | 1.21.1 |
| 加载器 | NeoForge |
| 分类 | CurseForge：Transportation / Addons；Modrinth：`transportation`，附加 `technology` |
| 环境 | 客户端与服务端都需要 |
| 授权协议 | AGPL-3.0-only（OSI 认可，SPDX 标识 `AGPL-3.0-only`） |
| 依赖 | Create 6.0.10+（必需）、Java 21 |
| 项目链接 | GitHub 仓库地址放在项目元数据字段，不写进正文 |
| 简介与正文 | 复用 `docs/mcmod_cn_submission.md` 的「简介」「正文」两节；正文里不要出现硬广式站外引导 |

## 4. 文字注意事项

- 两站的项目描述不使用「AI 生成」「模型撰写」之类的表述，也不要把模型名写进贡献者。
- 描述保留方块 ID、参数范围、制动公式、命令名等具体信息，避免空泛概括。
- 截图建议至少三张：车厢内显示屏、列车电脑界面、ATP 状态变化。
- 许可说明写 AGPL-3.0-only，说明第三方 MIT 音效许可原文随 jar 一起分发。

## 5. 发布后检查

- CurseForge：项目文件页出现 `CTCS Train Control v1.1.8`，游戏版本显示 1.21.1，类型 Release。
- Modrinth：版本页出现 `1.1.8`，loader 显示 NeoForge，jar 可下载。
- 下载 jar 后解压确认根目录有 `LICENSE`、`NOTICE.md`、`licenses/`。
