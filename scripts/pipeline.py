"""준비 단계 시험: 용어 후보 → Solar 선별 → CLOVA 부스팅 전사 → Solar 교정(코드 검증).

사용법: python3 scripts/pipeline.py 녹음.mp3 시작초 자료.pdf 용어후보.json
LLM 은 제안만 하고, 후보 밖 용어나 원문에 없는 교정은 코드가 버린다.
"""

import builtins
import json
import keyword
import sys
from pathlib import Path

from clova_stt import transcribe
from correct import run as run_correction
from smoke_test import load_env
from solar import array_of, ask_json

# 파이썬 문법·내장 이름은 부스팅하면 오히려 다른 말이 이 단어로 적힌다.
CODE_WORDS = {w.lower() for w in [*keyword.kwlist, *dir(builtins)]}


def select_terms(candidates: list[str], key: str) -> list[str]:
    system = (
        "대학 강의 음성인식의 키워드 부스팅에 넣을 용어를 고른다. 주어진 후보 중에서 이 수업의 전문 용어, "
        "함수·클래스 이름, 강사가 소리 내어 말할 법한 핵심어만 고른다. 일상어, 문법 키워드, 의미 없는 조각은 뺀다. "
        "수업의 중심 개념어(한글)는 빠뜨리지 않는다. 한국어로 말하는 개념은 한글 표기만 남기고 같은 뜻의 "
        "영어 표기는 뺀다(예: 스택이 있으면 Stack 은 뺀다). 임시 변수 이름은 뺀다. 후보에 없는 단어는 만들지 않는다."
    )
    data, usage = ask_json(system, ", ".join(candidates), array_of({"term": {"type": "string"}}, "terms"), key)
    allowed = set(candidates)
    unique = {}
    for term in (t["term"] for t in data["terms"]):
        too_short = len(term) < (3 if term.isascii() else 2)
        if term in allowed and not too_short and term.lower() not in CODE_WORDS:
            unique.setdefault(term.lower(), term)
    picked = list(unique.values())
    print(f"용어 선별: 후보 {len(candidates)}개 → {len(picked)}개 | {usage.get('total_tokens')} 토큰")
    return picked


if __name__ == "__main__":
    env = load_env()
    audio, offset, pdf, candidates_file = Path(sys.argv[1]), float(sys.argv[2]), Path(sys.argv[3]), Path(sys.argv[4])

    candidates = [c["term"] for c in json.loads(candidates_file.read_text(encoding="utf-8"))]
    candidates = [c for c in candidates if c.lower() not in CODE_WORDS and len(c) >= (3 if c.isascii() else 2)]
    terms = select_terms(candidates, env["UPSTAGE_API_KEY"])
    print("용어:", ", ".join(terms))

    result = transcribe(audio, env["CLOVA_SPEECH_INVOKE_URL"], env["CLOVA_SPEECH_SECRET"], ",".join(terms))
    if result.get("result") != "COMPLETED":
        sys.exit(f"전사 실패: {result.get('result')} {result.get('message')}")
    segments = result["segments"]
    texts = [s["text"].strip() for s in segments]

    # 원문(raw)을 먼저 저장하고, 교정 단계가 text 를 채운다.
    output = {
        "terms": terms,
        "segments": [{"start": s["start"], "end": s["end"], "raw": t, "text": t} for s, t in zip(segments, texts)],
    }
    out = audio.with_name(f"{audio.stem}.prepared.json")
    out.write_text(json.dumps(output, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"전사: 구간 {len(texts)}개")
    run_correction(out, offset, pdf, env["UPSTAGE_API_KEY"])
    print("저장:", out)
