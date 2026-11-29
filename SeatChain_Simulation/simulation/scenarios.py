import random
from .config import ROLES, SLOTS, integer

DIRECTIONS = {"HCM_TU": ("HCM", "TU"), "TU_HCM": ("TU", "HCM")}

def profile(config, slot, direction):
    base = config["demand"]
    factor = 1
    if config["scenario"] == "morning_peak": factor = 2.4 if slot <= 2 and direction == "HCM_TU" else 0.65
    if config["scenario"] == "return_peak": factor = 2.6 if slot >= 4 and direction == "TU_HCM" else 0.6
    if config["scenario"] == "scarcity": factor = 1.8
    return max(1, round(base * factor))

def build(config):
    rng = random.Random(config["seed"])
    requests = []
    roles = list(ROLES)
    def add(role, slot, direction, created, board, alight, long_term=False, name=None):
        requests.append({"id": f"P{len(requests)+1:04d}", "name": name or f"Hành khách {len(requests)+1:03d}",
                         "role": role, "slot": slot, "direction": direction, "created_at": created,
                         "board": board, "alight": alight, "long_term": long_term,
                         "status": "WAITING", "trip_id": None, "seat": None})
    for slot, departure in enumerate(SLOTS, 1):
        for direction in DIRECTIONS:
            count = max(1, round(profile(config, slot, direction) * rng.uniform(0.65, 1.35)))
            for _ in range(count):
                role = rng.choices(roles, weights=[15, 10, 25, 50])[0]
                board, alight = rng.choices([(0, 2), (0, 1), (1, 2)], weights=[65, 18, 17])[0]
                created = max(330, departure - rng.randint(20, 110))
                long_term = role == "LECTURER" and rng.random() < 0.4
                add(role, slot, direction, created, board, alight, long_term)
    for raw in config["manual_requests"]:
        if not isinstance(raw, dict) or raw.get("role") not in ROLES or raw.get("direction") not in DIRECTIONS:
            raise ValueError("Vai trò hoặc chiều của yêu cầu bổ sung không hợp lệ.")
        slot = integer(raw.get("slot"), "slot", 1, 6)
        board = integer(raw.get("board", 0), "điểm đón", 0, 1)
        alight = integer(raw.get("alight", 2), "điểm trả", 1, 2)
        if board >= alight: raise ValueError("Điểm trả phải sau điểm đón.")
        created = integer(raw.get("created_at", 360), "giờ đăng ký", 330, SLOTS[slot-1] + config["max_delay"])
        name = str(raw.get("name", "Bổ sung"))[:80]
        add(raw["role"], slot, raw["direction"], created, board, alight,
            raw.get("long_term") is True and raw["role"] == "LECTURER", name)
    buses, drivers = [], []
    for campus, count in (("HCM", config["buses_hcm"]), ("TU", config["buses_tu"])):
        for _ in range(count):
            i = len(buses) + 1
            buses.append({"id": f"BUS-{i:02d}", "plate": f"51B-{31000+i}", "initial": campus, "capacity": config["seats"]})
            drivers.append({"id": f"DRV-{i:02d}", "name": f"Tài xế {i:02d}", "initial": campus, "max_minutes": 480})
    return requests, buses, drivers
