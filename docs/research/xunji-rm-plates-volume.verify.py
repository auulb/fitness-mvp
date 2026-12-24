#!/usr/bin/env python3
"""Clean-room pure-Python reference for Xunji RM / barbell plates / volume / PR rules.

Self-authored from behavioral specification only (no original source copied).
Standard library only. Used both for differential testing against offline JS module
evaluation and as executable documentation of expected unit-test vectors.
"""
from __future__ import annotations

import math
import re
from collections import Counter
from decimal import Decimal, ROUND_HALF_UP
from typing import Any, Optional

# ---------------------------------------------------------------------------
# JavaScript numeric semantics helpers (JS Number is IEEE-754 binary64)
# ---------------------------------------------------------------------------

_NUM_PREFIX = re.compile(r"^[\s]*[+-]?(?:Infinity|(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)")


def js_parse_float(value: Any) -> float:
    """Approximate JS parseFloat for str/int/float/None inputs."""
    if value is None:
        return math.nan
    if isinstance(value, bool):
        return math.nan
    if isinstance(value, (int, float)):
        return float(value)
    s = str(value)
    if s.strip() == "Infinity" or s.strip() == "+Infinity":
        return math.inf
    if s.strip() == "-Infinity":
        return -math.inf
    m = _NUM_PREFIX.match(s)
    if not m:
        return math.nan
    try:
        return float(m.group(0))
    except ValueError:
        return math.nan


def js_to_fixed(value: float, digits: int) -> str:
    """JS Number.prototype.toFixed for finite values (plus NaN/Infinity strings)."""
    if math.isnan(value):
        return "NaN"
    if math.isinf(value):
        return "Infinity" if value > 0 else "-Infinity"
    # Decimal.from_float captures exact binary64 value; ROUND_HALF_UP matches ECMAScript.
    q = Decimal(1).scaleb(-digits)
    return format(Decimal.from_float(value).quantize(q, rounding=ROUND_HALF_UP), "f")


def js_round(x: float) -> float:
    """JS Math.round: half toward +infinity."""
    if not math.isfinite(x) or x == 0:
        return x
    return math.floor(x + 0.5)


def js_math_max(a: float, b: float) -> float:
    if math.isnan(a) or math.isnan(b):
        return math.nan
    return max(a, b)


def js_num_str(x: Any) -> str:
    f = float(x)
    if math.isnan(f):
        return "NaN"
    if math.isinf(f):
        return "Infinity" if f > 0 else "-Infinity"
    if f == math.trunc(f):
        return str(int(f))
    return repr(f)


def nonneg_finite(value: Any) -> float:
    v = js_parse_float(value)
    if not math.isfinite(v) or v < 0:
        return 0.0
    return v


def round1(value: float) -> float:
    """Volume rounding: round to 1 decimal, then toFixed(1), then parseFloat."""
    inner = js_round(10.0 * js_parse_float(value)) / 10.0
    return js_parse_float(js_to_fixed(inner, 1))


# ---------------------------------------------------------------------------
# 1) RM / 1RM prediction
# ---------------------------------------------------------------------------

FORMULA_NAMES = [
    "NSCA_Baechle", "Brzycki", "Epley", "Lander",
    "Lombardi", "Mayhew", "O'Conner", "Wathan",
]

PCT_TABLE = [
    (100, 1), (95, 2), (93, 3), (90, 4), (87, 5), (85, 6), (83, 7), (80, 8),
    (77, 9), (75, 10), (73, 11), (70, 12), (68, 13), (65, 14), (63, 15),
    (60, 16), (58, 17), (55, 18), (53, 19), (50, 20), (48, 22), (45, 25), (42, 30),
]


def _safe_div(num: float, den: float) -> float:
    if math.isnan(num) or math.isnan(den):
        return math.nan
    if den == 0.0:
        if num == 0.0:
            return math.nan
        sign = math.copysign(1.0, num) * math.copysign(1.0, den)
        return math.copysign(math.inf, sign)
    return num / den


def calc_rm_formula(name: str, w_raw: Any, n_raw: Any) -> Optional[str]:
    """Return exact UI string per formula, or None for JS null (NaN result)."""
    w = js_parse_float(w_raw)
    n = js_parse_float(n_raw)
    if name == "NSCA_Baechle":
        if n == 1:
            return js_to_fixed(w, 2)
        l = w * (1.0 + 0.0333 * n) if n <= 10 else _safe_div(100.0 * w, 48.8 + 53.8 * math.exp(-0.075 * n))
        res = js_math_max(w, l)
        return js_to_fixed(res, 2)
    if name == "Brzycki":
        l = w * _safe_div(36.0, 37.0 - n)
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    if name == "Epley":
        l = w * (1.0 + 0.0333 * n)
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    if name == "Lander":
        l = _safe_div(100.0 * w, 101.3 - 2.67123 * n)
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    if name == "Lombardi":
        try:
            l = w * math.pow(n, 0.1)
        except (ValueError, OverflowError):
            l = math.nan if n < 0 else math.inf
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    if name == "Mayhew":
        l = _safe_div(100.0 * w, 52.2 + 41.9 * math.exp(-0.055 * n))
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    if name == "O'Conner":
        l = w * (1.0 + 0.025 * n)
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    if name == "Wathan":
        l = _safe_div(100.0 * w, 48.8 + 53.8 * math.exp(-0.075 * n))
        return None if math.isnan(l) else js_to_fixed(js_math_max(w, l), 2)
    raise KeyError(name)


