from copy import deepcopy
from time import perf_counter
from .config import validate, SLOTS, ROLES
from .scenarios import build, DIRECTIONS, profile
from .priority import allocate, eligible, score
from .optimizer import candidates, solve
from .disruptions import shocks

class Cancelled(Exception): pass

def resources_for(buses, drivers):
    return [dict(b, location=b["initial"], ready=330, duty=0,
                 driver_id=d["id"], max_minutes=d["max_minutes"]) for b, d in zip(buses, drivers)]

def greedy_plan(now, config, resources, requests, taken):
    resources = deepcopy(resources)
    pending = deepcopy([r for r in requests if r["created_at"] <= now and r["status"] == "WAITING"])
    result = []
    for t in candidates(now, config, taken):
        if t["departure"] > now + config["freeze_minutes"]: continue
        available = []
        for v in resources:
            move = config["travel_minutes"] if v["location"] != t["origin"] else 0
            if max(now, v["ready"]) + move <= t["departure"] and v["duty"] + move + config["travel_minutes"] <= v["max_minutes"]:
                available.append((move, v["id"], v))
        if not available: continue
        _, _, v = min(available)
        trial = dict(t, capacity=v["capacity"], bookings=[])
        ids = allocate(pending, trial, now, config)
        if not ids: continue
        result.append(dict(t, bus_id=v["id"], driver_id=v["driver_id"], planned_count=len(ids)))
        move = config["travel_minutes"] if v["location"] != t["origin"] else 0
        v.update(location=t["destination"], ready=t["ready"], duty=v["duty"]+move+config["travel_minutes"])
    return result

def fixed_plan(config, resources):
    """A published timetable built without looking at generated passenger requests."""
    rows = []
    for slot, departure in enumerate(SLOTS, 1):
        for lane, v in enumerate(resources):
            if departure < v["ready"] or v["duty"] + config["travel_minutes"] > v["max_minutes"]: continue
            direction = 'HCM_TU' if v["location"] == 'HCM' else 'TU_HCM'
            origin, destination = DIRECTIONS[direction]
            rows.append({"id": f'FIX-{slot}-{lane}', "slot": slot, "direction": direction,
                         "origin": origin, "destination": destination, "departure": departure,
                         "arrival": departure+config["travel_minutes"],
                         "ready": departure+config["travel_minutes"]+config["turnaround_minutes"],
                         "bus_id": v["id"], "driver_id": v["driver_id"]})
            v.update(location=destination, ready=rows[-1]["ready"], duty=v["duty"]+config["travel_minutes"])
    return rows

def bus_at(bus, trips, now, incidents=()):
    location, ready = bus["initial"], 330
    for trip in sorted((t for t in trips if t["bus_id"] == bus["id"]), key=lambda t: t["departure"]):
        move = trip.get("reposition")
        if move and move["departure"] <= now < move["arrival"]:
            return {"id": bus["id"], "state": "REPOSITION", "origin": move["origin"], "destination": move["destination"],
                    "progress": (now-move["departure"])/(move["arrival"]-move["departure"]), "eta": move["arrival"], "trip_id": trip["id"]}
        if trip["departure"] <= now < trip["arrival"]:
            return {"id": bus["id"], "state": "MOVING", "origin": trip["origin"], "destination": trip["destination"],
                    "progress": (now-trip["departure"])/(trip["arrival"]-trip["departure"]), "eta": trip["arrival"], "trip_id": trip["id"]}
        if trip.get("scheduled_departure", trip["departure"]) <= now < trip["departure"]:
            return {"id": bus["id"], "state": "DELAYED", "location": trip["origin"],
                    "ready": trip["departure"], "trip_id": trip["id"]}
        if trip["arrival"] <= now: location, ready = trip["destination"], trip["ready"]
    for incident in incidents:
        if incident['type'] == 'BREAKDOWN' and incident['bus_id'] == bus['id'] and incident['time'] <= now < incident['until']:
            return {"id": bus["id"], "state": "BROKEN", "location": incident['location'], "ready": incident['until']}
    return {"id": bus["id"], "state": "READY" if ready <= now else "TURNAROUND", "location": location, "ready": ready}

