"""CP-SAT resource paths and aggregate demand estimates.

Passenger variables estimate the value of a dispatch, not ticket confirmations.
The authoritative allocator runs FIFO after dispatch selection. Reported metrics
always use its real assignments, never these planning estimates.
"""
from time import perf_counter
from ortools.sat.python import cp_model
from .config import SLOTS
from .scenarios import DIRECTIONS, profile
from .priority import eligible, score

def candidates(now, config, taken):
    end = min(1110, now + config["horizon_minutes"])
    rows = []
    for slot, base in enumerate(SLOTS, 1):
        for direction, (origin, destination) in DIRECTIONS.items():
            for delay in range(0, config["max_delay"] + 1, 15):
                departure = base + delay
                if not now <= departure <= end: continue
                for lane in range(min(3, config["buses_hcm"] + config["buses_tu"])):
                    key = f"S{slot}-{direction}-{departure}-{lane}"
                    if key in taken: continue
                    rows.append({"id": key, "slot": slot, "direction": direction,
                                 "origin": origin, "destination": destination, "departure": departure,
                                 "arrival": departure + config["travel_minutes"],
                                 "ready": departure + config["travel_minutes"] + config["turnaround_minutes"]})
    return sorted(rows, key=lambda t: (t["departure"], t["id"]))

def solve(now, config, resources, all_requests, taken, previous, forecast_multiplier=1.0):
    started = perf_counter()
    trips = candidates(now, config, taken)
    visible = [r for r in all_requests if r["created_at"] <= now]
    waiting = [r for r in visible if r["status"] == "WAITING"]
    model = cp_model.CpModel()
    x, start, links, selected, rewards, penalties = {}, {}, {}, {}, [], []
    duration = config["travel_minutes"]
    for t in trips:
        selected[t["id"]] = model.new_bool_var('trip_' + t["id"])
        penalties.append(config["trip_cost"] * 10 * selected[t["id"]])
        if t["id"] in previous:
            rewards.append(config["stability_weight"] * 10 * selected[t["id"]])
    for v in resources:
        vid = v["id"]
        starts, driving = [], []
        for i, t in enumerate(trips):
            tid = t["id"]
            x[vid, tid] = model.new_bool_var(f'x_{vid}_{tid}')
            incoming, outgoing = [], []
            move = duration if v["location"] != t["origin"] else 0
            if max(now, v["ready"]) + move <= t["departure"]:
                s = model.new_bool_var(f's_{vid}_{tid}')
                start[vid, tid] = s; incoming.append(s); starts.append(s)
                if move:
                    driving.append(move * s)
                    penalties.append(config["deadhead_cost"] * 10 * s)
            for before in trips[:i]:
                btid = before["id"]
                move = duration if before["destination"] != t["origin"] else 0
                if before["ready"] + move <= t["departure"]:
                    arc = model.new_bool_var(f'a_{vid}_{btid}_{tid}')
                    links[vid, btid, tid] = arc
                    incoming.append(arc)
                    if move:
                        driving.append(move * arc)
                        penalties.append(config["deadhead_cost"] * 10 * arc)
            model.add(sum(incoming) == x[vid, tid])
            driving.append(duration * x[vid, tid])
        for t in trips:
            outgoing = [a for (rv, source, _), a in links.items() if rv == vid and source == t["id"]]
            model.add(sum(outgoing) <= x[vid, t["id"]])
        model.add(sum(starts) <= 1)
        model.add(sum(driving) + v["duty"] <= v["max_minutes"])
    for t in trips:
        model.add(sum(x[v["id"], t["id"]] for v in resources) == selected[t["id"]])

    by_request, by_trip, by_direction = {}, {t["id"]: [] for t in trips}, {d: [] for d in DIRECTIONS}
    for r in waiting:
        choices = []
        for t in trips:
            if r["slot"] != t["slot"] or r["direction"] != t["direction"] or not eligible(r, t["departure"], now, config): continue
            y = model.new_bool_var(f'y_{r["id"]}_{t["id"]}')
            model.add(y <= selected[t["id"]])
            choices.append(y); by_trip[t["id"]].append((r, y)); by_direction[r["direction"]].append(y)
            delay = t["departure"] - SLOTS[r["slot"]-1]
            rewards.append((100 * score(r, config) - delay) * y)
        if choices: model.add(sum(choices) <= 1)
        by_request[r["id"]] = choices

    # Forecasts come from the prior profile, not unobserved generated requests.
    phantom_by_bucket = {}
    for t in trips:
        tid = t["id"]
        future = t["departure"] > now + config["freeze_minutes"]
        seen = sum(r["slot"] == t["slot"] and r["direction"] == t["direction"] for r in visible)
        target = round(profile(config, t["slot"], t["direction"]) * forecast_multiplier)
        remaining = max(0, target - seen) if future else 0
        phantom = model.new_int_var(0, min(remaining, config["seats"]), 'f_' + tid)
        phantom_by_bucket.setdefault((t["slot"], t["direction"]), []).append(phantom)
        model.add(phantom <= config["seats"] * selected[tid])
        rewards.append(40 * phantom)
        for leg in (0, 1):
            on_leg = [y for r, y in by_trip[tid] if r["board"] <= leg < r["alight"]]
            model.add(sum(on_leg) + phantom <= config["seats"] * selected[tid])
        if not future:
            model.add(selected[tid] <= sum(y for _, y in by_trip[tid]))
    for (slot, direction), variables in phantom_by_bucket.items():
        seen = sum(r["slot"] == slot and r["direction"] == direction for r in visible)
        model.add(sum(variables) <= max(0, round(profile(config, slot, direction) * forecast_multiplier) - seen))

    fairness = model.new_int_var(0, 100, 'minimum_service_ratio')
    for direction in DIRECTIONS:
        need = sum(r["direction"] == direction for r in visible)
        served = sum(r["direction"] == direction and r["trip_id"] is not None for r in visible)
        if need: model.add(fairness * need <= 100 * (served + sum(by_direction[direction])))
    rewards.append(config["fairness_weight"] * fairness)
    model.maximize(sum(rewards) - sum(penalties))
    solver = cp_model.CpSolver()
    solver.parameters.max_time_in_seconds = config["solver_seconds"]
    solver.parameters.num_search_workers = 1
    solver.parameters.random_seed = config["seed"]
    status = solver.solve(model)
    feasible = status in (cp_model.OPTIMAL, cp_model.FEASIBLE)
    result = []
    if feasible:
        for t in trips:
            if solver.value(selected[t["id"]]):
                v = next(v for v in resources if solver.value(x[v["id"], t["id"]]))
                result.append(dict(t, bus_id=v["id"], driver_id=v["driver_id"],
                                   planned_count=sum(solver.value(y) for _, y in by_trip[t["id"]])))
    detail = {"status": solver.status_name(status), "seconds": round(perf_counter()-started, 4),
              "candidates": len(trips), "observed": len(visible), "waiting": len(waiting),
              "objective": round(solver.objective_value, 2) if feasible else None,
              "bound": round(solver.best_objective_bound, 2) if feasible else None}
    return result, detail
