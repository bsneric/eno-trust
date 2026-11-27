"""运行状态上报的本地接收端（验收用，不是产品组件）。

用途：证明连接器真的把状态报文发出去了，而不是"配置里写了 enabled=true"。
它只收 POST、把报文追加进 JSONL、回 200，不做任何校验。

用法：
    python scripts/status-sink.py [端口] [日志文件]
默认 19199 端口、status-reports.jsonl。

配合配置：
    gb.status.report.target=http://127.0.0.1:19199/status
    gb.status.report.enabled=true
"""
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

LOG = sys.argv[2] if len(sys.argv) > 2 else "status-reports.jsonl"
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 19199


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        raw = self.rfile.read(length).decode("utf-8", "replace")
        try:
            body = json.loads(raw)
        except Exception:
            body = {"_unparsed": raw}
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(json.dumps({"path": self.path, "body": body}, ensure_ascii=False) + "\n")
        print(f"[sink] {self.path} {len(raw)}B connector={body.get('connectorId')} "
              f"uptime={body.get('uptimeSeconds')}s", flush=True)
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(b'{"code":"10000","message":"received"}')

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    print(f"[sink] listening on :{PORT}, log={LOG}", flush=True)
    HTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