def metrics(config, requests, trips, decisions, incidents=()):
    served = [r for r in requests if r["trip_id"]]
    groups = []
    for role, name in ROLES.items():
        rows = [r for r in requests if r["role"] == role]
        accepted = [r for r in rows if r["trip_id"]]
        groups.append({"role": role, "name": name, "score": config["weights"][role], "total": len(rows), "served": len(accepted),
                       "rate": round(100*len(accepted)/len(rows), 1) if rows else None,
                       "wait": round(sum(r["pickup"]-SLOTS[r["slot"]-1]-r["board"]*config["travel_minutes"]/2 for r in accepted)/len(accepted), 1) if accepted else None})
    ratios = []
    for direction in DIRECTIONS:
        total = sum(r["direction"] == direction for r in requests)
        if total: ratios.append(sum(r["direction"] == direction for r in served)/total)
    jain = sum(ratios)**2/(len(ratios)*sum(r*r for r in ratios)) if ratios and any(ratios) else None
    capacity = sum(t["capacity"]*2 for t in trips)
    occupied = sum(b["alight"]-b["board"] for t in trips for b in t["bookings"])
    delayed = sum(t.get('extra_delay', 0) > 0 for t in trips)
    breakdowns = sum(i['type'] == 'BREAKDOWN' for i in incidents)
    attempts = len(trips) + breakdowns
    return {"total": len(requests), "served": len(served), "unserved": len(requests)-len(served), "trips": len(trips),
            "service_rate": round(100*len(served)/len(requests), 1) if requests else 0,
            "utilization": round(100*occupied/capacity, 1) if capacity else 0,
            "mean_wait": round(sum(r["pickup"]-SLOTS[r["slot"]-1]-r["board"]*config["travel_minutes"]/2 for r in served)/len(served), 1) if served else 0,
            "deadhead_minutes": sum(config["travel_minutes"] for t in trips if t.get("reposition")),
            "cost": len(trips)*config["trip_cost"]+sum(config["deadhead_cost"] for t in trips if t.get("reposition")),
            "jain": round(jain, 4) if jain is not None else None, "groups": groups,
            "solver_seconds": round(sum(d["seconds"] for d in decisions), 3),
            "plan_changes": sum(d.get("changes", 0) for d in decisions),
            "delayed_trips": delayed,
            "observed_delay_rate": round(100*delayed/len(trips), 1) if trips else None,
            "mean_delay_minutes": round(sum(t.get('extra_delay', 0) for t in trips)/delayed, 1) if delayed else 0,
            "breakdowns": breakdowns, "dispatch_attempts": attempts,
            "observed_breakdown_rate": round(100*breakdowns/attempts, 1) if attempts else None,
            "repair_minutes": sum(i['until']-i['time'] for i in incidents if i['type'] == 'BREAKDOWN')}

def audit(config, requests, trips, buses, incidents=()):
    errors, seen = [], set()
    for bus in buses:
        location, ready, duty = bus["initial"], 330, 0
        for t in sorted((t for t in trips if t["bus_id"] == bus["id"]), key=lambda t: t["departure"]):
            move = config["travel_minutes"] if location != t["origin"] else 0
            if ready+move > t["departure"]: errors.append('Xe không đến kịp: '+t["id"])
            if move and (not t.get("reposition") or t["reposition"]["departure"] < t["committed_at"]): errors.append('Điều chuyển trong quá khứ: '+t["id"])
            start = t['reposition']['departure'] if t.get('reposition') else t['departure']
            for incident in incidents:
                if incident['type'] == 'BREAKDOWN' and incident['bus_id'] == bus['id'] and start < incident['until'] and t['ready'] > incident['time']:
                    errors.append('Xe đang sửa chữa: '+t['id'])
            duty += move + config["travel_minutes"]
            location, ready = t["destination"], t["ready"]
        if duty > 480: errors.append('Vượt giờ lái: '+bus["id"])
    for t in trips:
        for i, b in enumerate(t["bookings"]):
            if b["request_id"] in seen: errors.append('Đặt trùng: '+b["request_id"])
            seen.add(b["request_id"])
            if not 1 <= b["seat"] <= t["capacity"]: errors.append('Ghế không hợp lệ')
            for other in t["bookings"][:i]:
                if other["seat"] == b["seat"] and b["board"] < other["alight"] and b["alight"] > other["board"]:
                    errors.append('Trùng ghế trên chặng: '+t["id"])
            r = next(r for r in requests if r["id"] == b["request_id"])
            if not eligible(r, t.get("scheduled_departure", t["departure"]), r["confirmed_at"], config): errors.append('Chưa mở đặt chỗ: '+r["id"])
    return {"valid": not errors, "errors": errors}

