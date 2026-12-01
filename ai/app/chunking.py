"""전사와 자료를 검색 조각으로 자른다. 어떤 조각이든 원본의 시각·쪽 범위를 잃지 않는다.

크기는 시작값이다. 검색 평가를 하면서 바꾼다.
"""

from dataclasses import dataclass

from app.documents import LINES_PER_PAGE

TRANSCRIPT_CHARS = 400  # 약 1분 분량
PIECE_CHARS = 800
LONG_PAGE = 1000
SHORT_PAGE = 40  # 제목뿐인 쪽은 다음 쪽에 붙인다.
SHORT_CELL = 200  # 노트북은 설명 셀과 뒤의 코드 셀을 묶는다.
OVERLAP_LINE = 200


@dataclass
class Unit:
    """녹음은 start·end 가 시각(ms), 자료는 쪽(셀, 줄 묶음) 번호다."""

    start: int
    end: int
    text: str


def transcript_chunks(units: list[Unit]) -> list[Unit]:
    chunks: list[Unit] = []
    current: list[Unit] = []
    fresh = 0  # 앞 조각과 겹치지 않은 구간 수
    for unit in units:
        current.append(unit)
        fresh += 1
        if sum(len(u.text) for u in current) >= TRANSCRIPT_CHARS:
            chunks.append(_join(current, " "))
            current, fresh = [unit], 0  # 한 구간을 겹쳐 앞뒤 뜻을 잇는다.
    if fresh:
        chunks.append(_join(current, " "))
    return chunks


def material_chunks(units: list[Unit], suffix: str) -> list[Unit]:
    minimum = SHORT_CELL if suffix == "ipynb" else SHORT_PAGE
    chunks: list[Unit] = []
    waiting: list[Unit] = []
    for unit in units:
        if not unit.text.strip():
            continue
        waiting.append(unit)
        if sum(len(u.text) for u in waiting) >= minimum:
            merged = _join(waiting, "\n")
            chunks += [Unit(merged.start, merged.end, piece) for piece in _split(merged.text)]
            waiting = []
    if waiting:  # 끝에 남은 짧은 쪽
        tail = _join(waiting, "\n")
        if chunks:
            last = chunks.pop()
            tail = _join([last, tail], "\n")
        chunks.append(tail)
    return chunks


def location(kind: str, suffix: str, start: int, end: int) -> str:
    if kind == "recording":
        return f"녹음 {_clock(start)}~{_clock(end)}"
    if suffix in ("py", "txt", "md"):
        return f"줄 {(start - 1) * LINES_PER_PAGE + 1}~{end * LINES_PER_PAGE}"
    pages = str(start) if start == end else f"{start}~{end}"
    return f"셀 {pages}" if suffix == "ipynb" else f"{pages}쪽"


def _join(units: list[Unit], separator: str) -> Unit:
    return Unit(units[0].start, units[-1].end, separator.join(u.text.strip() for u in units))


def _split(text: str) -> list[str]:
    """긴 글은 줄 경계에서 나누고, 짧은 마지막 줄은 다음 조각에도 넣는다."""
    if len(text) <= LONG_PAGE:
        return [text]
    lines = [line[i:i + PIECE_CHARS] for line in text.splitlines() for i in range(0, max(len(line), 1), PIECE_CHARS)]
    pieces: list[str] = []
    current: list[str] = []
    for line in lines:
        if current and sum(len(x) + 1 for x in current) + len(line) > PIECE_CHARS:
            pieces.append("\n".join(current))
            current = [current[-1]] if len(current[-1]) < OVERLAP_LINE else []
        current.append(line)
    pieces.append("\n".join(current))
    return pieces


def _clock(millis: int) -> str:
    return f"{millis // 60000:02d}:{millis // 1000 % 60:02d}"
