"""수업 자료 PDF에서 TF-IDF로 용어 후보를 뽑는다 (pdftotext + 표준 라이브러리).

사용법: python3 scripts/extract_terms.py 대상.pdf 비교1.pdf 비교2.pdf ...
비교 PDF(같은 과목의 다른 주차)에도 흔한 단어는 점수가 낮아진다.
"""

import json
import math
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# 긴 것부터 떼어야 하므로 길이 순으로 정렬해 둔다.
PARTICLES = sorted(
    "은 는 이 가 을 를 의 에 로 와 과 도 만 으로 에서 에게 부터 까지 처럼 보다 라는 이라는 에는 에서는 으로는 이다 들 들을 들의 들이".split(),
    key=len,
    reverse=True,
)
# 서술어 꼴로 끝나는 말은 용어가 아니다.
PREDICATE = re.compile(r"(한다|된다|있다|없다|이다|하는|되는|있는|하여|해서|하고|하면|되면|준다|본다|같다|않는|않다|했다|위한|대한|따라|같은|다음|하기)$")
STOPWORDS = set("그림 코드 예제 경우 사용 방법 내용 하나 우리 이때 여기 지금 모든 수행 작업 정의 구현 설명 연습 문제".split())
ENGLISH_STOP = set("the and for in is of to if not def self return print none true false from import as with".split())


def pdf_text(path: Path) -> str:
    return subprocess.run(["pdftotext", "-layout", str(path), "-"], capture_output=True, text=True, check=True).stdout


def tokens(text: str) -> list[str]:
    found = []
    for word in re.findall(r"[A-Za-z_][A-Za-z0-9_]{1,}", text):
        if word.lower() not in ENGLISH_STOP:
            found.append(word)
    for word in re.findall(r"[가-힣]{2,}", text):
        if PREDICATE.search(word):
            continue
        for particle in PARTICLES:
            if word.endswith(particle) and len(word) - len(particle) >= 2:
                word = word[: -len(particle)]
                break
        if word not in STOPWORDS:
            found.append(word)
    return found


def extract(target: Path, others: list[Path], limit: int = 60) -> list[dict]:
    documents = [Counter(tokens(pdf_text(p))) for p in [target, *others]]
    scores = []
    for term, count in documents[0].items():
        if count < 3:
            continue
        containing = sum(1 for d in documents if term in d)
        idf = math.log((1 + len(documents)) / (1 + containing)) + 1
        scores.append({"term": term, "count": count, "score": round((1 + math.log(count)) * idf, 2)})
    return sorted(scores, key=lambda s: (-s["score"], -s["count"]))[:limit]


if __name__ == "__main__":
    target, *others = [Path(a) for a in sys.argv[1:]]
    terms = extract(target, others)
    out = ROOT / "samples" / f"{target.stem}.terms.json"
    out.write_text(json.dumps(terms, ensure_ascii=False, indent=2), encoding="utf-8")
    print(", ".join(f"{t['term']}({t['count']})" for t in terms))
    print("저장:", out)
