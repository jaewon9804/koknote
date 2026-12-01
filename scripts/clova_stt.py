"""CLOVA Speech 장문 인식(로컬 파일, sync)을 키워드 부스팅 유무로 시험하는 스크립트."""

import json
import re
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

from smoke_test import USER_AGENT, clock, load_env

# compare_stt.py 의 용어와 같다. 부스팅은 한 음절 단어(큐)를 지원하지 않아 뺐다.
KEYWORDS = "자료구조,스택,배열 리스트,파이썬,클래스,객체,생성자,개념,구조,push,pop,top,isEmpty,popAll,append,clear"


def transcribe(audio: Path, url: str, secret: str, keywords: str | None) -> dict:
    params = {
        "language": "ko-KR",
        "completion": "sync",
        "fullText": True,
        "wordAlignment": True,
        "diarization": {"enable": False},
    }
    if keywords:
        params["boostings"] = [{"words": keywords, "weight": 2}]

    boundary = uuid.uuid4().hex
    body = b"".join(
        [
            f'--{boundary}\r\nContent-Disposition: form-data; name="params"\r\n'
            "Content-Type: application/json\r\n\r\n".encode(),
            json.dumps(params, ensure_ascii=False).encode(),
            f'\r\n--{boundary}\r\nContent-Disposition: form-data; name="media"; filename="{audio.name}"\r\n'
            "Content-Type: audio/mpeg\r\n\r\n".encode(),
            audio.read_bytes(),
            f"\r\n--{boundary}--\r\n".encode(),
        ]
    )
    request = urllib.request.Request(
        url.rstrip("/") + "/recognizer/upload",
        data=body,
        headers={
            "X-CLOVASPEECH-API-KEY": secret,
            "Content-Type": f"multipart/form-data; boundary={boundary}",
            "User-Agent": USER_AGENT,
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        sys.exit(f"HTTP {error.code}\n{error.read().decode(errors='replace')[:500]}")


if __name__ == "__main__":
    env = load_env()
    audio = Path(sys.argv[1])
    offset = float(sys.argv[2]) if len(sys.argv) > 2 else 0.0

    for name, keywords in (("clova", None), ("clova_terms", KEYWORDS)):
        started = time.time()
        result = transcribe(audio, env["CLOVA_SPEECH_INVOKE_URL"], env["CLOVA_SPEECH_SECRET"], keywords)
        elapsed = time.time() - started
        if result.get("result") != "COMPLETED":
            sys.exit(f"{name} 실패: {result.get('result')} {result.get('message')}")

        segments = result.get("segments", [])
        audio.with_name(f"{audio.stem}.{name}.json").write_text(
            json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8"
        )
        lines = [(offset + s["start"] / 1000, s["text"].strip()) for s in segments]
        audio.with_name(f"{audio.stem}.{name}.txt").write_text(
            "\n".join(f"[{clock(t)}] {text}" for t, text in lines), encoding="utf-8"
        )
        # compare_stt.py 와 같은 기준: 말소리가 있는 26:00 이전만 센다.
        spoken = " ".join(text for t, text in lines if t < 26 * 60)
        rest = [text for t, text in lines if t >= 26 * 60]
        print(
            f"{name:12} {elapsed:5.1f}초 | 스택 {spoken.count('스택'):2} | 스텝·스테 {len(re.findall('스텝|스테', spoken)):2}"
            f" | 개념 {spoken.count('개념')} 대념 {spoken.count('대념')}"
            f" | push/pop 영문 {len(re.findall(r'push|pop', spoken, re.I)):2} | 글자 {len(spoken)}"
            f" | 26분 이후 구간 {len(rest)}개 {sum(map(len, rest))}자 | 신뢰도 {result.get('confidence', 0):.3f}"
        )
