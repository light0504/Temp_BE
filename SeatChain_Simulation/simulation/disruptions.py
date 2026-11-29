"""Seeded pre-dispatch shocks, sampled without consuming the demand RNG.

The same bus/slot/planned departure gets the same shock across methods.
Breakdown is checked before assigning tickets; a broken bus stays at its last
location for repair. Delays represent waiting before departure, not extra driving.
"""
from hashlib import blake2b

def draw(config, bus_id, trip, channel):
    key = f'{config["seed"]}|{bus_id}|{trip["slot"]}|{trip["departure"]}|{channel}'
    return int.from_bytes(blake2b(key.encode('utf-8'), digest_size=8).digest(), 'big')

def shocks(config, bus_id, trip):
    scale = 2**64
    broken = draw(config, bus_id, trip, 'breakdown') / scale < config['breakdown_rate_percent'] / 100
    late = draw(config, bus_id, trip, 'late') / scale < config['delay_rate_percent'] / 100
    minutes = 1 + draw(config, bus_id, trip, 'minutes') % config['delay_minutes_max'] if late else 0
    return broken, minutes
