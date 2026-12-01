"""수업 자료에서 음성인식 부스팅에 쓸 용어를 고른다.

후보는 코드가 뽑고(빈도 + 다른 주차에 드문 정도), LLM 은 후보 안에서 고르기만 한다.
"""

import builtins
import keyword
import math
import re
from collections import Counter

from app.ports import LlmPort

MAX_TERMS = 50
CANDIDATES = 60
# 조사는 긴 것부터 떼어야 한다.
PARTICLES = sorted(
    "은 는 이 가 을 를 의 에 로 와 과 도 만 으로 에서 에게 부터 까지 처럼 보다 라는 이라는 에는 에서는 으로는 이다 들 들을 들의 들이".split(),
    key=len, reverse=True,
)
PREDICATE = re.compile(r"(한다|된다|있다|없다|이다|하는|되는|있는|하여|해서|하고|하면|되면|준다|본다|같다|않는|않다|했다|위한|대한|따라|같은|다음|하기)$")
STOPWORDS = set("그림 코드 예제 경우 사용 방법 내용 하나 우리 이때 여기 지금 모든 수행 작업 정의 구현 설명 연습 문제".split())
ENGLISH_STOP = set("the and for in is of to if not def self return print none true false from import as with".split())
# 파이썬 문법·내장 이름을 부스팅하면 다른 말이 이 단어로 적힌다.
CODE_WORDS = {w.lower() for w in [*keyword.kwlist, *dir(builtins)]}

SYSTEM = (
    "대학 강의 음성인식의 키워드 부스팅에 넣을 용어를 고른다. 주어진 후보 중에서 이 수업의 전문 용어, "
    "함수·클래스 이름, 강사가 소리 내어 말할 법한 핵심어만 고른다. 일상어, 문법 키워드, 의미 없는 조각은 뺀다. "
    "수업의 중심 개념어(한글)는 빠뜨리지 않는다. 한국어로 말하는 개념은 한글 표기만 남기고 같은 뜻의 "
    "영어 표기는 뺀다. 임시 변수 이름은 뺀다. 후보에 없는 단어는 만들지 않는다."
)
SCHEMA = {
    "type": "object",
    "properties": {"terms": {"type": "array", "items": {"type": "string"}}},
    "required": ["terms"],
    "additionalProperties": False,
}


def tokens(text: str) -> list[str]:
    found = [w for w in re.findall(r"[A-Za-z_][A-Za-z0-9_]{1,}", text) if w.lower() not in ENGLISH_STOP]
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


def usable(term: str) -> bool:
    # CLOVA 는 한 음절 단어를 부스팅하지 않는다. 짧은 영문 조각도 오인식을 만든다.
    return len(term) >= (3 if term.isascii() else 2) and term.lower() not in CODE_WORDS


def candidates(documents: list[str], background: list[str], limit: int = CANDIDATES) -> list[str]:
    counts = Counter(tokens("\n".join(documents)))
    others = [set(tokens(text)) for text in background]
    # 자료가 아주 짧으면 3번 이상 나온 말이 없으므로 기준을 낮춘다.
    minimum = 3 if sum(counts.values()) >= 300 else 1
    scores = {}
    for term, count in counts.items():
        if count < minimum or not usable(term):
            continue
        idf = math.log((2 + len(others)) / (2 + sum(term in o for o in others))) + 1
        scores[term] = (1 + math.log(count)) * idf
    return sorted(scores, key=lambda t: (-scores[t], -counts[t], t))[:limit]


def select(documents: list[str], background: list[str], llm: LlmPort) -> list[str]:
    found = candidates(documents, background)
    if not found:
        return []
    picked = llm.ask_json(SYSTEM, ", ".join(found), SCHEMA)["terms"]
    allowed = set(found)
    unique: dict[str, str] = {}
    for term in picked:
        if term in allowed:
            unique.setdefault(term.lower(), term)
    return list(unique.values())[:MAX_TERMS]
