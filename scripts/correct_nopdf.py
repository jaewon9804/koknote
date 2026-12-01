"""자료 없이 LLM 이 문맥만 보고 용어를 교정하는 시험 (부스팅 없는 CLOVA 전사문 사용).

사용법: python3 scripts/correct_nopdf.py 녹음.clova.json 시작초 [반복횟수]
"""

import json
import sys
from pathlib import Path

from correct import read_aloud, verify
from smoke_test import clock, load_env
from solar import array_of, ask_json


def propose(texts: list[str], key: str) -> list[dict]:
    system = (
        "대학 강의 전사문이다. 수업 자료는 없다. 먼저 문맥으로 어떤 수업인지 파악한 뒤, 음성인식이 전문 용어나 "
        "코드 이름을 비슷한 발음의 다른 글자로 적은 부분만 찾는다. segment 는 구간 번호, wrong 은 그 구간에 그대로 "
        "있는 틀린 단어(조사 제외, 가능한 짧게), term 은 원래 말했을 용어의 바른 표기다. "
        "이미 맞게 적힌 말, 문장 다듬기, 내용 추가는 하지 않는다."
    )
    numbered = "\n".join(f"{i}: {t}" for i, t in enumerate(texts))
    properties = {"segment": {"type": "integer"}, "wrong": {"type": "string"}, "term": {"type": "string"}}
    data, usage = ask_json(system, numbered, array_of(properties, "corrections"), key)
    print("교정 제안 사용량:", usage.get("total_tokens"), "토큰")
    return data["corrections"]


if __name__ == "__main__":
    key = load_env()["UPSTAGE_API_KEY"]
    source, offset = Path(sys.argv[1]), float(sys.argv[2])
    rounds = int(sys.argv[3]) if len(sys.argv) > 3 else 1
    segments = json.loads(source.read_text(encoding="utf-8"))["segments"]
    texts = [s["text"].strip() for s in segments]

    history = []
    for n in range(1, rounds + 1):
        print(f"\n===== {n}회차")
        proposals = propose(texts, key)
        vocabulary = sorted({p["term"].strip() for p in proposals})
        readings = read_aloud(vocabulary, key) if vocabulary else {}
        accepted, rejected = verify(proposals, texts, vocabulary, readings)
        history.append({"proposals": proposals, "accepted": accepted, "rejected": rejected})
        for label, items in (("통과", accepted), ("버림", rejected)):
            for c in items:
                i = c["segment"]
                at = clock(offset + segments[i]["start"] / 1000) if 0 <= i < len(segments) else "--:--"
                print(f"  {label} [{at}] {c['wrong']} → {c['term']} ({c['score']}{', ' + c['reason'] if 'reason' in c else ''})")
    source.with_suffix(".nopdf.json").write_text(json.dumps(history, ensure_ascii=False, indent=2), encoding="utf-8")
