# Android 版本更新说明

每个正式版本的更新说明放在本目录 `<versionName>.md`，文件名与 `NGA-ANDROID-JPC/version.properties` 的 `versionName` 一致（例如 `0.1.6.md`）。

- 创建时机：从 `main` 创建 `worktrees/dev-android-{目标版本号}` 独立 worktree 与分支并提升 `versionName` 时，在本目录创建同名 md 描述本版本修改内容。
- 用途：`android-jpc-release.yml` 直接取该文件原文作为 GitHub Release 更新说明（再追加安装包与安装说明）；文件缺失或内容为空会导致工作流失败。合并 `main` 时，该文件内容也直接作为模块合并提交信息。
- 格式要求：固定按「新增」「优化」「修正」三个维度分节（三个小节均保留）：

```markdown
## 新增

- ...

## 优化

- ...

## 修正

- ...
```