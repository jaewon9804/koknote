"""전사 교정: LLM 은 (구간, 틀린 부분, 용어)만 제안하고, 발음이 비슷할 때만 코드가 그 용어로 치환한다.

사용법: python3 scripts/correct.py 녹음.prepared.json 시작초 자료.pdf
저장된 원문(raw)을 다시 교정하므로 전사 API 를 호출하지 않는다.
"""

import json
import re
import sys
import unicodedata
from difflib import SequenceMatcher
from pathlib import Path

from extract_terms import pdf_text
from smoke_test import clock, load_env
from solar import array_of, ask_json

MAX_SPAN = 14  # 용어 하나를 잘못 적은 길이를 넘으면 문장을 고치려는 것으로 본다.
THRESHOLD = 0.6  # 자모 단위 유사도 하한 (시험 구간 하나로 정한 값)
PARTICLES = ("에서", "으로", "가", "를", "을", "는", "은", "도", "에", "로", "이")


def sound(text: str) -> str:
    """비교용 문자열: 한글은 자모로 풀고 공백·기호는 뺀다."""
    return unicodedata.normalize("NFD", re.sub(r"[^0-9A-Za-z가-힣]", "", text).lower())


def similarity(wrong: str, forms: list[str]) -> float:
    return max(SequenceMatcher(None, sound(wrong), sound(f), autojunk=False).ratio() for f in forms)


def vocabulary_from(slides: str, korean_terms: list[str]) -> list[str]:
    identifiers = dict.fromkeys(re.findall(r"[A-Za-z_][A-Za-z0-9_]{2,}", slides))
    return list(dict.fromkeys([*korean_terms, *identifiers]))


def read_aloud(terms: list[str], key: str) -> dict[str, str]:
    system = "각 용어를 한국인 강사가 소리 내어 읽을 때의 발음을 한글로 적는다. 용어는 바꾸지 않는다."
    properties = {"term": {"type": "string"}, "reading": {"type": "string"}}
    data, _ = ask_json(system, "\n".join(terms), array_of(properties, "terms"), key)
    return {t["term"]: t["reading"] for t in data["terms"] if t["term"] in terms}


def propose(texts: list[str], vocabulary: list[str], slides: str, key: str) -> list[dict]:
    system = (
        "강의 전사문에서 음성인식이 용어를 비슷한 발음의 다른 글자로 적은 부분만 찾는다. "
        "segment 는 구간 번호, wrong 은 그 구간에 그대로 있는 틀린 단어(조사 제외, 가능한 짧게), "
        "term 은 용어 목록 중 원래 말한 용어다. 이미 맞게 적힌 말, 뜻을 추측해 바꾸는 것, 문장 다듬기는 하지 않는다. "
        "발음 검증은 코드가 따로 하므로 의심되는 곳은 빠짐없이 모두 제안한다. "
        "예: wrong '어펜드' term 'append', wrong '원데이' term 'Monday'."
    )
    numbered = "\n".join(f"{i}: {t}" for i, t in enumerate(texts))
    user = f"[용어 목록]\n{', '.join(vocabulary)}\n\n[수업 자료]\n{slides[:60000]}\n\n[전사문]\n{numbered}"
    properties = {"segment": {"type": "integer"}, "wrong": {"type": "string"}, "term": {"type": "string"}}
    data, usage = ask_json(system, user, array_of(properties, "corrections"), key)
    print("교정 제안 사용량:", usage.get("total_tokens"), "토큰")
    return data["corrections"]


def verify(proposals: list[dict], texts: list[str], vocabulary: list[str], readings: dict[str, str], source: str = ""):
    known = {v.lower() for v in vocabulary}
    # 목록에 없어도 자료 본문에 그대로 있는 표기(TF-IDF, 군집화 등)는 근거가 있는 용어로 본다.
    plain = " ".join(source.lower().split())
    grounded = lambda term: term in vocabulary or (len(term) >= 2 and term.lower() in plain)
    accepted, rejected = [], []
    for p in proposals:
        i, wrong, term = p["segment"], p["wrong"].strip(), p["term"].strip()
        # 구간 번호가 하나 어긋나면, 이웃 구간 한 곳에만 있을 때 그 구간으로 옮긴다.
        near = [j for j in (i - 1, i, i + 1) if 0 <= j < len(texts) and wrong and wrong in texts[j]]
        if i not in near and len(near) == 1:
            i = near[0]
        forms = [term, readings.get(term, term)]
        score = similarity(wrong, forms) if wrong else 0.0
        # 조사까지 잡혀 오면, 떼었을 때 더 비슷한 경우에만 떼어 조사를 남긴다.
        for particle in PARTICLES:
            stem = wrong.removesuffix(particle)
            if stem and stem != wrong and similarity(stem, forms) > score:
                wrong, score = stem, similarity(stem, forms)
                break
        item = {"segment": i, "wrong": wrong, "term": term, "score": round(score, 2)}
        if i not in near:
            rejected.append({**item, "reason": "원문에 없음"})
        elif not grounded(term):
            rejected.append({**item, "reason": "용어 목록에 없음"})
        elif wrong.lower() in known:
            rejected.append({**item, "reason": "이미 맞는 용어"})
        elif len(wrong) > MAX_SPAN:
            rejected.append({**item, "reason": "너무 긴 범위"})
        elif score < THRESHOLD:
            rejected.append({**item, "reason": "발음이 다름"})
        else:
            accepted.append(item)
    return accepted, rejected


def run(prepared_file: Path, offset: float, pdf: Path, key: str) -> None:
    prepared = json.loads(prepared_file.read_text(encoding="utf-8"))
    segments = prepared["segments"]
    texts = [s["raw"] for s in segments]
    slides = pdf_text(pdf)
    vocabulary = vocabulary_from(slides, [t for t in prepared["terms"] if not t.isascii()])

    proposals = propose(texts, vocabulary, slides, key)
    readings = read_aloud(sorted({p["term"].strip() for p in proposals}), key) if proposals else {}
    accepted, rejected = verify(proposals, texts, vocabulary, readings, slides)

    fixed = list(texts)
    for a in accepted:
        fixed[a["segment"]] = fixed[a["segment"]].replace(a["wrong"], a["term"])
    for segment, text in zip(segments, fixed):
        segment["text"] = text
    prepared.update(accepted=accepted, rejected=rejected, readings=readings)
    prepared_file.write_text(json.dumps(prepared, ensure_ascii=False, indent=2), encoding="utf-8")

    print(f"적용 {len(accepted)}건, 버림 {len(rejected)}건")
    for label, items in (("적용", accepted), ("버림", rejected)):
        for c in items:
            at = clock(offset + segments[c["segment"]]["start"] / 1000) if 0 <= c["segment"] < len(segments) else "--:--"
            print(f"  {label} [{at}] {c['wrong']} → {c['term']} ({c['score']}{', ' + c['reason'] if 'reason' in c else ''})")


if __name__ == "__main__":
    run(Path(sys.argv[1]), float(sys.argv[2]), Path(sys.argv[3]), load_env()["UPSTAGE_API_KEY"])
