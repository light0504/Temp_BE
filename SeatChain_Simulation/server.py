"""Local-only web host and bounded in-memory simulation jobs."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
from threading import Event, Lock
from urllib.parse import urlparse, unquote
import uuid
import mimetypes
from simulation.config import DEFAULTS, ROLES, CAMPUSES, SLOTS, validate
from simulation.engine import run, Cancelled

ROOT = Path(__file__).resolve().parent / 'web'
JOBS, LOCK = {}, Lock()
POOL = ThreadPoolExecutor(max_workers=1)

def job_run(job_id, config, compare):
    job = JOBS[job_id]
    def progress(value, message):
        with LOCK: job.update(progress=value, message=message)
    try:
        with LOCK: job['status'] = 'running'
        if compare:
            result = []
            for i, method in enumerate(('fixed', 'once', 'greedy', 'rolling')):
                def update(value, message, index=i): progress(round((index*100+value)/4), f'{method}: {message}')
                output = run(dict(config, method=method), update, job['cancel'])
                fallbacks = [d['fallback'] for d in output['decisions'] if d.get('fallback')]
                result.append({'method': method, 'metrics': output['metrics'], 'audit': output['audit'],
                               'fallbacks': fallbacks,
                               'solver_statuses': sorted({d['status'] for d in output['decisions']})})
            result = {'comparison': result, 'seed': config['seed'], 'allocation': config['allocation'], 'config': config}
        else: result = run(config, progress, job['cancel'])
        with LOCK: job.update(status='complete', progress=100, message='Hoàn tất', result=result)
    except Cancelled:
        with LOCK: job.update(status='cancelled', message='Đã dừng')
    except Exception as exc:
        import traceback
        traceback.print_exc()
        with LOCK: job.update(status='error', message=str(exc))

class Handler(BaseHTTPRequestHandler):
    def json_response(self, payload, status=200):
        data = json.dumps(payload, ensure_ascii=False, allow_nan=False).encode('utf-8')
        self.send_response(status)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.end_headers(); self.wfile.write(data)

    def do_GET(self):
        path = unquote(urlparse(self.path).path)
        if path == '/api/config': return self.json_response({'defaults': DEFAULTS, 'roles': ROLES, 'campuses': CAMPUSES, 'slots': SLOTS})
        if path == '/api/health': return self.json_response({'status': 'UP', 'application': 'SeatChain Simulation'})
        if path.startswith('/api/jobs/'):
            with LOCK:
                job = JOBS.get(path.split('/')[-1])
                result = {k: v for k, v in job.items() if k != 'cancel'} if job else None
            return self.json_response(result or {'message': 'Không tìm thấy lần chạy.'}, 200 if result else 404)
        file = (ROOT / ('index.html' if path == '/' else path.lstrip('/'))).resolve()
        if ROOT not in file.parents or not file.is_file(): return self.json_response({'message': 'Không tìm thấy trang.'}, 404)
        body = file.read_bytes()
        self.send_response(200)
        self.send_header('Content-Type', (mimetypes.guess_type(str(file))[0] or 'application/octet-stream') + '; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Cache-Control', 'no-cache')
        self.end_headers(); self.wfile.write(body)

    def do_POST(self):
        origin = self.headers.get('Origin')
        if origin and origin != f'http://{self.headers.get("Host")}':
            return self.json_response({'message': 'Nguồn yêu cầu không hợp lệ.'}, 403)
        path = urlparse(self.path).path
        if path.startswith('/api/jobs/') and path.endswith('/cancel'):
            with LOCK:
                job = JOBS.get(path.split('/')[-2])
                if job: job['cancel'].set()
            return self.json_response({'ok': bool(job)}, 200 if job else 404)
        if path not in ('/api/runs', '/api/compare', '/api/config/validate'): return self.json_response({'message': 'Không tìm thấy API.'}, 404)
        try:
            length = int(self.headers.get('Content-Length', 0))
            if not 0 < length <= 200000: raise ValueError('Dữ liệu quá lớn hoặc rỗng.')
            config = validate(json.loads(self.rfile.read(length)))
            if path == '/api/config/validate': return self.json_response(config)
            with LOCK:
                if any(j['status'] in ('queued', 'running') for j in JOBS.values()):
                    return self.json_response({'message': 'Một mô phỏng đang chạy. Hãy chờ hoặc dừng lần chạy đó.'}, 409)
                while len(JOBS) >= 8: del JOBS[next(iter(JOBS))]
                job_id = uuid.uuid4().hex
                JOBS[job_id] = {'id': job_id, 'status': 'queued', 'progress': 0, 'message': 'Đang chuẩn bị', 'cancel': Event()}
            POOL.submit(job_run, job_id, config, path == '/api/compare')
            return self.json_response({'id': job_id}, 202)
        except (ValueError, TypeError, json.JSONDecodeError) as exc:
            return self.json_response({'message': str(exc)}, 400)

    def log_message(self, fmt, *args):
        if not self.path.startswith('/api/jobs/'): super().log_message(fmt, *args)

def main():
    parser = argparse.ArgumentParser(description='SeatChain local algorithm simulator')
    parser.add_argument('--port', type=int, default=8095)
    args = parser.parse_args()
    print(f'SeatChain Simulation: http://127.0.0.1:{args.port}', flush=True)
    try: ThreadingHTTPServer(('127.0.0.1', args.port), Handler).serve_forever()
    except KeyboardInterrupt: pass

if __name__ == '__main__': main()
