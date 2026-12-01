"""같은 녹음을 모델·용어 힌트·음량 보정 조건별로 전사해 비교하는 시험 스크립트."""

import json
import re
import subprocess
import sys
import time
import uuid
from pathlib import Path

from smoke_test import clock, load_env, post

# 시험용으로 직접 적은 용어. 서비스에서는 수업 자료에서 자동 추출한다.
TERMS = "자료구조 수업. 스택, 큐, 배열 리스트, 파이썬, 클래스, 객체, 생성자, 개념, 구조, push, pop, top, isEmpty, popAll, append, clear."


def transcribe(audio: Path, key: str, model: str, prompt: str | None) -> dict:
    boundary = uuid.uuid4().hex
    fields = [
        ("model", model),
        ("language", "ko"),
        ("response_format", "verbose_json"),
        ("temperature", "0"),
    ]
    if prompt:
        fields.append(("prompt", prompt))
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


if __name__ == "__main__":
    key = load_env()["GROQ_API_KEY"]
    audio = Path(sys.argv[1])
    offset = float(sys.argv[2]) if len(sys.argv) > 2 else 0.0

    louder = audio.with_name(audio.stem + "_norm.mp3")
    subprocess.run(
        ["ffmpeg", "-v", "error", "-y", "-i", str(audio), "-af", "highpass=f=80,loudnorm=I=-16:TP=-1.5",
         "-ac", "1", "-ar", "16000", "-b:a", "48k", str(louder)],
        check=True,
    )

    variants = [
        ("turbo", audio, "whisper-large-v3-turbo", None),
        ("v3", audio, "whisper-large-v3", None),
        ("turbo_terms", audio, "whisper-large-v3-turbo", TERMS),
        ("v3_terms", audio, "whisper-large-v3", TERMS),
        ("v3_terms_norm", louder, "whisper-large-v3", TERMS),
    ]
    for name, source, model, prompt in variants:
        started = time.time()
        result = transcribe(source, key, model, prompt)
        elapsed = time.time() - started
        segments = result.get("segments", [])
        text = " ".join(s["text"].strip() for s in segments)
        audio.with_name(f"{audio.stem}.{name}.txt").write_text(
            "\n".join(f"[{clock(offset + s['start'])}] {s['text'].strip()}" for s in segments),
            encoding="utf-8",
        )
        print(
            f"{name:14} {elapsed:5.1f}초 | 스택 {text.count('스택'):2} | 스텝·스테 {len(re.findall('스텝|스테', text)):2}"
            f" | 개념 {text.count('개념'):2} / 대념 {text.count('대념'):2}"
            f" | 감사합니다 {text.count('감사합니다'):2} | 글자 {len(text)}"
        )
