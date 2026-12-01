"""실행 중인 콕노트를 MCP 로 처음부터 끝까지 확인한다 (표준 라이브러리 + curl).

사용법: python3 scripts/mcp_check.py 녹음파일 자료파일 [과목이름]
실제 전사·문서 변환 API 를 부르므로 짧은 파일을 쓴다.
"""

import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

URL = "http://localhost:8080/mcp"


class Mcp:
    def __init__(self):
        self.session, self.number = None, 0
        reply = self.call("initialize", {"protocolVersion": "2025-11-25", "capabilities": {},
                                         "clientInfo": {"name": "koknote-check", "version": "0.1"}})
        self.version = reply["protocolVersion"]
        self.post({"jsonrpc": "2.0", "method": "notifications/initialized"})

    def post(self, message: dict) -> dict | None:
        headers = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream"}
        if self.session:
            headers |= {"Mcp-Session-Id": self.session, "MCP-Protocol-Version": self.version}
        request = urllib.request.Request(URL, json.dumps(message).encode(), headers)
        with urllib.request.urlopen(request, timeout=60) as response:
            self.session = response.headers.get("Mcp-Session-Id") or self.session
            if "id" not in message:
                return None
            if "text/event-stream" not in response.headers.get("Content-Type", ""):
                return json.load(response)
            for line in response:
                if line.startswith(b"data:"):
                    data = json.loads(line[5:])
                    if data.get("id") == message["id"]:
                        return data
        raise RuntimeError("응답이 없습니다")

    def call(self, method: str, params: dict) -> dict:
        self.number += 1
        reply = self.post({"jsonrpc": "2.0", "id": self.number, "method": method, "params": params})
        if "error" in reply:
            raise RuntimeError(reply["error"])
        return reply["result"]

    def tool(self, name: str, **arguments) -> tuple[bool, object]:
        result = self.call("tools/call", {"name": name, "arguments": arguments})
        text = result["content"][0]["text"] if result.get("content") else ""
        try:
            return not result.get("isError"), json.loads(text)
        except json.JSONDecodeError:
            return not result.get("isError"), text


def require(outcome: tuple[bool, object]):
    ok, value = outcome
    if not ok:
        sys.exit(f"도구 실패: {value}")
    return value


if __name__ == "__main__":
    recording, material = Path(sys.argv[1]), Path(sys.argv[2])
    course = sys.argv[3] if len(sys.argv) > 3 else "연결확인"
    mcp = Mcp()
    tools = mcp.call("tools/list", {})["tools"]
    print(f"프로토콜 {mcp.version} | 도구 {len(tools)}개:", ", ".join(sorted(t["name"] for t in tools)))
    for t in sorted(tools, key=lambda t: t["name"]):
        schema = t["inputSchema"]
        print(f"  {t['name']}({', '.join(schema.get('properties', {}))}) 필수={schema.get('required', [])} "
              f"읽기전용={t.get('annotations', {}).get('readOnlyHint')}")

    folder = require(mcp.tool("create_folder", course=course, week=3))
    uploads = [require(mcp.tool("create_upload", folderId=folder["folderId"], fileName=p.name))
               for p in (recording, material)]
    for path, upload in zip((recording, material), uploads):
        # AI 클라이언트가 하는 것처럼 돌려받은 주소로 셸에서 파일을 보낸다.
        sent = subprocess.run(["curl", "-sS", "--fail-with-body", "-T", str(path), upload["uploadUrl"]],
                              capture_output=True, text=True)
        print("업로드", path.name, "→", sent.stdout or sent.stderr)
    again = subprocess.run(["curl", "-s", "-o", "/dev/null", "-w", "%{http_code}", "-T", str(material),
                            uploads[1]["uploadUrl"]], capture_output=True, text=True).stdout
    print("같은 주소 재사용:", again)

    started = time.time()
    while time.time() - started < 300:
        folders = require(mcp.tool("list_lectures", course=course))
        files = {f["id"]: f for c in folders for d in c["folders"] for f in d["files"]}
        states = [files[u["fileId"]] for u in uploads]
        if all(s["status"] in ("DONE", "FAILED") for s in states):
            break
        time.sleep(3)
    print(f"처리 {time.time() - started:.0f}초:", [(s["name"], s["status"], s["message"]) for s in states])
    if any(s["status"] != "DONE" for s in states):
        sys.exit(1)

    transcript = require(mcp.tool("get_transcript", recordingId=uploads[0]["fileId"]))
    print("전사:", transcript["text"][:400])
    page = require(mcp.tool("get_material", materialId=uploads[1]["fileId"], toPage=1))
    print("자료:", page["text"][:200].replace("\n", " "))
    # 색인이 끝날 때까지 잠깐 기다린 뒤 검색한다.
    for _ in range(30):
        found = require(mcp.tool("search_course", course=course, query="객체는 어떤 이름으로 받았나"))
        if not found["hint"]:
            break
        time.sleep(2)
    for p in found["passages"][:3]:
        print("검색:", p["fileName"], p["location"], "|", p["text"][:60].replace("\n", " "))
    note = require(mcp.tool("save_note", course=course, weeks=[3], title="연결 확인", content="- [00:00] 시험 노트"))
    notes = require(mcp.tool("get_notes", course=course, fromWeek=2, toWeek=4))
    print("노트:", note["id"], "저장,", len(notes), "개 조회")
    for label, outcome in (("없는 ID", mcp.tool("get_transcript", recordingId=999999)),
                           ("잘못된 주차", mcp.tool("create_folder", course=course, week=99))):
        print(f"{label}: 성공={outcome[0]} | {str(outcome[1])[:150]}")
    blocked = urllib.request.Request(URL, b"{}", {"Content-Type": "application/json", "Origin": "https://evil.example"})
    try:
        urllib.request.urlopen(blocked, timeout=10)
        print("외부 Origin: 통과됨(문제)")
    except urllib.error.HTTPError as error:
        print("외부 Origin 요청:", error.code)
