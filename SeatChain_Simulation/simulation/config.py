from copy import deepcopy
import math

ROLES = {"LECTURER": "Giảng viên", "STAFF": "Nhân viên", "PRIORITY_STUDENT": "Sinh viên ưu tiên", "STUDENT": "Sinh viên"}
CAMPUSES = {"HCM": "FU HCM", "TU": "FU Tân Uyên"}
SLOTS = [420, 540, 660, 780, 900, 1020]
DEFAULTS = {
    "seed": 310, "scenario": "balanced", "method": "rolling", "allocation": "fifo",
    "buses_hcm": 2, "buses_tu": 1, "seats": 12, "demand": 14,
    "travel_minutes": 60, "turnaround_minutes": 15, "max_delay": 30,
    "horizon_minutes": 240, "freeze_minutes": 30, "step_minutes": 15,
    "solver_seconds": 0.6, "buffer_percent": 15, "fairness_weight": 12,
    "stability_weight": 5, "trip_cost": 15, "deadhead_cost": 20,
    "delay_rate_percent": 0, "breakdown_rate_percent": 0,
    "delay_minutes_max": 15, "repair_minutes": 60,
    "weights": {"LECTURER": 3, "STAFF": 3, "PRIORITY_STUDENT": 2, "STUDENT": 1},
    "opening_minutes": {"LECTURER": 120, "STAFF": 120, "PRIORITY_STUDENT": 60, "STUDENT": 30},
    "manual_requests": [],
}

def integer(value, name, low, high):
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) or int(value) != value:
        raise ValueError(f"{name}: cần nhập số nguyên.")
    if not low <= value <= high:
        raise ValueError(f"{name}: giá trị từ {low} đến {high}.")
    return int(value)

def validate(raw):
    if not isinstance(raw, dict):
        raise ValueError("Cấu hình không hợp lệ.")
    c = deepcopy(DEFAULTS)
    for k in c:
        if k in raw:
            c[k] = deepcopy(raw[k])
    bounds = {"seed": (0, 999999), "buses_hcm": (0, 4), "buses_tu": (0, 4),
              "seats": (1, 40), "demand": (1, 40), "travel_minutes": (20, 150),
              "turnaround_minutes": (0, 60), "max_delay": (0, 60),
              "horizon_minutes": (60, 840), "freeze_minutes": (0, 120),
              "step_minutes": (5, 30), "buffer_percent": (0, 100),
              "fairness_weight": (0, 100), "stability_weight": (0, 100),
              "trip_cost": (0, 200), "deadhead_cost": (0, 200),
              "delay_minutes_max": (1, 120), "repair_minutes": (1, 240)}
    for k, (lo, hi) in bounds.items(): c[k] = integer(c[k], k, lo, hi)
    for k in ("delay_rate_percent", "breakdown_rate_percent"):
        v = c[k]
        if isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v) or not 0 <= v <= 100:
            raise ValueError(f"{k}: tỷ lệ phải từ 0 đến 100%.")
    if not 1 <= c["buses_hcm"] + c["buses_tu"] <= 6:
        raise ValueError("Tổng số xe phải từ 1 đến 6.")
    if c["horizon_minutes"] < c["freeze_minutes"]:
        raise ValueError("Khoảng tính phải lớn hơn hoặc bằng khoảng cố định lịch.")
    if c["scenario"] not in ("balanced", "morning_peak", "return_peak", "scarcity"):
        raise ValueError("Kịch bản không hợp lệ.")
    if c["method"] not in ("rolling", "once", "greedy", "fixed"):
        raise ValueError("Phương pháp không hợp lệ.")
    if c["allocation"] not in ("fifo", "priority"):
        raise ValueError("Cách phân chỗ không hợp lệ.")
    if isinstance(c["solver_seconds"], bool) or not isinstance(c["solver_seconds"], (int, float)) or not 0.1 <= c["solver_seconds"] <= 3:
        raise ValueError("Giới hạn giải phải từ 0.1 đến 3 giây.")
    for key, maximum in (("weights", 20), ("opening_minutes", 600)):
        if not isinstance(c[key], dict) or set(c[key]) != set(ROLES):
            raise ValueError(f"Thiếu cấu hình {key} cho các nhóm.")
        c[key] = {r: integer(v, key, 0 if key == "opening_minutes" else 1, maximum) for r, v in c[key].items()}
    lead = c["opening_minutes"]
    if min(lead["LECTURER"], lead["STAFF"]) < lead["PRIORITY_STUDENT"] or lead["PRIORITY_STUDENT"] < lead["STUDENT"]:
        raise ValueError("Nhóm ưu tiên cao hơn phải mở đặt chỗ sớm hơn hoặc cùng lúc.")
    if not isinstance(c["manual_requests"], list) or len(c["manual_requests"]) > 30:
        raise ValueError("Tối đa 30 yêu cầu bổ sung.")
    for r in c["manual_requests"]:
        if not isinstance(r, dict) or r.get("role") not in ROLES or r.get("direction") not in ("HCM_TU", "TU_HCM"):
            raise ValueError("Vai trò hoặc chiều của yêu cầu bổ sung không hợp lệ.")
        slot = integer(r.get("slot"), "slot", 1, 6)
        board = integer(r.get("board", 0), "điểm đón", 0, 1)
        alight = integer(r.get("alight", 2), "điểm trả", 1, 2)
        if board >= alight: raise ValueError("Điểm trả phải sau điểm đón.")
        integer(r.get("created_at", 360), "giờ đăng ký", 330, SLOTS[slot-1]+c["max_delay"])
        if not isinstance(r.get("long_term", False), bool): raise ValueError("Lịch dài hạn phải là có hoặc không.")
        if not isinstance(r.get("name", "Bổ sung"), str): raise ValueError("Họ tên không hợp lệ.")
    return c
