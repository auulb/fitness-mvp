# AGENTS.md

## 项目背景

本项目为国内安卓健身 App MVP，包含面向个人用户的「Free / Pro / Max 三档订阅套餐」与面向企业采购的「企业咨询」线索入口。
Wayfinder 规划阶段已完成（地图 Issue #1 及全部子票据已关闭归档），完整实施规格在 `docs/specs/fitness-mvp-spec.md`，架构决策在 `docs/adr/`，定价与企业咨询页预览在 `docs/specs/pricing-preview.html`。正式产品开发按规格交接执行。

## 沟通与工作约定

- 默认使用简体中文沟通；Issue 标题、正文、决议评论均用中文（业务专有名词可附英文，参照 `GLOSSARY.md`）。
- 最高优先级工程偏好：**性能最大化**。涉及客户端架构、Rust 边界、动画与列表、计划引擎等取舍时，优先用基准数据（启动耗时、帧率、内存、包体积）支撑结论。
- 领域术语以根目录 `GLOSSARY.md` 为准，新术语在决议达成时即时补充。

## Agent skills

### Issue tracker

Issues live on GitHub Issues in `auulb/fitness-mvp` via `gh`. See `docs/agents/issue-tracker.md`.

### Triage labels

Default five canonical labels (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`); never attach them to `wayfinder:*` issues. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.
