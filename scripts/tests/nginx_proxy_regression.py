#!/usr/bin/env python3
"""Isolated nginx -> Web nginx -> synthetic upstream boundary test.

Run on Linux with nginx and Python 3: python3 scripts/tests/nginx_proxy_regression.py [--slow]
No production API, company file, database or AI call is used. The upstream's
file limits and authentication model the BE contract; these checks do NOT
replace BE integration tests or a real satellite-provider check.
--slow uses real 303s/935s delays and the unmodified 930s timeout (about 16 minutes).
"""
import argparse
import concurrent.futures
import http.client
import http.server
import json
import os
import pathlib
import re
import socket
import subprocess
import tempfile
import threading
import time
import xml.etree.ElementTree as ET
from urllib.parse import parse_qs, urlsplit

ROOT = pathlib.Path(__file__).resolve().parents[2]
MIB = 1024 * 1024
RESULTS = []
REPORT = None


def record(result):
    RESULTS.append(result)
    print(json.dumps(result), flush=True)


def port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]


class Upstream(http.server.BaseHTTPRequestHandler):
    get_counts = {}
    get_lock = threading.Lock()

    def log_message(self, *args):
        pass

    def do_GET(self):
        with self.get_lock:
            hit = self.get_counts.get(self.path, 0) + 1
            self.get_counts[self.path] = hit
        private = self.path.startswith('/api/v1/tiles/basemap/')
        allowed = not private or self.headers.get('Cookie') == 'session=synthetic'
        status = 200 if allowed else 401
        data = json.dumps({'path': self.path, 'upstreamHit': hit}).encode()
        self.send_response(status)
        self.send_header('Content-Type', 'image/jpeg' if allowed else 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'private, max-age=86400' if private and allowed
                         else 'no-store' if private else 'public, max-age=3600')
        # An ordinary authenticated tile response does not set a cookie. A
        # Set-Cookie here would incidentally disable nginx caching and hide the bug.
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        query = parse_qs(urlsplit(self.path).query)
        total = int(self.headers.get('Content-Length', 0))
        remaining = total
        first = b''
        while remaining:
            chunk = self.rfile.read(min(1024 * 1024, remaining))
            if not chunk:
                return
            first = (first + chunk)[:4096]
            remaining -= len(chunk)
        status = 201
        file_size = None
        if self.path.startswith('/api/v1/uploads'):
            # Multipart file generated below; count bytes without buffering 500MiB.
            header_end = first.index(b'\r\n\r\n') + 4
            tail = b'\r\n--proxy-test-boundary--\r\n'
            file_size = total - header_end - len(tail)
            limit = 500 * MIB if b'filename="test.pdf"' in first else 30 * MIB
            status = 201 if file_size <= limit else 413
        delay = float(query.get('delay', ['0'])[0])
        time.sleep(delay)
        if delay:
            status = 200
        data = json.dumps({'bytes': total, 'fileBytes': file_size,
                           'cookie': self.headers.get('Cookie'),
                           'path': self.path}).encode()
        try:
            self.send_response(status)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(data)))
            self.send_header('Cache-Control', 'no-store')
            self.send_header('Set-Cookie', 'synthetic=ok; HttpOnly')
            self.end_headers()
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass  # Expected when the nginx timeout expires.


def request(target, size=0, filename=None, path='/echo'):
    prefix = suffix = b''
    if filename:
        prefix = (f'--proxy-test-boundary\r\nContent-Disposition: form-data; '
                  f'name="file"; filename="{filename}"\r\n'
                  'Content-Type: application/octet-stream\r\n\r\n').encode()
        suffix = b'\r\n--proxy-test-boundary--\r\n'
    total = len(prefix) + size + len(suffix)
    conn = http.client.HTTPConnection('127.0.0.1', target, timeout=950)
    started = time.monotonic()
    conn.putrequest('POST', path)
    conn.putheader('Content-Length', str(total))
    conn.putheader('Cookie', 'session=synthetic')
    if filename:
        conn.putheader('Content-Type', 'multipart/form-data; boundary=proxy-test-boundary')
    conn.endheaders()
    try:
        if prefix:
            conn.send(prefix)
        chunk = b'0' * MIB
        remaining = size
        if filename and filename.endswith('.pdf'):
            signature = b'%PDF-1.7\n'
            conn.send(signature)
            remaining -= len(signature)
        while remaining:
            count = min(remaining, len(chunk))
            conn.send(chunk[:count])
            remaining -= count
        if suffix:
            conn.send(suffix)
    except (BrokenPipeError, ConnectionResetError):
        pass  # nginx can reject Content-Length before consuming the body.
    response = conn.getresponse()
    body = response.read()
    elapsed = time.monotonic() - started
    headers = dict(response.getheaders())
    status = response.status
    conn.close()
    return status, body, elapsed, headers, total


def get_request(target, path, authenticated=False):
    conn = http.client.HTTPConnection('127.0.0.1', target, timeout=10)
    headers = {'Cookie': 'session=synthetic'} if authenticated else {}
    conn.request('GET', path, headers=headers)
    response = conn.getresponse()
    body = response.read()
    result = response.status, body, dict(response.getheaders())
    conn.close()
    return result


