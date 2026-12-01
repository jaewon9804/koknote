"""글자 오류율(CER) 계산. 공백·문장부호·대소문자는 무시한다.

사용법: python3 scripts/cer.py 정답.txt 시작초 끝초 전사1.json [전사2.json ...]
전사 JSON 은 CLOVA(ms) / Whisper(초) 결과. 시간은 녹음 조각 파일 기준이며,
구간 가운데 시각이 범위 안에 있는 구간만 모은다.
"""

import json
import re
import sys
from pathlib import Path


def normalize(text: str) -> str:
    # 정답지의 (불명)은 * 로 남겨, 그 자리의 전사는 맞고 틀림을 따지지 않는다.
    return re.sub(r"[^0-9a-z가-힣*]", "", text.replace("(불명)", "*").lower())


def distance(a: str, b: str) -> int:
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        if x == "*":  # 아무 글자나 몇 개든 비용 없이 지나간다.
            for j in range(1, len(b) + 1):
                row[j] = min(row[j], row[j - 1])
            continue
        previous, row[0] = row[0], row[0] + 1
        for j, y in enumerate(b, 1):
            previous, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, previous + (x != y))
    return row[-1]


def text_between(path: Path, start: float, end: float) -> str:
    result = json.loads(path.read_text(encoding="utf-8"))
    scale = 1000 if "result" in result else 1  # CLOVA 는 ms, Whisper 는 초
    return " ".join(
        s["text"] for s in result["segments"] if start <= (s["start"] + s["end"]) / 2 / scale < end
    )


if __name__ == "__main__":
    reference = normalize(Path(sys.argv[1]).read_text(encoding="utf-8"))
    start, end = float(sys.argv[2]), float(sys.argv[3])
    if not reference:
        sys.exit("정답 파일이 비어 있습니다.")
    scored = len(reference.replace("*", ""))
    for name in sys.argv[4:]:
        path = Path(name)
        hypothesis = normalize(text_between(path, start, end))
        errors = distance(reference, hypothesis)
        print(f"{path.name:36} CER {errors / scored:6.1%} (오류 {errors} / 정답 {scored}자, 전사 {len(hypothesis)}자)")
