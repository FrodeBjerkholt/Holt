"""A small static server for working on the Holt site: HTTP/1.1 with keep-alive, threaded, no caching.
Run from the repository root: python3 docs/dev/serve.py 8766 docs, then open http://localhost:8766/.
Errors (404s) are answered without closing the connection, which the standard handler would do and which makes
Chromium drop the requests it had queued on that connection. A POST to /__save?name=<file> writes the body into
docs/assets, which is how the banner page hands rendered images back to the repository."""
import os, re, sys
from functools import partial
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from urllib.parse import urlparse, parse_qs

class Handler(SimpleHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def end_headers(self):
        self.send_header('Cache-Control', 'no-store')
        super().end_headers()
    def send_error(self, code, message=None, explain=None):
        body = ('%d %s' % (code, message or '')).encode()
        self.log_error('code %d, message %s', code, message)
        self.send_response(code, message)
        self.send_header('Content-Type', 'text/plain; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        if self.command != 'HEAD':
            self.wfile.write(body)
    def do_POST(self):
        url = urlparse(self.path)
        name = parse_qs(url.query).get('name', [''])[0]
        if url.path != '/__save' or not re.fullmatch(r'[a-z0-9-]+\.(png|jpg|webp)', name):
            return self.send_error(400, 'bad save request')
        length = int(self.headers.get('Content-Length', '0'))
        data = self.rfile.read(length)
        path = os.path.join(self.directory, 'assets', name)
        with open(path, 'wb') as f:
            f.write(data)
        body = ('saved %s (%d bytes)' % (path, len(data))).encode()
        self.send_response(200)
        self.send_header('Content-Type', 'text/plain; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def log_message(self, fmt, *args):
        sys.stderr.write('%s %s\n' % (self.address_string(), fmt % args))

port = int(sys.argv[1]); directory = sys.argv[2]
ThreadingHTTPServer.allow_reuse_address = True
ThreadingHTTPServer(('127.0.0.1', port), partial(Handler, directory=directory)).serve_forever()
