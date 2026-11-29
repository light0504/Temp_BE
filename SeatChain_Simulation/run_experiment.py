"""Reproducible paired replications, JSON/CSV exports chosen explicitly by CLI."""
import argparse
import csv
import json
from pathlib import Path
from simulation.config import DEFAULTS, validate
from simulation.engine import run

def main():
    p = argparse.ArgumentParser()
    p.add_argument('--seeds', type=int, default=3)
    p.add_argument('--seed', type=int)
    p.add_argument('--scenario', choices=['balanced','morning_peak','return_peak','scarcity'])
    p.add_argument('--config', type=Path, help='JSON cấu hình hoặc kết quả xuất từ giao diện')
    p.add_argument('--output', type=Path, default=Path('results'))
    args = p.parse_args()
    if not 1 <= args.seeds <= 100: p.error('--seeds phải từ 1 đến 100')
    config = dict(DEFAULTS)
    if args.config:
        source = json.loads(args.config.read_text(encoding='utf-8-sig'))
        config = validate(source.get('config', source))
    if args.seed is not None: config['seed'] = args.seed
    if args.scenario is not None: config['scenario'] = args.scenario
    config = validate(config)
    rows = []
    for seed in range(config['seed'], config['seed']+args.seeds):
        for method in ['fixed', 'once', 'greedy', 'rolling']:
            data = run(dict(config, seed=seed, method=method))
            row = {'seed':seed, 'scenario':config['scenario'], 'method':method, **{k:v for k,v in data['metrics'].items() if k != 'groups'}}
            row.update(delay_rate_percent=config['delay_rate_percent'], breakdown_rate_percent=config['breakdown_rate_percent'],
                       delay_minutes_max=config['delay_minutes_max'], repair_duration_minutes=config['repair_minutes'])
            row['fallback_count'] = sum(bool(d.get('fallback')) for d in data['decisions'])
            row['solver_statuses'] = ','.join(sorted({d['status'] for d in data['decisions']}))
            for group in data['metrics']['groups']: row[group['role']+'_rate'] = group['rate']
            rows.append(row)
            print(seed, method, data['metrics']['served'], '/', data['metrics']['total'], flush=True)
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output/'experiment.json').write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding='utf-8')
    with (args.output/'experiment.csv').open('w', encoding='utf-8-sig', newline='') as f:
        writer=csv.DictWriter(f,fieldnames=list(rows[0])); writer.writeheader(); writer.writerows(rows)
    print(args.output.resolve())
if __name__ == '__main__': main()
