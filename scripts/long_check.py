"""긴 녹음 한 개를 자료와 함께 실행 중인 콕노트에 올리고, 처리·색인·노트까지 걸린 시간을 잰다.

사용법: python3 scripts/long_check.py 과목 주차 녹음파일 자료파일
전사와 문서 변환 비용이 든다.
"""

import json
import subprocess
import sys
import time
import urllib.parse
import urllib.request

BASE = "http://localhost:8080"


def call(path: str, body: dict | None = None):
    request = urllib.request.Request(BASE + path, json.dumps(body).encode() if body else None,
                                     {"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


if __name__ == "__main__":
    course, week, recording, material = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4]
    folder = call("/api/folders", {"course": course, "week": week})
    uploads = [call("/api/uploads", {"folderId": folder["folderId"], "fileName": path.rsplit("/", 1)[-1]})
               for path in (material, recording)]
    started = time.time()
    for path, upload in zip((material, recording), uploads):
        sent = subprocess.run(["curl", "-sS", "--fail-with-body", "-T", path, upload["uploadUrl"]],
                              capture_output=True, text=True)
        print(f"{time.time() - started:6.0f}초 업로드 {upload['fileName']}: {sent.stdout or sent.stderr}", flush=True)
    seen: dict = {}
    recording_id = uploads[1]["fileId"]
    while time.time() - started < 2400:
        files = {f["id"]: f for c in call("/api/lectures?course=" + urllib.parse.quote(course))
                 for d in c["folders"] for f in d["files"]}
        for upload in uploads:
            state = (files[upload["fileId"]]["status"], files[upload["fileId"]]["message"])
            if seen.get(upload["fileId"]) != state:
                seen[upload["fileId"]] = state
                print(f"{time.time() - started:6.0f}초 {upload['fileName']} {state[0]} {state[1] or ''}", flush=True)
        notes = call(f"/api/notes?course={urllib.parse.quote(course)}&fromWeek={week}&toWeek={week}")
        if notes:
            print(f"{time.time() - started:6.0f}초 노트 생성: {notes[0]['title']} ({len(notes[0]['content'])}자)")
            break
        if seen.get(recording_id, ("",))[0] == "FAILED" or (seen.get(recording_id, ("",""))[1] or "").startswith(("정리", "검색")):
            break
        time.sleep(5)
    print(f"끝: {time.time() - started:.0f}초, 녹음 ID {recording_id}, 자료 ID {uploads[0]['fileId']}")
