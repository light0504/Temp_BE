def score(request, config):
    """Configurable policy weights, not an empirically validated priority formula."""
    return config["weights"][request["role"]]

def eligible(request, departure, now, config):
    return request["created_at"] <= now and (
        request.get("long_term", False) or now >= departure - config["opening_minutes"][request["role"]]
    )

def order(requests, config):
    if config["allocation"] == "priority":
        return sorted(requests, key=lambda r: (-score(r, config), r["created_at"], r["id"]))
    return sorted(requests, key=lambda r: (r["created_at"], r["id"]))

def seat_free(bookings, seat, board, alight):
    return all(b["seat"] != seat or board >= b["alight"] or alight <= b["board"] for b in bookings)

def allocate(requests, trip, now, config):
    """First-fit by interval, with stable FIFO / explicitly experimental priority."""
    assigned = []
    for request in order(requests, config):
        if request["status"] != "WAITING" or request["direction"] != trip["direction"] or request["slot"] != trip["slot"]:
            continue
        if not eligible(request, trip.get("scheduled_departure", trip["departure"]), now, config): continue
        seat = next((i for i in range(1, trip["capacity"] + 1)
                     if seat_free(trip["bookings"], i, request["board"], request["alight"])), None)
        if seat is None: continue
        booking = {"request_id": request["id"], "seat": seat, "board": request["board"], "alight": request["alight"]}
        trip["bookings"].append(booking)
        request.update(status="RESERVED", trip_id=trip["id"], seat=seat,
                       confirmed_at=now, pickup=trip["departure"] + request["board"] * config["travel_minutes"] / 2)
        assigned.append(request["id"])
    return assigned