def run(raw, progress=None, cancel=None):
    started = perf_counter()
    config = validate(raw)
    requests, buses, drivers = build(config)
    resources = resources_for(buses, drivers)
    trips, frames, decisions, taken, previous = [], [], [], set(), set()
    incidents = []
    published = []
    if config["method"] == "fixed": published = fixed_plan(config, deepcopy(resources))
    if config["method"] == "once":
        once_config = dict(config, horizon_minutes=840)
        published, detail = solve(330, once_config, resources, requests, taken, set(), 1+config["buffer_percent"]/100)
        decisions.append(dict(detail, time=330, changes=0, committed=0))
        if not published:
            published = fixed_plan(config, deepcopy(resources))
            decisions[-1]["fallback"] = "FIXED"
    by_bus = {r["id"]: r for r in resources}
    stop = max(SLOTS)+config["max_delay"]+config["travel_minutes"]+config["turnaround_minutes"]+config["step_minutes"]
    stop += max(config['delay_minutes_max'] if config['delay_rate_percent'] else 0,
                config['repair_minutes'] if config['breakdown_rate_percent'] else 0)
    ticks = sorted(set(range(330, stop+1, config["step_minutes"])) | set(SLOTS) | {stop})
    closed, ewma = set(), 0.0
    for index, now in enumerate(ticks):
        if cancel is not None and cancel.is_set(): raise Cancelled()
        if progress: progress(round(100*index/len(ticks)), f'Đang tính {now//60:02d}:{now%60:02d}')
        for r in requests:
            if r["status"] == "WAITING" and now > SLOTS[r["slot"]-1]+config["max_delay"]: r["status"] = "MISSED"
        for t in trips:
            if now <= t["departure"]: allocate(requests, t, now, config)
        for slot, base in enumerate(SLOTS, 1):
            if now > base+config["max_delay"] and slot not in closed:
                closed.add(slot)
                for direction in DIRECTIONS:
                    expected = profile(config, slot, direction)
                    actual = sum(r["slot"] == slot and r["direction"] == direction and r["created_at"] <= now for r in requests)
                    ewma = 0.7*ewma + 0.3*abs(actual-expected)/max(1, expected)
        multiplier = min(2.5, 1+config["buffer_percent"]/100+ewma)
        detail, plan = None, []
        if config["method"] in ("fixed", "once"):
            plan = [t for t in published if t["id"] not in taken]
        else:
            can_plan = any(r["created_at"] <= now and r["status"] == "WAITING" for r in requests)
            can_plan = can_plan or any(now <= t <= now+config["horizon_minutes"] for t in SLOTS)
            if can_plan:
                if config["method"] == "rolling":
                    plan, detail = solve(now, config, resources, requests, taken, previous, multiplier)
                    if detail["status"] not in ("OPTIMAL", "FEASIBLE"):
                        plan = greedy_plan(now, config, resources, requests, taken)
                        detail["fallback"] = "GREEDY"
                else:
                    stamp = perf_counter(); plan = greedy_plan(now, config, resources, requests, taken)
                    detail = {"status": "GREEDY", "seconds": round(perf_counter()-stamp, 4), "candidates": 0}
        plan_keys = {t["id"] for t in plan}
        # Published-plan change count excludes trips already committed and past candidates.
        changed = len((previous - taken) ^ plan_keys) if previous else 0
        committed = 0
        broken_this_cycle = set()
        for item in sorted(plan, key=lambda t: (t["departure"], t["id"])):
            if item["id"] in taken or item["departure"] < now: continue
            v = by_bus[item["bus_id"]]
            if v['id'] in broken_this_cycle: continue
            move = config["travel_minutes"] if v["location"] != item["origin"] else 0
            if item["departure"] > now+config["freeze_minutes"] and (not move or item["departure"]-move > now+config["freeze_minutes"]): continue
            if max(now, v["ready"])+move > item["departure"] or v["duty"]+move+config["travel_minutes"] > v["max_minutes"]: continue
            t = dict(item, capacity=v["capacity"], bookings=[], committed_at=now)
            # Probe a copy so a candidate that cannot actually serve anyone does
            # not consume an incident trial or alter existing reservations.
            if config['method'] in ('rolling', 'greedy'):
                trial = dict(t, bookings=[])
                if not allocate(deepcopy(requests), trial, now, config): continue
            broken, delay = shocks(config, v['id'], item)
            if broken:
                inspection_at = max(now, v['ready'])
                incidents.append({'type': 'BREAKDOWN', 'time': inspection_at,
                                  'until': inspection_at+config['repair_minutes'], 'bus_id': v['id'],
                                  'location': v['location'], 'trip_id': item['id'], 'slot': item['slot'],
                                  'direction': item['direction'], 'minutes': config['repair_minutes']})
                v['ready'] = inspection_at+config['repair_minutes']
                taken.add(item['id']); broken_this_cycle.add(v['id'])
                continue
            t['scheduled_departure'] = item['departure']
            t['scheduled_arrival'] = item['arrival']
            t['extra_delay'] = delay
            t['departure'] += delay; t['arrival'] += delay; t['ready'] += delay
            assigned = allocate(requests, t, now, config)
            if not assigned and config["method"] in ("rolling", "greedy"): continue
            t["reposition"] = {"origin": v["location"], "destination": t["origin"], "departure": item["departure"]-move, "arrival": item["departure"]} if move else None
            if delay:
                incidents.append({'type': 'DELAY', 'time': item['departure'], 'until': t['departure'],
                                  'bus_id': v['id'], 'location': t['origin'], 'trip_id': t['id'],
                                  'slot': t['slot'], 'direction': t['direction'], 'minutes': delay})
            trips.append(t); taken.add(t["id"]); committed += 1
            v.update(location=t["destination"], ready=t["ready"], duty=v["duty"]+move+config["travel_minutes"])
        if detail is not None:
            decisions.append(dict(detail, time=now, changes=changed, committed=committed, forecast_multiplier=round(multiplier, 3)))
        previous = plan_keys-taken
        visible = [r for r in requests if r["created_at"] <= now]
        frames.append({"time": now, "buses": [bus_at(b, trips, now, incidents) for b in buses],
                       "observed": len(visible), "assigned": sum(r["trip_id"] is not None for r in visible),
                       "waiting": sum(r["status"] == "WAITING" for r in visible),
                       "missed": sum(r["status"] == "MISSED" for r in visible), "trips": len(trips)})
    for r in requests: r["score"] = score(r, config)
    check = audit(config, requests, trips, buses, incidents)
    if not check["valid"]: raise RuntimeError('Mô phỏng vi phạm ràng buộc: '+ '; '.join(check["errors"][:5]))
    summary = metrics(config, requests, trips, decisions, incidents)
    summary["runtime_seconds"] = round(perf_counter()-started, 3)
    return {"config": config, "buses": buses, "drivers": drivers, "requests": requests,
            "trips": sorted(trips, key=lambda t: (t["departure"], t["id"])),
            "frames": frames, "decisions": decisions, "incidents": incidents, "metrics": summary, "audit": check,
            "notes": {"crew": "Mỗi xe ghép cố định một tài xế; giới hạn 480 phút lái mỗi ngày.",
                      "priority": "Điểm cấu hình dùng đánh giá phương án; phân ghế theo chính sách được chọn.",
                      "solver": "Biến hành khách trong CP-SAT chỉ ước lượng nhu cầu. Kết quả báo cáo lấy từ phân ghế thực tế.",
                      "data": "Dữ liệu giả lập một ngày, không kết nối backend hoặc cơ sở dữ liệu thật."}}
