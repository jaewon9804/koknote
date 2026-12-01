"""Groq 전사와 Upstage Solar 호출이 되는지 확인하는 시험 스크립트 (표준 라이브러리만 사용)."""

import json
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
USER_AGENT = "koknote-test/0.1"


def load_env() -> dict[str, str]:
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.startswith("#"):
            key, value = line.split("=", 1)
            env[key.strip()] = value.strip()
    return env


def post(url: str, key: str, body: bytes, content_type: str) -> dict:
    request = urllib.request.Request(
        url,
        data=body,
        headers={
            "Authorization": f"Bearer {key}",
            "Content-Type": content_type,
            "User-Agent": USER_AGENT,
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        sys.exit(f"HTTP {error.code} {url}\n{error.read().decode(errors='replace')[:500]}")


def transcribe(audio: Path, key: str) -> dict:
    boundary = uuid.uuid4().hex
    fields = [
        ("model", "whisper-large-v3-turbo"),
        ("language", "ko"),
        ("response_format", "verbose_json"),
        ("timestamp_granularities[]", "segment"),
        ("temperature", "0"),
    ]
    parts = [
        f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode()
        for name, value in fields
    ]
    parts.append(
        f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{audio.name}"\r\n'
        "Content-Type: audio/mpeg\r\n\r\n".encode()
        + audio.read_bytes()
        + b"\r\n"
    )
    parts.append(f"--{boundary}--\r\n".encode())
    return post(
        "https://api.groq.com/openai/v1/audio/transcriptions",
        key,
        b"".join(parts),
        f"multipart/form-data; boundary={boundary}",
    )


def ask_solar(prompt: str, key: str, model: str = "solar-pro4") -> dict:
    body = {"model": model, "messages": [{"role": "user", "content": prompt}], "max_tokens": 2000}
    return post(
        "https://api.upstage.ai/v1/chat/completions",
        key,
        json.dumps(body).encode(),
        "application/json",
    )


def clock(seconds: float) -> str:
    return f"{int(seconds // 60):02d}:{int(seconds % 60):02d}"


if __name__ == "__main__":
    env = load_env()
    audio = Path(sys.argv[1])
    offset = float(sys.argv[2]) if len(sys.argv) > 2 else 0.0

    started = time.time()
    result = transcribe(audio, env["GROQ_API_KEY"])
    elapsed = time.time() - started

    segments = result.get("segments", [])
    out = audio.with_suffix(".groq.json")
    out.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    text_out = audio.with_suffix(".groq.txt")
    text_out.write_text(
        "\n".join(f"[{clock(offset + s['start'])}] {s['text'].strip()}" for s in segments),
        encoding="utf-8",
    )
    print(f"전사 완료: {elapsed:.1f}초, 길이 {result.get('duration')}초, 구간 {len(segments)}개")
    print(f"저장: {text_out}")

    reply = ask_solar("'스택'과 '큐'의 차이를 한 문장으로 설명해 줘.", env["UPSTAGE_API_KEY"])
    print("Solar 모델:", reply.get("model"))
    print("Solar 응답:", reply["choices"][0]["message"]["content"].strip()[:300])
    print("Solar 사용량:", reply.get("usage"))