def without_basemap_location(web):
    """Model the old deployment, which lacked the private-tile location."""
    start = re.search(r'\s*location\s+\^~\s+/api/v1/tiles/basemap/\s*\{', web)
    if not start:
        return web
    opening = web.index('{', start.start())
    depth = 1
    for i in range(opening + 1, len(web)):
        depth += (web[i] == '{') - (web[i] == '}')
        if depth == 0:
            return web[:start.start()] + '\n' + web[i + 1:]
    raise AssertionError('Unclosed basemap location')


def start_nginx(config, conf, tmp, target):
    conf.write_text(config)
    subprocess.run(['nginx', '-t', '-p', str(tmp), '-c', str(conf)], check=True)
    process = subprocess.Popen(['nginx', '-p', str(tmp), '-c', str(conf), '-g', 'daemon off;'])
    for _ in range(100):
        try:
            with socket.create_connection(('127.0.0.1', target), timeout=.1):
                return process
        except OSError:
            time.sleep(.05)
    process.terminate()
    process.wait(timeout=15)
    raise AssertionError('nginx did not start')


def stop_nginx(process):
    process.terminate()
    process.wait(timeout=15)


def warm_legacy_basemap(target, cache):
    path = '/api/v1/tiles/basemap/satellite/6/52/23?regression=legacy-cache'
    status, body, _ = get_request(target, path, authenticated=True)
    assert status == 200, ('legacy-authenticated', status)
    status, anonymous_body, headers = get_request(target, path)
    assert status == 200 and anonymous_body == body, ('legacy-cache-reproduction', status)
    assert headers.get('X-Cache-Status') == 'HIT', headers
    files = sum(p.is_file() for p in cache.rglob('*'))
    assert files > 0, 'Legacy response must exist on disk before restarting nginx'
    record({'case': 'legacy-basemap-cache-reproduction', 'anonymousStatus': status,
            'cacheStatus': headers['X-Cache-Status'], 'cacheFiles': files})
    return path, files


def check_basemap_cache(target, legacy_path, legacy_files, cache):
    status, _, headers = get_request(target, legacy_path)
    assert status == 401, ('basemap-legacy-cache-anonymous', status, headers)
    assert headers.get('Cache-Control') == 'no-store', headers
    record({'case': 'basemap-legacy-cache-ignored', 'anonymousStatus': status})
    for layer in ['satellite', 'hybrid']:
        path = f'/api/v1/tiles/basemap/{layer}/6/52/23?regression=private'
        status, body, headers = get_request(target, path, authenticated=True)
        assert status == 200 and headers.get('Cache-Control') == 'private, max-age=86400', headers
        first_hit = json.loads(body)['upstreamHit']
        status, _, headers = get_request(target, path)
        assert status == 401, (layer, 'anonymous-after-login', status, headers)
        status, body, headers = get_request(target, path, authenticated=True)
        assert status == 200 and json.loads(body)['upstreamHit'] == first_hit + 2, (layer, body)
        assert headers.get('X-Cache-Status') not in ['HIT', 'STALE', 'UPDATING'], headers
        files = sum(p.is_file() for p in cache.rglob('*'))
        assert files == legacy_files, (layer, 'private-tile-written-to-shared-cache', files)
        record({'case': f'basemap-{layer}-authentication-and-no-shared-cache',
                'authenticatedStatus': status, 'anonymousStatus': 401, 'cacheFiles': files})
        anonymous_first = path + '-anonymous-first'
        status, _, _ = get_request(target, anonymous_first)
        assert status == 401, (layer, 'anonymous-first', status)
        status, body, _ = get_request(target, anonymous_first, authenticated=True)
        assert status == 200 and json.loads(body)['upstreamHit'] == 2, (layer, 'login-after-401', status)
        record({'case': f'basemap-{layer}-login-after-anonymous-401',
                'anonymousStatus': 401, 'authenticatedStatus': status})
    # The fix must not turn off the public DEM cache used by existing maps.
    path = '/api/v1/tiles/dem/6/52/23?regression=public-cache'
    status, first, _ = get_request(target, path)
    assert status == 200, ('public-dem-first', status)
    status, second, headers = get_request(target, path)
    assert status == 200 and first == second and headers.get('X-Cache-Status') == 'HIT', headers
    record({'case': 'public-dem-cache-preserved', 'status': status,
            'cacheStatus': headers['X-Cache-Status']})


