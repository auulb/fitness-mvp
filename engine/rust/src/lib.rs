//! T07 Max 自适应计划引擎 Rust 实现（ADR-0002）。
//! 通过 UniFFI 0.33 暴露粗粒度纯函数接口；JSON 序列化在单次 FFI 内完成，
//! 所有入口均以 `catch_unwind` 兜底，绝不将 panic 传播到 Kotlin 调用方。

use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::panic::{catch_unwind, AssertUnwindSafe};

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum EngineError {
    #[error("引擎输入错误: {0}")]
    InvalidInput(String),
    #[error("引擎内部异常: {0}")]
    Internal(String),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum AdaptiveGoal {
    #[serde(rename = "增肌", alias = "MUSCLE_GAIN")]
    MuscleGain,
    #[serde(rename = "减脂", alias = "FAT_LOSS")]
    FatLoss,
    #[serde(rename = "力量", alias = "STRENGTH")]
    Strength,
    #[serde(rename = "塑形", alias = "SHAPE")]
    Shape,
    #[serde(rename = "体能", alias = "ENDURANCE")]
    Endurance,
}

impl AdaptiveGoal {
    fn label(self) -> &'static str {
        match self {
            Self::MuscleGain => "增肌",
            Self::FatLoss => "减脂",
            Self::Strength => "力量",
            Self::Shape => "塑形",
            Self::Endurance => "体能",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ExperienceLevel {
    #[serde(rename = "新手", alias = "BEGINNER")]
    Beginner,
    #[serde(rename = "进阶", alias = "INTERMEDIATE")]
    Intermediate,
}

impl ExperienceLevel {
    fn label(self) -> &'static str {
        match self {
            Self::Beginner => "新手",
            Self::Intermediate => "进阶",
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExerciseSummary {
    pub id: i32,
    pub name_zh: String,
    pub body_part: String,
    pub equipment: String,
    pub difficulty: i32,
    pub default_sets: i32,
    pub default_reps: i32,
    pub rest_seconds: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AdaptivePlanRequest {
    pub goal: AdaptiveGoal,
    pub experience_level: ExperienceLevel,
    pub available_equipment: Vec<String>,
    pub days_per_week: i32,
    pub session_minutes: i32,
    pub exercises: Vec<ExerciseSummary>,
    #[serde(default = "default_weeks")]
    pub weeks: i32,
}

fn default_weeks() -> i32 {
    4
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AdaptivePlan {
    pub weeks: i32,
    pub days_per_week: i32,
    pub goal: AdaptiveGoal,
    pub summary: String,
    pub week_plans: Vec<WeekPlan>,
    #[serde(default)]
    pub adjustment_reason: Option<String>,
    #[serde(default = "default_engine_tag")]
    pub engine_tag: String,
}

fn default_engine_tag() -> String {
    "rust".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WeekPlan {
    pub week_index: i32,
    pub days: Vec<TrainingDayPlan>,
    pub weekly_total_sets: i32,
    pub intensity_multiplier: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TrainingDayPlan {
    pub day_index: i32,
    pub focus_label: String,
    pub exercises: Vec<PlannedExercise>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlannedExercise {
    pub exercise_id: i32,
    pub name_zh: String,
    pub sets: i32,
    pub reps: i32,
    pub rest_seconds: i32,
    pub rpe: f64,
    #[serde(default)]
    pub equipment: String,
    #[serde(default)]
    pub body_part: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WeekCompletionSummary {
    pub week_index: i32,
    pub completion_rate: f64,
    pub average_rpe: f64,
}

struct SplitMix64(u64);

impl SplitMix64 {
    fn next_u64(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9E3779B97F4A7C15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58476D1CE4E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D049BB133111EB);
        z ^ (z >> 31)
    }

    fn next_index(&mut self, bound: usize) -> usize {
        (((self.next_u64() >> 1) % (bound as u64))) as usize
    }
}

pub fn generate_plan_impl(request: &AdaptivePlanRequest, seed: i64) -> Result<AdaptivePlan, EngineError> {
    let candidates = validate_and_filter(request)?;
    let week_plans: Vec<WeekPlan> = (1..=request.weeks)
        .map(|w| build_week(request, &candidates, w, 1.0, 0, seed))
        .collect();
    Ok(AdaptivePlan {
        weeks: request.weeks,
        days_per_week: request.days_per_week,
        goal: request.goal,
        summary: build_summary(request, request.weeks, "初始周期计划"),
        week_plans,
        adjustment_reason: None,
        engine_tag: "rust".to_string(),
    })
}

pub fn adjust_next_week_impl(
    request: &AdaptivePlanRequest,
    last_week: &WeekCompletionSummary,
    current_plan: &AdaptivePlan,
    seed: i64,
) -> Result<AdaptivePlan, EngineError> {
    let candidates = validate_and_filter(request)?;
    if !last_week.completion_rate.is_finite() || !(0.0..=1.0).contains(&last_week.completion_rate) {
        return Err(EngineError::InvalidInput(format!(
            "完成率必须在 0.0 到 1.0 之间，当前为 {}",
            last_week.completion_rate
        )));
    }
    if !last_week.average_rpe.is_finite() || !(0.0..=10.0).contains(&last_week.average_rpe) {
        return Err(EngineError::InvalidInput(format!(
            "主观 RPE 必须在 0 到 10 之间，当前为 {}",
            last_week.average_rpe
        )));
    }
    let ref_week = current_plan
        .week_plans
        .iter()
        .find(|w| w.week_index == last_week.week_index)
        .or_else(|| current_plan.week_plans.last())
        .ok_or_else(|| EngineError::InvalidInput("当前计划缺少可调整的训练周数据".to_string()))?;

    let (factor, sets_delta, reason) = if last_week.completion_rate >= 0.9 && last_week.average_rpe <= 7.5 {
        (
            1.05,
            1,
            format!(
                "上周完成率 {}，主观强度 RPE {} 状态良好：下周强度上调 5%，组数适度递增",
                format_percent(last_week.completion_rate),
                format_rpe(last_week.average_rpe)
            ),
        )
    } else if last_week.completion_rate < 0.6 || last_week.average_rpe >= 9.0 {
        (
            0.92,
            -1,
            format!(
                "上周完成率 {} 或疲劳度偏高（RPE {}）：下周强度下调 8%，减少组数促进恢复",
                format_percent(last_week.completion_rate),
                format_rpe(last_week.average_rpe)
            ),
        )
    } else {
        (
            1.0,
            0,
            format!(
                "上周完成率 {}，RPE {} 负荷适中：维持当前强度与训练容量",
                format_percent(last_week.completion_rate),
                format_rpe(last_week.average_rpe)
            ),
        )
    };

    let next_multiplier = round4((ref_week.intensity_multiplier * factor).clamp(0.6, 1.6));
    let start_week = last_week.week_index + 1;
    let end_week = start_week.max(request.weeks);
    let week_plans: Vec<WeekPlan> = (start_week..=end_week)
        .map(|w| build_week(request, &candidates, w, next_multiplier, sets_delta, seed))
        .collect();
    let count = week_plans.len() as i32;
    Ok(AdaptivePlan {
        weeks: count,
        days_per_week: request.days_per_week,
        goal: request.goal,
        summary: build_summary(request, count, "周度动态调训后计划"),
        week_plans,
        adjustment_reason: Some(reason),
        engine_tag: "rust".to_string(),
    })
}

fn validate_and_filter(request: &AdaptivePlanRequest) -> Result<Vec<ExerciseSummary>, EngineError> {
    if !(1..=7).contains(&request.days_per_week) {
        return Err(EngineError::InvalidInput(format!(
            "每周训练天数必须在 1 到 7 天之间，当前为 {}",
            request.days_per_week
        )));
    }
    if request.session_minutes <= 0 {
        return Err(EngineError::InvalidInput(format!(
            "单次训练时长必须大于 0 分钟，当前为 {}",
            request.session_minutes
        )));
    }
    if !(1..=12).contains(&request.weeks) {
        return Err(EngineError::InvalidInput(format!(
            "周期周数必须在 1 到 12 周之间，当前为 {}",
            request.weeks
        )));
    }
    if request.available_equipment.is_empty() {
        return Err(EngineError::InvalidInput("可用器械列表不能为空".to_string()));
    }
    if request.exercises.is_empty() {
        return Err(EngineError::InvalidInput("可用动作库摘要不能为空".to_string()));
    }
    let eq: HashSet<&str> = request.available_equipment.iter().map(|s| s.as_str()).collect();
    let mut seen = HashSet::new();
    let mut candidates: Vec<ExerciseSummary> = request
        .exercises
        .iter()
        .filter(|e| eq.contains(e.equipment.as_str()) && seen.insert(e.id))
        .cloned()
        .collect();
    candidates.sort_by_key(|e| e.id);
    if candidates.is_empty() {
        return Err(EngineError::InvalidInput("所选可用器械下没有可训练动作，请至少补充一类器械".to_string()));
    }
    Ok(candidates)
}

fn build_week(
    request: &AdaptivePlanRequest,
    candidates: &[ExerciseSummary],
    week_index: i32,
    intensity_multiplier: f64,
    sets_delta: i32,
    seed: i64,
) -> WeekPlan {
    let template = split_template(request.days_per_week);
    let budget_seconds = request.session_minutes as i64 * 60;
    let target_count = (request.session_minutes / 12).clamp(3, 6) as usize;

    let mut days = Vec::with_capacity(request.days_per_week as usize);
    for day_index in 1..=request.days_per_week {
        let (focus_label, muscles) = template[((day_index - 1) as usize) % template.len()].clone();
        let chosen = select_exercises_for_day(candidates, &muscles, target_count, seed, day_index);
        let mut planned = Vec::new();
        let mut used_seconds = 0i64;
        for ex in chosen {
            let sets = compute_sets(&ex, request.goal, intensity_multiplier, sets_delta);
            let rest = compute_rest_seconds(&ex, request.goal);
            let est = sets as i64 * (40 + rest as i64);
            if !planned.is_empty() && used_seconds + est > budget_seconds {
                continue;
            }
            used_seconds += est;
            planned.push(PlannedExercise {
                exercise_id: ex.id,
                name_zh: ex.name_zh.clone(),
                sets,
                reps: compute_reps(&ex, request.goal),
                rest_seconds: rest,
                rpe: compute_rpe(&ex, request.goal, request.experience_level, intensity_multiplier),
                equipment: ex.equipment.clone(),
                body_part: ex.body_part.clone(),
            });
        }
        days.push(TrainingDayPlan {
            day_index,
            focus_label: focus_label.to_string(),
            exercises: planned,
        });
    }
    let weekly_total_sets = days.iter().map(|d| d.exercises.iter().map(|e| e.sets).sum::<i32>()).sum();
    WeekPlan {
        week_index,
        days,
        weekly_total_sets,
        intensity_multiplier,
    }
}

fn select_exercises_for_day(
    candidates: &[ExerciseSummary],
    muscle_priority: &[&str],
    target_count: usize,
    seed: i64,
    day_index: i32,
) -> Vec<ExerciseSummary> {
    let mut used: HashSet<i32> = HashSet::new();
    let mut result: Vec<ExerciseSummary> = Vec::new();
    let mut slot: u64 = 0;
    let seed_bits = seed as u64;

    let draw = |pool: &[ExerciseSummary], used: &mut HashSet<i32>, result: &mut Vec<ExerciseSummary>, slot: u64| {
        let fresh: Vec<ExerciseSummary> = pool.iter().filter(|e| !used.contains(&e.id)).cloned().collect();
        let source = if fresh.is_empty() { pool.to_vec() } else { fresh };
        if source.is_empty() {
            return;
        }
        let mix = seed_bits
            ^ (day_index as u64).wrapping_mul(1000003)
            ^ slot.wrapping_mul(7919)
            ^ 0x5DEECE66;
        let mut rng = SplitMix64(mix);
        let picked = source[rng.next_index(source.len())].clone();
        used.insert(picked.id);
        result.push(picked);
    };

    for muscle in muscle_priority {
        if result.len() >= target_count {
            break;
        }
        let bucket: Vec<ExerciseSummary> = candidates.iter().filter(|e| e.body_part == *muscle).cloned().collect();
        if !bucket.is_empty() {
            draw(&bucket, &mut used, &mut result, slot);
        }
        slot += 1;
    }
    if result.len() < target_count {
        let fill_count = target_count.min(candidates.len().max(1)).min(result.len().max(3));
        while result.len() < fill_count {
            let fresh_count = candidates.iter().filter(|e| !used.contains(&e.id)).count();
            if fresh_count == 0 && candidates.len() >= target_count {
                break;
            }
            draw(candidates, &mut used, &mut result, slot);
            slot += 1;
        }
    }
    result
}

fn compute_sets(ex: &ExerciseSummary, goal: AdaptiveGoal, multiplier: f64, delta: i32) -> i32 {
    let base = ex.default_sets.clamp(2, 8) as f64;
    let scaled = (base * multiplier + 0.5).floor() as i32;
    let goal_bonus = if goal == AdaptiveGoal::Strength && (ex.default_sets.clamp(2, 8)) < 5 { 1 } else { 0 };
    (scaled + goal_bonus + delta).clamp(2, 20)
}

fn compute_reps(ex: &ExerciseSummary, goal: AdaptiveGoal) -> i32 {
    match goal {
        AdaptiveGoal::Strength => (((ex.default_reps as f64 * 0.6) + 0.5).floor() as i32).clamp(5, 10),
        AdaptiveGoal::MuscleGain => ex.default_reps.clamp(8, 12),
        AdaptiveGoal::FatLoss => (ex.default_reps + 2).clamp(10, 20),
        AdaptiveGoal::Shape => ex.default_reps.clamp(10, 15),
        AdaptiveGoal::Endurance => (ex.default_reps + 4).clamp(12, 25),
    }
}

fn compute_rest_seconds(ex: &ExerciseSummary, goal: AdaptiveGoal) -> i32 {
    let delta = match goal {
        AdaptiveGoal::Strength => 20,
        AdaptiveGoal::FatLoss => -15,
        _ => 0,
    };
    (ex.rest_seconds + delta).clamp(30, 180)
}

fn compute_rpe(ex: &ExerciseSummary, goal: AdaptiveGoal, exp: ExperienceLevel, multiplier: f64) -> f64 {
    let base = (if exp == ExperienceLevel::Beginner { 6.5 } else { 7.2 })
        + (ex.difficulty - 1) as f64 * 0.2
        + if goal == AdaptiveGoal::Strength { 0.3 } else { 0.0 };
    round1((base * multiplier).clamp(5.0, 9.8))
}

type DaySpec = (&'static str, Vec<&'static str>);

fn split_template(days_per_week: i32) -> Vec<DaySpec> {
    let v: Vec<(&str, Vec<&str>)> = match days_per_week {
        1 => vec![("全身综合", vec!["腿臀", "胸", "背", "肩", "核心", "手臂"])],
        2 => vec![("上肢推拉", vec!["胸", "背", "肩", "手臂"]), ("下肢与核心", vec!["腿臀", "核心"])],
        3 => vec![
            ("推日（胸肩臂）", vec!["胸", "肩", "手臂"]),
            ("拉日（背部手臂）", vec!["背", "手臂"]),
            ("腿臀日", vec!["腿臀", "核心"]),
        ],
        4 => vec![
            ("推日（胸肩臂）", vec!["胸", "肩", "手臂"]),
            ("拉日（背部手臂）", vec!["背", "手臂"]),
            ("下肢腿臀日", vec!["腿臀", "核心"]),
            ("上肢核心强化", vec!["胸", "背", "肩", "核心"]),
        ],
        5 => vec![
            ("胸部与手臂", vec!["胸", "手臂"]),
            ("背部与手臂", vec!["背", "手臂"]),
            ("肩部专项", vec!["肩", "核心"]),
            ("腿臀日", vec!["腿臀", "核心"]),
            ("全身循环", vec!["腿臀", "胸", "背", "核心"]),
        ],
        6 => vec![
            ("推日 A", vec!["胸", "肩", "手臂"]),
            ("拉日 A", vec!["背", "手臂"]),
            ("腿部 A", vec!["腿臀", "核心"]),
            ("推日 B", vec!["胸", "肩", "手臂"]),
            ("拉日 B", vec!["背", "手臂"]),
            ("腿臀与核心 B", vec!["腿臀", "核心"]),
        ],
        _ => vec![
            ("推日 A", vec!["胸", "肩", "手臂"]),
            ("拉日 A", vec!["背", "手臂"]),
            ("腿部 A", vec!["腿臀", "核心"]),
            ("推日 B", vec!["胸", "肩", "手臂"]),
            ("拉日 B", vec!["背", "手臂"]),
            ("腿臀强化", vec!["腿臀", "核心"]),
            ("核心与肩恢复", vec!["核心", "肩"]),
        ],
    };
    v.into_iter().map(|(s, m)| (s, m)).collect()
}

fn build_summary(request: &AdaptivePlanRequest, weeks_count: i32, prefix: &str) -> String {
    format!(
        "{} · {} · 每周 {} 练 · 单次约 {} 分钟 · 共 {} 周（{}）",
        request.goal.label(),
        request.experience_level.label(),
        request.days_per_week,
        request.session_minutes,
        weeks_count,
        prefix
    )
}

fn format_percent(rate: f64) -> String {
    format!("{}%", (rate * 100.0 + 0.5).floor() as i64)
}

fn format_rpe(rpe: f64) -> String {
    let tenths = (rpe * 10.0 + 0.5).floor() as i64;
    format!("{}.{}", tenths / 10, tenths % 10)
}

fn round4(v: f64) -> f64 {
    (v * 10000.0 + 0.5).floor() / 10000.0
}

fn round1(v: f64) -> f64 {
    (v * 10.0 + 0.5).floor() / 10.0
}

fn map_panic<T>(res: std::thread::Result<Result<T, EngineError>>) -> Result<T, EngineError> {
    match res {
        Ok(inner) => inner,
        Err(_) => Err(EngineError::Internal("Rust 引擎内部计算已安全中止，请稍后重试".to_string())),
    }
}

/// UniFFI 粗粒度接口：一次 JSON 请求进、一次 JSON 计划出，避免逐动作跨边界拷贝。
#[uniffi::export]
pub fn generate_plan(request_json: String, seed: i64) -> Result<String, EngineError> {
    map_panic(catch_unwind(AssertUnwindSafe(|| {
        let req: AdaptivePlanRequest = serde_json::from_str(&request_json)
            .map_err(|e| EngineError::InvalidInput(format!("请求参数解析失败: {e}")))?;
        let plan = generate_plan_impl(&req, seed)?;
        serde_json::to_string(&plan).map_err(|e| EngineError::Internal(format!("结果序列化失败: {e}")))
    })))
}

#[uniffi::export]
pub fn adjust_next_week(
    request_json: String,
    last_week_json: String,
    current_plan_json: String,
    seed: i64,
) -> Result<String, EngineError> {
    map_panic(catch_unwind(AssertUnwindSafe(|| {
        let req: AdaptivePlanRequest = serde_json::from_str(&request_json)
            .map_err(|e| EngineError::InvalidInput(format!("请求参数解析失败: {e}")))?;
        let last_week: WeekCompletionSummary = serde_json::from_str(&last_week_json)
            .map_err(|e| EngineError::InvalidInput(format!("周反馈参数解析失败: {e}")))?;
        let current_plan: AdaptivePlan = serde_json::from_str(&current_plan_json)
            .map_err(|e| EngineError::InvalidInput(format!("当前计划解析失败: {e}")))?;
        let plan = adjust_next_week_impl(&req, &last_week, &current_plan, seed)?;
        serde_json::to_string(&plan).map_err(|e| EngineError::Internal(format!("结果序列化失败: {e}")))
    })))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_request(days: i32, equipment: Vec<&str>) -> AdaptivePlanRequest {
        let mut exercises = Vec::new();
        let parts = ["胸", "背", "肩", "腿臀", "手臂", "核心"];
        let eqs = ["徒手", "哑铃", "器械"];
        let mut id = 1;
        for p in parts {
            for e in eqs {
                for n in 0..3 {
                    exercises.push(ExerciseSummary {
                        id,
                        name_zh: format!("{e}{p}动作{n}"),
                        body_part: p.to_string(),
                        equipment: e.to_string(),
                        difficulty: (n % 3) + 1,
                        default_sets: 3,
                        default_reps: 10 + n,
                        rest_seconds: 60,
                    });
                    id += 1;
                }
            }
        }
        AdaptivePlanRequest {
            goal: AdaptiveGoal::MuscleGain,
            experience_level: ExperienceLevel::Beginner,
            available_equipment: equipment.into_iter().map(String::from).collect(),
            days_per_week: days,
            session_minutes: 60,
            exercises,
            weeks: 4,
        }
    }

    #[test]
    fn deterministic_seed_and_hard_constraints() {
        for days in 1..=7 {
            let req = sample_request(days, vec!["徒手", "哑铃"]);
            let a = generate_plan_impl(&req, 42).unwrap();
            let b = generate_plan_impl(&req, 42).unwrap();
            assert_eq!(a.summary, b.summary);
            assert_eq!(a.week_plans.len(), 4);
            for w in &a.week_plans {
                assert_eq!(w.days.len(), days as usize);
                for d in &w.days {
                    assert!(!d.exercises.is_empty());
                    for pe in &d.exercises {
                        assert!(pe.equipment == "徒手" || pe.equipment == "哑铃");
                        assert!((2..=20).contains(&pe.sets));
                    }
                }
            }
        }
    }

    #[test]
    fn ffi_json_roundtrip_and_invalid_input_errors() {
        let req = sample_request(4, vec!["徒手", "哑铃"]);
        let json = serde_json::to_string(&req).unwrap();
        let out1 = generate_plan(json.clone(), 7).unwrap();
        let out2 = generate_plan(json.clone(), 7).unwrap();
        assert_eq!(out1, out2);

        let mut bad = req.clone();
        bad.days_per_week = 0;
        let err = generate_plan(serde_json::to_string(&bad).unwrap(), 7).unwrap_err();
        assert!(matches!(err, EngineError::InvalidInput(_)));
        let bad_json = "{\"daysPerWeek\":-1}".to_string();
        assert!(generate_plan(bad_json, 7).is_err());
        assert!(generate_plan("not-json".to_string(), 7).is_err());
    }

    #[test]
    fn weekly_adjustment_up_down_hold_rules() {
        let req = sample_request(4, vec!["徒手", "哑铃"]);
        let plan = generate_plan_impl(&req, 5).unwrap();
        let base = &plan.week_plans[0];
        let up = adjust_next_week_impl(
            &req,
            &WeekCompletionSummary { week_index: 1, completion_rate: 1.0, average_rpe: 6.5 },
            &plan,
            5,
        )
        .unwrap();
        assert_eq!(up.week_plans[0].week_index, 2);
        assert!(up.week_plans[0].weekly_total_sets > base.weekly_total_sets);
        assert!(up.week_plans[0].intensity_multiplier > base.intensity_multiplier);

        let down = adjust_next_week_impl(
            &req,
            &WeekCompletionSummary { week_index: 1, completion_rate: 0.4, average_rpe: 7.0 },
            &plan,
            5,
        )
        .unwrap();
        assert!(down.week_plans[0].weekly_total_sets < base.weekly_total_sets);
        assert!(down.week_plans[0].intensity_multiplier >= 0.6);
        assert!(down.week_plans[0].days.iter().flat_map(|d| &d.exercises).all(|e| e.sets >= 2));

        let hold = adjust_next_week_impl(
            &req,
            &WeekCompletionSummary { week_index: 1, completion_rate: 0.8, average_rpe: 8.0 },
            &plan,
            5,
        )
        .unwrap();
        assert!((hold.week_plans[0].intensity_multiplier - base.intensity_multiplier).abs() < 1e-9);
        assert_eq!(hold.week_plans[0].weekly_total_sets, base.weekly_total_sets);
    }

    #[test]
    fn panic_boundary_converts_to_engine_error() {
        // 通过 FFI 入口传入会导致内部错误的输入，应返回 Err 而非 panic
        let res = catch_unwind(|| generate_plan("{}".to_string(), 0));
        assert!(res.is_ok());
        assert!(res.unwrap().is_err());
    }
}
