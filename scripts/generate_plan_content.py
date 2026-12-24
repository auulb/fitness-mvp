#!/usr/bin/env python3
"""生成 16 套内置训练计划种子 JSON（规格 7.1：4 Free + 12 PRO，不设置 Max 专属预制模板）。"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
EXERCISES = json.loads((ROOT / "core/database/src/main/assets/seed/exercises.json").read_text())
EX_BY_ID = {e["id"]: e for e in EXERCISES}


def items(exercise_ids):
    result = []
    for eid in exercise_ids:
        e = EX_BY_ID[eid]
        result.append({
            "exercise_id": eid,
            "sets": e["default_sets"],
            "reps": e["default_reps"],
            "rest_seconds": e["rest_seconds"],
        })
    return result


def plan(pid, slug, name, goal, location, difficulty, weeks, freq, minutes, audience, tier, days):
    return {
        "id": pid,
        "slug": slug,
        "name": name,
        "goal": goal,
        "location": location,
        "difficulty": difficulty,
        "duration_weeks": weeks,
        "sessions_per_week": freq,
        "estimated_minutes": minutes,
        "target_audience": audience,
        "required_tier": tier,
        "days": [
            {"day_index": i + 1, "title": title, "exercises": items(ids)}
            for i, (title, ids) in enumerate(days)
        ],
    }


PLANS = [
    plan(1, "beginner-fat-loss", "新手全身燃脂", "减脂", "居家无器械", "新手", 4, 3, 35,
         "零基础、希望在家减脂的上班族与新手",
         "FREE", [
             ("Day 1 · 全身燃脂激活", [1, 4, 19, 39, 27]),
             ("Day 2 · 下肢与核心", [7, 31, 10, 15, 33]),
             ("Day 3 · 全身循环巩固", [37, 16, 19, 21, 39]),
         ]),
    plan(2, "bodyweight-muscle", "新手徒手增肌入门", "增肌", "居家无器械", "新手", 4, 3, 40,
         "无器械条件、想打好增肌基础的初学者",
         "FREE", [
             ("Day 1 · 推与胸肩基础", [4, 16, 5, 12, 3]),
             ("Day 2 · 拉与背臂基础", [14, 20, 6, 26, 27]),
             ("Day 3 · 下肢与核心力量", [1, 7, 19, 13, 33]),
         ]),
    plan(3, "office-stretch", "办公室肩颈拉伸", "拉伸", "居家无器械", "新手", 2, 4, 20,
         "久坐伏案、肩颈紧张需要放松的办公人群",
         "FREE", [
             ("Day 1 · 肩颈舒缓放松", [17, 20, 18, 33, 27]),
             ("Day 2 · 肩背舒展激活", [20, 17, 33, 18, 9]),
         ]),
    plan(4, "home-core-wakeup", "居家核心唤醒", "塑形", "居家无器械", "新手", 2, 4, 25,
         "核心力量薄弱、想改善体态与腰腹线条的人群",
         "FREE", [
             ("Day 1 · 核心唤醒基础", [3, 15, 27, 19, 33]),
             ("Day 2 · 深层稳定进阶", [21, 9, 33, 39, 3]),
         ]),
    plan(5, "push-pull-legs", "三分化推拉腿", "增肌", "健身房", "进阶", 8, 3, 60,
         "有器械基础、追求系统化增肌的进阶训练者",
         "PRO", [
             ("Day 1 · 推（胸肩三头）", [52, 58, 47, 64, 54]),
             ("Day 2 · 拉（背二头）", [66, 56, 62, 48, 60]),
             ("Day 3 · 腿（下肢整体）", [75, 77, 79, 80, 76]),
         ]),
    plan(6, "five-split-muscle", "五分化增肌", "增肌", "健身房", "进阶", 8, 5, 65,
         "每周可训练 5 次、希望单部位强化增肌的进阶者",
         "PRO", [
             ("Day 1 · 胸部厚度与宽度", [52, 58, 64, 68, 46]),
             ("Day 2 · 背部宽度与厚度", [66, 56, 62, 73, 70]),
             ("Day 3 · 肩部立体塑造", [47, 59, 53, 41, 35]),
             ("Day 4 · 腿部力量围度", [75, 79, 80, 65, 71]),
             ("Day 5 · 手臂精准强化", [48, 60, 54, 42, 24]),
         ]),
    plan(7, "dumbbell-full-body", "哑铃全身循环", "增肌", "居家哑铃", "新手", 6, 4, 40,
         "家中有哑铃、希望高效全身增肌塑形的新手",
         "PRO", [
             ("Day 1 · 哑铃推胸与核心", [28, 34, 23, 24, 27]),
             ("Day 2 · 哑铃下肢与划船", [61, 65, 32, 38, 15]),
             ("Day 3 · 上肢推拉循环", [40, 32, 29, 30, 33]),
             ("Day 4 · 臀腿与肩部循环", [61, 72, 23, 35, 21]),
         ]),
    plan(8, "low-impact-hiit", "减脂 HIIT 低冲击版", "减脂", "居家无器械", "新手", 4, 4, 30,
         "大体重基数或膝踝敏感、需要低冲击燃脂的人群",
         "PRO", [
             ("Day 1 · 低冲击全身热身燃脂", [39, 1, 10, 19, 33]),
             ("Day 2 · 稳态下肢与核心", [49, 31, 16, 27, 21]),
             ("Day 3 · 低冲击心肺循环", [39, 37, 19, 3, 27]),
         ]),
    plan(9, "posture-round-shoulder", "体态改善圆肩驼背专项", "塑形", "健身房", "新手", 8, 3, 45,
         "长期伏案导致圆肩驼背、头前伸的体态矫正人群",
         "PRO", [
             ("Day 1 · 上背激活与肩袖稳定", [62, 53, 73, 20, 17]),
             ("Day 2 · 后束强化与肩胛控制", [44, 32, 41, 18, 27]),
             ("Day 3 · 拉力平衡与姿态巩固", [56, 53, 23, 33, 9]),
         ]),
    plan(10, "glute-leg-sculpt", "翘臀腿精雕", "塑形", "居家哑铃", "进阶", 6, 4, 45,
         "希望重点提升臀线、紧致腿部线条的训练者",
         "PRO", [
             ("Day 1 · 臀部主导激活", [72, 65, 69, 19, 27]),
             ("Day 2 · 腿后侧与单腿稳定", [65, 43, 25, 61, 15]),
             ("Day 3 · 臀腿力量塑形", [61, 72, 69, 7, 33]),
         ]),
    plan(11, "gym-machine-intro", "器械入门全身计划", "增肌", "健身房", "新手", 6, 3, 50,
         "首次进入健身房、希望用固定器械安全上手的新手",
         "PRO", [
             ("Day 1 · 器械全身适应 A", [64, 73, 59, 79, 54]),
             ("Day 2 · 器械全身适应 B", [70, 80, 64, 73, 48]),
             ("Day 3 · 器械全身适应 C", [64, 59, 79, 70, 27]),
         ]),
    plan(12, "upper-strength-breakthrough", "进阶上肢力量突破", "增肌", "健身房", "进阶", 8, 4, 55,
         "上肢力量遇到平台期、希望突破推拉力量的训练者",
         "PRO", [
             ("Day 1 · 水平推力量日", [52, 64, 47, 54, 3]),
             ("Day 2 · 水平拉力量日", [66, 56, 62, 48, 60]),
             ("Day 3 · 垂直推与上斜", [47, 58, 59, 53, 42]),
             ("Day 4 · 垂直拉与手臂", [56, 70, 73, 48, 42]),
         ]),
    plan(13, "barbell-big-three", "专项进阶·杠铃三大项突破", "增肌", "健身房", "进阶", 12, 4, 75,
         "有一定训练年限、专注深蹲卧推硬拉力量突破者",
         "PRO", [
             ("Day 1 · 深蹲强度日", [75, 55, 79, 27, 3]),
             ("Day 2 · 卧推强度日", [52, 58, 64, 54, 12]),
             ("Day 3 · 硬拉强度日", [77, 66, 50, 73, 15]),
             ("Day 4 · 推举与弱项补强", [47, 48, 62, 80, 9]),
         ]),
    plan(14, "shoulder-back-sculpt", "专项进阶·肩背体态精雕", "塑形", "健身房", "进阶", 6, 3, 45,
         "追求肩背分离度与挺拔体态的进阶塑形人群",
         "PRO", [
             ("Day 1 · 肩后束与斜方中下束", [53, 44, 41, 62, 29]),
             ("Day 2 · 背部宽度与厚度精雕", [66, 56, 73, 23, 20]),
             ("Day 3 · 肩部中后束强化", [59, 53, 41, 44, 33]),
         ]),
    plan(15, "core-mastery-advanced", "专项进阶·核心控制大师", "塑形", "居家无器械", "进阶", 6, 4, 30,
         "核心基础扎实、追求高阶核心控制力的训练者",
         "PRO", [
             ("Day 1 · 抗伸展与抗屈曲", [57, 45, 3, 33, 19]),
             ("Day 2 · 旋转与侧向稳定", [51, 9, 39, 27, 15]),
             ("Day 3 · 高阶核心循环", [67, 57, 45, 21, 33]),
         ]),
    plan(16, "bodyweight-advanced-muscle", "专项进阶·徒手极限增肌", "增肌", "居家无器械", "进阶", 8, 4, 50,
         "徒手训练老手、希望用高阶变式持续增肌者",
         "PRO", [
             ("Day 1 · 高阶推力训练", [22, 11, 4, 6, 3]),
             ("Day 2 · 高阶拉力训练", [2, 8, 14, 26, 20]),
             ("Day 3 · 单腿力量与稳定", [13, 43, 7, 37, 33]),
             ("Day 4 · 全身徒手极限循环", [22, 2, 13, 12, 39]),
         ]),
]

out = ROOT / "core/database/src/main/assets/seed/plans.json"
out.write_text(json.dumps(PLANS, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(f"wrote {len(PLANS)} plans to {out}")