def main():
    global REPORT
    args = argparse.ArgumentParser()
    args.add_argument('--slow', action='store_true')
    args.add_argument('--junit', help='Write a JUnit report for CI')
    options = args.parse_args()
    slow = options.slow
    REPORT = options.junit
    upstream = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Upstream)
    upstream.daemon_threads = True
    threading.Thread(target=upstream.serve_forever, daemon=True).start()
    edge_port, web_port = port(), port()
    host = (ROOT / 'docker/nginx/http-proxy.conf').read_text()
    https = (ROOT / 'docker/nginx/default.conf').read_text()
    for label, config in [('http', host), ('https-template', https)]:
        assert re.search(r'client_max_body_size\s+502m;', config), label
        assert re.search(r'proxy_read_timeout\s+930s;', config), label
    web = (ROOT / 'frontend/nginx.conf').read_text()
    with tempfile.TemporaryDirectory(prefix='terre-proxy-test-') as folder:
        tmp = pathlib.Path(folder)
        (tmp / 'cache').mkdir()
        web = web.replace('/var/cache/nginx/tiles', str(tmp / 'cache'))
        web = web.replace('listen 80;', f'listen 127.0.0.1:{web_port};')
        web = web.replace('http://backend:8080', f'http://127.0.0.1:{upstream.server_port}')
        web = web.replace('/usr/share/nginx/html', str(tmp))
        host = host.replace('listen 80;', f'listen 127.0.0.1:{edge_port};')
        host = host.replace('listen [::]:80;', '')
        host = host.replace('http://127.0.0.1:8088', f'http://127.0.0.1:{web_port}')
        # CI's isolated nginx container runs as root; keep its worker able to
        # access this private temporary directory. Production config is untouched.
        user = 'user root; ' if os.geteuid() == 0 else ''
        def configuration(web_config):
            return (f'{user}worker_processes 1; pid {tmp}/nginx.pid; '
                    f'error_log {tmp}/error.log; events {{ worker_connections 64; }} '
                    f'http {{ access_log off; client_body_temp_path {tmp}/body; '
                    f'proxy_temp_path {tmp}/proxy; {web_config}\n{host}\n}}')
        conf = tmp / 'nginx.conf'
        process = start_nginx(configuration(without_basemap_location(web)), conf, tmp, edge_port)
        try:
            legacy_path, legacy_files = warm_legacy_basemap(edge_port, tmp / 'cache')
            stop_nginx(process)
            process = start_nginx(configuration(web), conf, tmp, edge_port)
            check_basemap_cache(edge_port, legacy_path, legacy_files, tmp / 'cache')
            cases = [('pdf-33MiB', 33*MIB, 'test.pdf', 201),
                     ('pdf-500MiB', 500*MIB, 'test.pdf', 201),
                     ('pdf-over-limit', 500*MIB+1, 'test.pdf', 413),
                     ('csv-30MiB', 30*MIB, 'test.csv', 201),
                     ('csv-over-limit', 30*MIB+1, 'test.csv', 413)]
            for label, size, name, expected in cases:
                status, body, elapsed, headers, total = request(edge_port, size, name, '/api/v1/uploads?test=1')
                assert status == expected, (label, status, body[:200])
                received = json.loads(body)
                assert received['fileBytes'] == size and received['bytes'] == total, label
                assert received['cookie'] == 'session=synthetic', label
                assert received['path'].endswith('?test=1'), label
                assert headers.get('Cache-Control') == 'no-store', label
                assert 'synthetic=ok' in headers.get('Set-Cookie', ''), label
                record({'case': label, 'status': status, 'fileBytes': size,
                        'requestBytes': total, 'seconds': round(elapsed, 3)})
            # Test the total request boundary independently of synthetic file-type limits.
            for size, expected in [(502*MIB, 201), (502*MIB+1, 413)]:
                status, body, elapsed, _, _ = request(edge_port, size, path='/api/echo')
                assert status == expected, ('request-boundary', size, status)
                if status == 201:
                    assert json.loads(body)['bytes'] == size
                record({'case': f'request-boundary-{size}', 'bytes': size, 'status': status})
            if slow:
                def delayed(delay, expected):
                    status, body, elapsed, _, _ = request(edge_port, path=f'/api/analyze?delay={delay}')
                    assert status == expected, (delay, status, body[:200])
                    assert elapsed >= (delay if expected == 200 else 929), elapsed
                    record({'case': f'real-timeout-{delay}', 'delay': delay, 'status': status,
                            'seconds': round(elapsed, 3)})
                with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                    futures = [pool.submit(delayed, 303, 200), pool.submit(delayed, 935, 504)]
                    for future in futures:
                        future.result()
            print('PASS: synthetic proxy boundary and tile-cache checks; '
                  'not a real PDF/AI/satellite-provider integration test', flush=True)
        finally:
            if process.poll() is None:
                stop_nginx(process)
            upstream.shutdown()


if __name__ == '__main__':
    failure = None
    try:
        main()
    except Exception as error:
        failure = error
        raise
    finally:
        if REPORT:
            suite = ET.Element('testsuite', name='nginx-proxy',
                               tests=str(len(RESULTS) + bool(failure)),
                               failures=str(int(failure is not None)))
            for result in RESULTS:
                case = ET.SubElement(suite, 'testcase', classname='nginx_proxy',
                                     name=result['case'], time=str(result.get('seconds', 0)))
                ET.SubElement(case, 'system-out').text = json.dumps(result)
            if failure:
                case = ET.SubElement(suite, 'testcase', classname='nginx_proxy', name='regression-failure')
                ET.SubElement(case, 'failure').text = str(failure)
            ET.ElementTree(suite).write(REPORT, encoding='utf-8', xml_declaration=True)