def predict_one_rm(weight_input: Any, reps_input: Any) -> Optional[dict[str, Any]]:
    """Page-level blended prediction + 23-row percentage table (module 6552).

    Returns None when JS `if (c && s)` gate fails (i.e. weight/reps is 0 or NaN).
    """
    c, s = js_parse_float(weight_input), js_parse_float(reps_input)
    if math.isnan(c) or math.isnan(s) or c == 0 or s == 0:
        return None
    per_formula = {name: calc_rm_formula(name, c, s) for name in FORMULA_NAMES}
    u = js_parse_float(per_formula["NSCA_Baechle"])
    vals = []
    for name in FORMULA_NAMES:
        v = js_parse_float(per_formula[name])  # parseFloat(null) -> NaN, filtered below
        if not math.isnan(v):
            vals.append(v)
    mean = (sum(vals) / len(vals)) if vals else math.nan
    h = 0.99 * (0.7 * u + 0.3 * mean)
    one_rm_str = js_to_fixed(js_math_max(c, h), 2)
    base = js_parse_float(one_rm_str)
    pcts = [
        {"percentage": p, "reps": r, "weight": js_to_fixed(base * p / 100.0, 1)}
        for p, r in PCT_TABLE
    ]
    return {"oneRM": one_rm_str, "formulas": per_formula, "percentages": pcts}


def simple_epley_one_rm(w_raw: Any, reps_raw: Any) -> Any:
    """Module 4106 `oneRM`: Epley w*(1+0.0333*reps), toFixed(1), falsy -> number 0."""
    v = js_parse_float(w_raw) * (1.0 + 0.0333 * js_parse_float(reps_raw))
    return js_to_fixed(v, 1) if (v != 0 and not math.isnan(v)) else 0


# ---------------------------------------------------------------------------
# 2) Barbell / dumbbell plate setup
# ---------------------------------------------------------------------------

PLATE_STD_KG = [0.5, 1, 1.25, 2.5, 5, 10, 15, 20, 25]
PLATE_STD_LBS = [2.5, 5, 10, 25, 35, 45]


def default_raw_plates(unit: str) -> list[float]:
    """Default owned-plate multiset (unit counts before dividing by sleeveCount)."""
    if unit == "lbs":
        spec = [(2.5, 4), (5, 4), (10, 4), (25, 4), (35, 4), (45, 8)]
    else:
        spec = [(0.5, 2), (1.25, 4), (2.5, 4), (5, 4), (10, 4), (20, 8)]
    return [w for w, cnt in spec for _ in range(cnt)]


def normalize_equipment_type(equipment_type: Optional[str]) -> str:
    return "dumbbell" if equipment_type in ("dumbbell", "dumbell") else "barbell"


def sleeve_count(equipment_type: Optional[str]) -> int:
    return 4 if normalize_equipment_type(equipment_type) == "dumbbell" else 2


def convert_bar_weight_to_unit(bar_weight: Any, bar_unit: str, unit: str) -> float:
    o = js_parse_float(bar_weight)
    if not math.isfinite(o):
        return 0.0
    if unit == "kg" and bar_unit == "lbs":
        return 0.4532 * o
    if unit == "lbs" and bar_unit == "kg":
        return o / 0.4532
    return o


def _histogram(plates: list[float]) -> dict[float, int]:
    out: dict[float, int] = {}
    for p in plates:
        v = js_parse_float(p)
        if math.isfinite(v) and v > 0:
            out[v] = out.get(v, 0) + 1
    return out


