use std::time::Instant;
use fitness_engine_rust::{generate_plan_impl, adjust_next_week_impl, AdaptiveGoal, AdaptivePlanRequest, ExerciseSummary, ExperienceLevel, WeekCompletionSummary};

fn main() {
    let parts = ["胸", "背", "肩", "腿臀", "手臂", "核心"];
    let eqs = ["徒手", "哑铃", "器械"];
    let mut exercises = Vec::new();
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
    let req = AdaptivePlanRequest {
        goal: AdaptiveGoal::MuscleGain,
        experience_level: ExperienceLevel::Beginner,
        available_equipment: vec!["徒手".into(), "哑铃".into(), "器械".into()],
        days_per_week: 4,
        session_minutes: 60,
        exercises,
        weeks: 4,
    };
    for _ in 0..50 {
        let p = generate_plan_impl(&req, 2026).unwrap();
        let _ = adjust_next_week_impl(&req, &WeekCompletionSummary { week_index: 1, completion_rate: 0.92, average_rpe: 7.0 }, &p, 2026);
    }
    let mut gen_us = Vec::new();
    let mut comb_us = Vec::new();
    for _ in 0..600 {
        let t0 = Instant::now();
        let p = generate_plan_impl(&req, 2026).unwrap();
        gen_us.push(t0.elapsed().as_secs_f64() * 1000.0);
        let t1 = Instant::now();
        let p2 = generate_plan_impl(&req, 2026).unwrap();
        let _ = adjust_next_week_impl(&req, &WeekCompletionSummary { week_index: 1, completion_rate: 0.92, average_rpe: 7.0 }, &p2, 2026);
        comb_us.push(t1.elapsed().as_secs_f64() * 1000.0);
        drop(p);
    }
    gen_us.sort_by(|a, b| a.partial_cmp(b).unwrap());
    comb_us.sort_by(|a, b| a.partial_cmp(b).unwrap());
    let mean = |v: &[f64]| v.iter().sum::<f64>() / v.len() as f64;
    println!(
        "Rust native release (no FFI): generate mean={:.4}ms p95={:.4}ms | generate+adjust mean={:.4}ms p95={:.4}ms",
        mean(&gen_us), gen_us[570], mean(&comb_us), comb_us[570]
    );
}