def create_usable_plates(raw_plates: list[Any], equipment_type: str) -> list[float]:
    """Divide owned inventory count per denomination by sleeveCount, sort descending."""
    hist = _histogram(raw_plates)
    sc = sleeve_count(equipment_type)
    usable: list[float] = []
    # JS Object.keys on integer-index-like keys orders numeric keys ascending; here floats
    # like 1.25 are non-index strings (insertion order), integer-valued keys like "20" come first.
    # Only the multiset matters for createSubsets, which re-sorts descending.
    for w, cnt in hist.items():
        usable.extend([w] * (cnt // sc))
    usable.sort(reverse=True)
    return usable


def _decimal_places(x: float) -> int:
    s = js_num_str(x)
    return len(s.split(".")[1]) if "." in s else 0


def create_subsets(plates: Optional[list[Any]], target: Any) -> list[float]:
    """Bounded 0/1 subset-sum per side: max sum <= target, tie -> fewest plates.

    Returns selected per-side plate weights sorted descending (order of item processing).
    """
    t_raw = plates or []
    u: list[float] = []
    t_num = target if isinstance(target, (int, float)) and not isinstance(target, bool) else js_parse_float(target)
    for p in t_raw:
        v = js_parse_float(p)
        # In JS filter uses `t <= n` with numeric coercion of n
        if math.isfinite(v) and v > 0 and v <= t_num:
            u.append(v)
    u.sort(reverse=True)
    if not math.isfinite(t_num) or t_num <= 0 or not u:
        return []
    c = max([_decimal_places(t_num)] + [_decimal_places(v) for v in u])
    f = 10 ** min(c, 3)
    s_target = int(js_round(t_num * f))
    scaled_items = [(v, int(js_round(v * f))) for v in u]

    best: dict[int, list[float]] = {0: []}
    for orig, scaled in scaled_items:
        nxt = dict(best)
        for cur_sum, cur_list in best.items():
            new_sum = cur_sum + scaled
            if new_sum <= s_target:
                cand = cur_list + [orig]
                existing = nxt.get(new_sum)
                if existing is None or len(cand) < len(existing):
                    nxt[new_sum] = cand
        best = nxt
    v_max = max(best.keys())
    return list(best.get(v_max, []))


def _std_denoms(unit: str) -> list[float]:
    return PLATE_STD_LBS if unit == "lbs" else PLATE_STD_KG


def _candidate_pool(per_side_target: float, unit: str) -> list[float]:
    pool: list[float] = []
    for den in _std_denoms(unit):
        if den <= per_side_target:
            pool.extend([den] * min(20, math.ceil(per_side_target / den)))
    return pool


def calculate_suggested_plates(target_weight: float, plates: list[Any], unit: str, equipment_type: str) -> list[dict[str, float]]:
    """Compute up to 3 suggested extra plates {weight, count} sorted ascending by weight."""
    if not math.isfinite(target_weight) or target_weight <= 0:
        return []
    sc = sleeve_count(equipment_type)
    owned_hist = _histogram(plates)
    best_std = create_subsets(_candidate_pool(target_weight, unit), target_weight)
    need_hist = _histogram(best_std)
    deficits: list[dict[str, float]] = []
    for w in need_hist:
        need_total = need_hist[w] * sc
        owned = owned_hist.get(w, 0)
        missing = max(0, need_total - owned)
        if missing > 0:
            deficits.append({"weight": float(w), "count": missing})
    deficits.sort(key=lambda d: d["weight"])
    if deficits:
        return deficits[:3]
    fallback: list[dict[str, float]] = []
    for den in _std_denoms(unit):
        if den <= target_weight:
            owned = owned_hist.get(den, 0)
            missing = max(0, sc - owned)
            if missing > 0:
                fallback.append({"weight": den, "count": missing})
    return fallback[:3]


def calculate_plate_setup(
    move_weight: Any, bar_weight: Any, plates: list[Any], unit: str,
    equipment_type: str = "barbell", bar_unit: Optional[str] = None,
) -> dict[str, Any]:
    """Full plate-setup state (module 5037 + modal barExceedsWeight from 5034)."""
    m_w = js_parse_float(move_weight)
    b_w = js_parse_float(bar_weight)
    h = m_w if math.isfinite(m_w) else 0.0
    p = b_w if math.isfinite(b_w) else 0.0
    t = max(0.0, (h - p) / 2.0)
    usable = create_usable_plates(plates, equipment_type)
    chosen = create_subsets(usable, t)
    side_sum = sum(chosen)
    actual = 2.0 * side_sum + p
    cannot = abs(side_sum - t) > 0.01
    suggested = calculate_suggested_plates(t, plates, unit, equipment_type) if cannot else []
    raw_bar = convert_bar_weight_to_unit(bar_weight, bar_unit or unit, unit)
    bar_exceeds = raw_bar > js_parse_float(move_weight)
    return {
        "targetWeight": t, "plateAry": chosen, "actualWeight": actual,
        "cannotMakeWeight": cannot, "suggestedPlates": suggested,
        "barExceedsWeight": bar_exceeds,
    }


# ---------------------------------------------------------------------------
# 3) Set / movement / workout volume
# ---------------------------------------------------------------------------

def _resolve_part_type(move: dict[str, Any], all_map: dict[str, Any], movement_map: dict[str, Any]) -> Any:
    p = move.get("type")
    if not p:
        p = movement_map.get(move.get("key"))
    if not p:
        p = all_map.get(move.get("key"))
    if p or move.get("key") != "this-is-cardio":
        return p
    return "有氧"


def cal_set_volume(args: dict[str, Any]) -> float:
    """Per-set volume including nested drop-set entries (module 4106 `Calulator`)."""
    move = args.get("move")
    if move and move.get("cardio"):
        return 0.0
    reps, weight, unit, typ, exetype = (
        args.get("reps"), args.get("weight"), args.get("unit"),
        args.get("type"), args.get("exetype"),
    )
    left_w = args.get("left_weight", 0)
    k = 1.0 if unit == "kg" else 0.4532
    if typ == "自重" or exetype == "times":
        k = 1.0
    if typ == "有氧":
        k = 0.0
    r_val = nonneg_finite(reps)
    w_val = nonneg_finite(weight)
    if move and move.get("singleSide") is True:
        w_val += nonneg_finite(left_w)
    if exetype == "plus_weight":
        if move is None:
            raise ValueError("plus_weight requires move object (JS reads c.currentWeight unguarded)")
        cur_w = move.get("currentWeight")
        w_val = nonneg_finite(cur_w) + nonneg_finite(weight)
    w_val = nonneg_finite(w_val)
    e = round1(r_val * w_val * k)
    for child in args.get("dropset") or []:
        cr = nonneg_finite(child.get("reps"))
        cw = nonneg_finite(child.get("weight"))
        if move and move.get("singleSide") is True:
            cw += nonneg_finite(child.get("left_weight"))
        ck = k
        if typ == "自重":
            cw = 1.0
            ck = 1.0
        cw = nonneg_finite(cw)
        cu = round1(cr * cw * ck)
        if cu != 0 and not math.isnan(cu):
            e += cu
    return round1(e if (e != 0 and not math.isnan(e)) else 0.0)


def _f_const(_move: dict[str, Any]) -> float:
    # Source writes `0 * ("lbs"===barUnit ? .4532 : 1)` which is identically 0.
    return 0.0


def _is_warmup_set(s: dict[str, Any]) -> bool:
    return s.get("setType") == "热"


def caculate_one_move_volume(move: Optional[dict[str, Any]], movement_map: Optional[dict[str, Any]] = None) -> float:
    movement_map = movement_map or {}
    if not move:
        return 0.0
    exetype = move.get("exetype") or "weight"
    u = 0.0
    f = _f_const(move)
    if move.get("moves") is not None:
        moves = move["moves"]
        done_map = move.get("doneMap") or {}
        warm_map = move.get("SuperSetWarmUpMap") or {}
        for idx, group in enumerate(moves):
            if done_map.get(str(idx), done_map.get(idx)) and not warm_map.get(str(idx), warm_map.get(idx)) is True:
                for item in group:
                    mult = 2 if item.get("oneSide") else 1
                    ss = item.get("sets") or {}
                    typ = item.get("cate") or movement_map.get(item.get("key"))
                    u += cal_set_volume({
                        "reps": ss.get("reps"), "weight": f + js_parse_float(ss.get("weight")),
                        "unit": ss.get("unit"), "type": typ,
                    }) * mult
        return round1(u if u else 0.0)
    sets = move.get("sets") or []
    for s in sets:
        if not _is_warmup_set(s) and s.get("done"):
            cur = move.get("currentWeight")
            if s.get("unit") == "lbs":
                cur = js_parse_float(cur) / 0.4532
            w_val = js_parse_float(cur) - js_parse_float(s.get("weight")) if exetype == "help" else s.get("weight")
            u += cal_set_volume({
                "reps": s.get("reps"), "weight": f + js_parse_float(w_val), "unit": s.get("unit"),
                "type": move.get("type"), "dropset": s.get("dropset"), "exetype": exetype,
                "move": move, "left_weight": s.get("left_weight", 0),
            })
    if move.get("oneSide"):
        u *= 2
    return round1(u)


def caculate_volume(
    movements: list[dict[str, Any]], include_unfinished: bool = False,
    filter_key: Any = None, all_move: Optional[list[dict[str, Any]]] = None,
    movement_map: Optional[dict[str, Any]] = None,
) -> dict[str, Any]:
    movement_map = movement_map or {}
    all_move = all_move or []
    w: dict[Any, Any] = {}
    for item in all_move:
        t = item.get("type")
        if not isinstance(t, list):
            w[item.get("id")] = t
    v = 0.0
    c: dict[str, float] = {}
    h: dict[str, int] = {}
    y = 0
    m_done = 0
    for t in movements:
        if not t:
            continue
        p = t.get("exetype") or "weight"  # GetMoveInfo exetype; tests provide exetype explicitly
        f = _f_const(t)
        if filter_key is None or str(filter_key) == str(t.get("key")):
            k = _resolve_part_type(t, w, movement_map)
            ks = str(k) if k is not None else "undefined"
            if t.get("key") == "this-is-cardio" and not t.get("sets") and not t.get("moves"):
                y += 1
                m_done += 1
                h[ks] = h.get(ks, 0) + 1
                c.setdefault(ks, 0.0)
                continue
            if t.get("sets") is not None:
                y += len(t["sets"])
                for n in t["sets"]:
                    done = bool(n.get("done"))
                    if ks in h and h[ks] >= 0:
                        if not _is_warmup_set(n) and done:
                            h[ks] += 1
                        if not (p not in ("cardio", "record")):
                            if (n.get("time") or 0) > 0:
                                h[ks] += 1
                    else:
                        h[ks] = 0
                    if p in ("cardio", "record") and (n.get("time") or 0) > 0:
                        m_done += 1
                        fk = _resolve_part_type(t, w, movement_map)
                        if fk is not None:
                            c.setdefault(str(fk), 0.0)
                    if (include_unfinished or done) and not _is_warmup_set(n):
                        cur = t.get("currentWeight")
                        if n.get("unit") == "lbs":
                            cur = js_parse_float(cur) / 0.4532
                        eff_w = js_parse_float(cur) - js_parse_float(n.get("weight")) if p == "help" else n.get("weight")
                        s_vol = cal_set_volume({
                            "reps": n.get("reps"), "weight": f + js_parse_float(eff_w),
                            "unit": n.get("unit"), "dropset": n.get("dropset"),
                            "type": t.get("type"), "exetype": p, "move": t,
                            "left_weight": n.get("left_weight", 0),
                        })
                        c[ks] = c[ks] + s_vol if c.get(ks) else s_vol
                        v += 2 * s_vol if t.get("oneSide") else s_vol
                        if done:
                            m_done += 1
            elif t.get("moves") is not None:
                moves = t["moves"]
                y += len(moves)
                done_map = t.get("doneMap") or {}
                warm_map = t.get("SuperSetWarmUpMap") or {}
                for idx, group in enumerate(moves):
                    flag = done_map.get(str(idx), done_map.get(idx, False))
                    if flag:
                        m_done += 1
                    if warm_map.get(str(idx), warm_map.get(idx)) is True:
                        continue
                    for item in group:
                        if not include_unfinished and not flag:
                            continue
                        mult = 2 if item.get("oneSide") else 1
                        ss = item.get("sets") or {}
                        vol = cal_set_volume({
                            "reps": ss.get("reps"), "weight": f + js_parse_float(ss.get("weight")),
                            "unit": ss.get("unit"),
                        })
                        v += vol * mult
                        # inner partSetsSplit uses movementMap[n.key] or w[n.key]
                        fk = movement_map.get(item.get("key")) or w.get(item.get("key"))
                        if fk:
                            h[str(fk)] = h.get(str(fk), 0) + 1
            else:
                continue
    done_percent = m_done / y * 100.0 if y else math.nan
    return {
        "volume": round1(v), "partSplit": c, "donePercent": done_percent,
        "partSetsSplit": h,
    }


# ---------------------------------------------------------------------------
# 4) PR / MaxOneRM persistence semantics (module 4121, pure in-memory model)
# ---------------------------------------------------------------------------

def _js_parse_int(x: Any) -> float:
    f = js_parse_float(x)
    if not math.isfinite(f) or f == 0:
        return 0.0 if f == 0 else math.nan
    return float(math.trunc(f))


def pr_one_rm_value(w_times_unit: float, reps: Any) -> Any:
    """Module 4121 local `R`: 1 rep -> raw float; else Epley .0333 toFixed(1); falsy -> 0."""
    if _js_parse_int(reps) == 1:
        return float(w_times_unit)
    v = float(w_times_unit) * (1.0 + 0.0333 * js_parse_float(reps))
    return js_to_fixed(v, 1) if (v != 0 and not math.isnan(v)) else 0


def inset_pr_rows(rows: list[dict[str, Any]], rec: dict[str, Any]) -> None:
    """Pure list model of insetPR's INSERT-vs-UPDATE dedup rule."""
    val_s = str(rec["value"])
    same_value = [r for r in rows if r["value"] == val_s and r["key"] == rec["key"] and r["type"] == rec["type"]]
    if not same_value:
        rows.append(dict(rec))
    else:
        for r in rows:
            if (r["datestr"] == rec["datestr"] and r["key"] == rec["key"]
                    and r["type"] == rec["type"] and r.get("issuperset", 0) == rec.get("issuperset", 0)):
                r["value"] = val_s
                r["setidx"] = rec["setidx"]


def insert_bundle_pr(movements: list[dict[str, Any]], datestr: str, rows: list[dict[str, Any]]) -> None:
    for m in movements or []:
        max_w = 0.0
        max_w_idx = 0
        max_1rm: Any = 0
        if m.get("sets"):
            for idx, s in enumerate(m["sets"]):
                if s.get("done"):
                    factor = 0.4532 if s.get("unit") == "lbs" else 1.0
                    w_raw = js_parse_float(s.get("weight")) * factor
                    iw = _js_parse_int(w_raw)
                    new_max = js_math_max(max_w, iw)
                    if new_max != max_w:
                        max_w_idx = idx
                    max_w = new_max
                    cand_1rm = js_parse_float(pr_one_rm_value(w_raw, s.get("reps")))
                    max_1rm = js_math_max(cand_1rm, js_parse_float(max_1rm))
        if m.get("moves"):
            for v_idx, group in enumerate(m["moves"]):
                for item in group:
                    ss = item.get("sets") or {}
                    factor = 0.4532 if ss.get("unit") == "lbs" else 1.0
                    iw = _js_parse_int(js_parse_float(ss.get("weight")) * factor)
                    reps_i = _js_parse_int(ss.get("reps"))
                    y_val = js_math_max(0.0, iw)
                    setidx = v_idx if y_val != 0.0 else 0
                    rm_cand = pr_one_rm_value(js_parse_float(ss.get("weight")) * factor, reps_i)
                    w_val = js_math_max(js_parse_float(rm_cand), 0.0)
                    if w_val != 0:
                        inset_pr_rows(rows, {
                            "datestr": datestr, "key": str(item.get("key")),
                            "value": js_num_str(w_val), "type": "MaxOneRM",
                            "setidx": setidx, "issuperset": 1,
                        })
                    if y_val != 0:
                        inset_pr_rows(rows, {
                            "datestr": datestr, "key": str(item.get("key")),
                            "value": js_num_str(y_val), "type": "MaxWeight",
                            "setidx": setidx, "issuperset": 1,
                        })
        if max_1rm != 0:
            inset_pr_rows(rows, {
                "datestr": datestr, "key": str(m.get("key")), "value": js_num_str(max_1rm),
                "type": "MaxOneRM", "setidx": max_w_idx, "issuperset": 0,
            })
        if max_w != 0:
            inset_pr_rows(rows, {
                "datestr": datestr, "key": str(m.get("key")), "value": js_num_str(max_w),
                "type": "MaxWeight", "setidx": max_w_idx, "issuperset": 0,
            })


def fetch_pr_badge_map(movements: list[dict[str, Any]], datestr: str, rows: list[dict[str, Any]], pr_type: str = "MaxWeight") -> dict[str, dict[str, Any]]:
    """Pure model of fetchPR's `s === (s=max(s,v)) || (datestr===today && assign)` short-circuit.

    Rows are ordered by datestr ASC. A key's map entry is written only on rows that strictly
    raise the running maximum AND carry `datestr == datestr`; ties or lower values short-circuit.
    """
    result: dict[str, dict[str, Any]] = {}
    queried_keys: list[str] = []
    for m in movements or []:
        if m.get("moves"):
            first = m["moves"][0] if m["moves"] else []
            for item in first:
                queried_keys.append(item.get("key"))
        else:
            queried_keys.append(m.get("key"))
    ordered = sorted([r for r in rows if r["type"] == pr_type], key=lambda r: r["datestr"])
    for k in queried_keys:
        k_rows = [r for r in ordered if r["key"] == k]
        s = 0.0
        for c in k_rows:
            prev = s
            s = js_math_max(s, js_parse_float(c["value"]))
            unchanged = (not math.isnan(prev) and not math.isnan(s) and prev == s)
            if not unchanged and c["datestr"] == datestr:
                result[c["key"]] = {
                    "key": c["datestr"], "value": s, "setidx": c["setidx"],
                    "isSuperSet": c.get("issuperset", 0) == 1,
                }
    return result


# ---------------------------------------------------------------------------
# Executable unit tests (expected outputs verified against offline JS modules)
# Run: python3 docs/research/xunji-rm-plates-volume.verify.py
# ---------------------------------------------------------------------------

def run_self_tests() -> None:
    import unittest

    class CleanRoomVectors(unittest.TestCase):
        def test_rm_all_formulas_at_100x5(self):
            self.assertEqual(
                {n: calc_rm_formula(n, 100, 5) for n in FORMULA_NAMES},
                {
                    "NSCA_Baechle": "116.65", "Brzycki": "112.50", "Epley": "116.65",
                    "Lander": "113.71", "Lombardi": "117.46", "Mayhew": "119.01",
                    "O'Conner": "112.50", "Wathan": "116.58",
                },
            )
            r = predict_one_rm(100, 5)
            self.assertEqual(r["oneRM"], "115.18")
            self.assertEqual(len(r["percentages"]), 23)
            self.assertEqual(r["percentages"][0], {"percentage": 100, "reps": 1, "weight": "115.2"})

        def test_rm_boundaries(self):
            self.assertEqual(predict_one_rm(100, 1)["oneRM"], "100.00")  # 0.99 factor + floor at weight
            self.assertEqual(calc_rm_formula("NSCA_Baechle", 100, 10), "133.30")
            self.assertEqual(calc_rm_formula("NSCA_Baechle", 100, 11), "138.17")
            self.assertEqual(calc_rm_formula("Brzycki", 100, 37), "Infinity")
            self.assertEqual(predict_one_rm(100, 37)["oneRM"], "Infinity")
            # Lander pole: n = 101.3 / 2.67123
            pole = 101.3 / 2.67123
            self.assertEqual(calc_rm_formula("Lander", 100, pole), "Infinity")
            self.assertEqual(predict_one_rm(100, pole)["oneRM"], "Infinity")
            self.assertEqual(calc_rm_formula("Brzycki", 100, 40), "100.00")  # negative -> floor at w
            self.assertIsNone(predict_one_rm(0, 5))
            self.assertIsNone(predict_one_rm(100, 0))
            self.assertIsNone(predict_one_rm("abc", 5))
            self.assertEqual(simple_epley_one_rm(100, 1), "103.3")  # history helper has NO n==1 special case

        def test_plate_default_inventory_and_usable(self):
            dk = default_raw_plates("kg")
            self.assertEqual(len(dk), 26)
            usable = create_usable_plates(dk, "barbell")
            self.assertEqual(usable, [20, 20, 20, 20, 10, 10, 5, 5, 2.5, 2.5, 1.25, 1.25, 0.5])

        def test_plate_vectors(self):
            dk = default_raw_plates("kg")
            dl = default_raw_plates("lbs")
            vectors = [
                ((100, 20, dk, "kg", "barbell", "kg"), (40.0, [20.0, 20.0], 100.0, False, []), False),
                ((63.3, 20, dk, "kg", "barbell", "kg"), (21.65, [20.0, 1.25], 62.5, True, [{"weight": 1.0, "count": 2}]), False),
                ((60, 20, [1.25, 1.25, 2.5, 2.5, 5, 5], "kg", "barbell", "kg"), (20.0, [5.0, 2.5, 1.25], 37.5, True, [{"weight": 20.0, "count": 2}]), False),
                ((50, 20, [], "kg", "barbell", "kg"), (15.0, [], 20.0, True, [{"weight": 15.0, "count": 2}]), False),
                ((10, 20, dk, "kg", "barbell", "kg"), (0.0, [], 20.0, False, []), True),
                ((220, 45, dl, "lbs", "barbell", "lbs"), (87.5, [35.0, 25.0, 25.0, 2.5], 220.0, False, []), False),
            ]
            for (mw, bw, raw, u, eq, bu), (tw, pa, aw, cmw, sug), bex in vectors:
                got = calculate_plate_setup(mw, bw, raw, u, eq, bar_unit=bu)
                self.assertAlmostEqual(got["targetWeight"], tw, places=9)
                self.assertEqual(got["plateAry"], pa)
                self.assertAlmostEqual(got["actualWeight"], aw, places=9)
                self.assertEqual(got["cannotMakeWeight"], cmw)
                self.assertEqual(got["suggestedPlates"], sug)
                self.assertEqual(got["barExceedsWeight"], bex)
            # Cross-unit bar conversion: 20kg bar -> 20/0.4532 lbs in a lbs-target calculation
            bc = convert_bar_weight_to_unit(20, "kg", "lbs")
            self.assertAlmostEqual(bc, 20 / 0.4532, places=12)
            got = calculate_plate_setup(200, bc, dl, "lbs", "barbell")
            self.assertTrue(got["cannotMakeWeight"])
            self.assertAlmostEqual(got["actualWeight"], 199.1306266548985, places=9)
            # 0.01 tolerance boundary (floating point strict > 0.01)
            t1 = calculate_plate_setup(2 * 20.509, 0, [20, 20, 10, 10, 1, 1, 0.5, 0.5], "kg")
            t2 = calculate_plate_setup(2 * 20.51, 0, [20, 20, 10, 10, 1, 1, 0.5, 0.5], "kg")
            self.assertFalse(t1["cannotMakeWeight"])
            self.assertTrue(t2["cannotMakeWeight"])  # binary64 20.51-20.5 = 0.010000000000001563

        def test_volume_rules(self):
            # Warmup excluded; nested dropset included; setType="递" NOT excluded; RPE ignored.
            m = {"key": "benchpress", "exetype": "weight", "type": "weight", "sets": [
                {"setType": "热", "done": True, "weight": "60", "reps": "12", "unit": "kg", "rpe": 6},
                {"done": True, "weight": "100", "reps": "8", "unit": "kg", "rpe": 9,
                 "dropset": [{"weight": "80", "reps": "6"}, {"weight": "70", "reps": "5"}]},
                {"setType": "递", "done": True, "weight": "80", "reps": "6", "unit": "kg"},
            ]}
            self.assertEqual(caculate_one_move_volume(m), 2110.0)
            self.assertEqual(caculate_volume([m], False)["volume"], 2110.0)
            # Unfinished set: included only when include_unfinished=True
            m2 = {"key": "squat", "exetype": "weight", "sets": [
                {"done": False, "weight": "120", "reps": "5", "unit": "kg"},
                {"done": True, "weight": "100", "reps": "5", "unit": "kg"},
            ]}
            self.assertEqual(caculate_one_move_volume(m2), 500.0)
            self.assertEqual(caculate_volume([m2], False)["volume"], 500.0)
            self.assertEqual(caculate_volume([m2], True)["volume"], 1100.0)
            # singleSide left_weight vs oneSide doubling
            m3 = {"key": "row", "exetype": "weight", "singleSide": True, "sets": [
                {"done": True, "weight": "20", "left_weight": "15", "reps": "10", "unit": "lbs"}]}
            self.assertAlmostEqual(caculate_one_move_volume(m3), round1(10 * 35 * 0.4532), places=9)
            m4 = {"key": "lunge", "exetype": "weight", "oneSide": True, "sets": [
                {"done": True, "weight": "10", "reps": "12", "unit": "kg"}]}
            self.assertEqual(caculate_one_move_volume(m4), 240.0)
            # plus_weight = currentWeight + added weight; help = currentWeight - assist
            m5 = {"key": "pullup", "exetype": "plus_weight", "type": "自重", "currentWeight": 70, "sets": [
                {"done": True, "weight": "10", "reps": "8", "unit": "kg"}]}
            self.assertEqual(caculate_one_move_volume(m5), 640.0)
            # Cardio / times contribute 0 volume; negative/NaN weights clamp to 0
            m6 = {"key": "run", "exetype": "cardio", "type": "有氧", "cardio": True, "sets": [
                {"done": True, "weight": "100", "reps": "10", "unit": "kg", "time": 600}]}
            self.assertEqual(caculate_one_move_volume(m6), 0.0)
            m7 = {"key": "x", "exetype": "weight", "sets": [
                {"done": True, "weight": "-20", "reps": "10", "unit": "kg",
                 "dropset": [{"weight": "abc", "reps": "5"}]}]}
            self.assertEqual(caculate_one_move_volume(m7), 0.0)

        def test_pr_observed_and_badge(self):
            # MaxWeight truncated parseInt after *0.4532 for lbs; 1RM formula at 1 rep returns raw float.
            m = [{"key": "benchpress", "sets": [
                {"done": True, "setType": "热", "weight": "60", "reps": "5", "unit": "kg"},
                {"done": True, "setType": None, "weight": "220", "reps": "1", "unit": "lbs"},
            ]}]
            rows: list[dict[str, Any]] = []
            insert_bundle_pr(m, "2026-12-24", rows)
            self.assertEqual(rows, [
                {"datestr": "2026-12-24", "key": "benchpress", "value": "99.704", "type": "MaxOneRM", "setidx": 1, "issuperset": 0},
                {"datestr": "2026-12-24", "key": "benchpress", "value": "99", "type": "MaxWeight", "setidx": 1, "issuperset": 0},
            ])
            # Warmup inclusion quirk: heavy done warmup wins MaxWeight over lighter working set.
            m_warm = [{"key": "benchpress", "sets": [
                {"done": True, "setType": "热", "weight": "150", "reps": "5", "unit": "kg"},
                {"done": True, "setType": None, "weight": "120", "reps": "5", "unit": "kg"},
            ]}]
            rows_w: list[dict[str, Any]] = []
            insert_bundle_pr(m_warm, "2026-12-24", rows_w)
            mw = [r for r in rows_w if r["type"] == "MaxWeight"][0]
            self.assertEqual((mw["value"], mw["setidx"]), ("150", 0))
            # Badge map: only strict new highs achieved on queried date appear (no tie badge on later date).
            b_today = fetch_pr_badge_map(m, "2026-12-24", rows, "MaxWeight")
            self.assertEqual(b_today["benchpress"]["value"], 99.0)
            b_other_day = fetch_pr_badge_map(m, "2026-12-25", rows, "MaxWeight")
            self.assertEqual(b_other_day, {})

    suite = unittest.defaultTestLoader.loadTestsFromTestCase(CleanRoomVectors)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    if not result.wasSuccessful():
        raise SystemExit(1)


if __name__ == "__main__":
    run_self_tests()
