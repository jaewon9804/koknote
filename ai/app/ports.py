"""외부 AI 호출부와 저장소의 경계. 제공사를 바꿀 때 adapters/ 만 새로 만든다."""

from dataclasses import dataclass
from pathlib import Path
from typing import Protocol


@dataclass
class Segment:
    start_ms: int
    end_ms: int
    text: str


@dataclass
class Page:
    number: int
    text: str


class ProviderError(Exception):
    """외부 API 호출 실패. 메시지는 사용자에게 보여도 되는 내용만 담는다."""


class MalformedReply(ProviderError):
    """LLM 이 약속한 형식을 지키지 못했다."""


@dataclass
class Stored:
    """검색 조각. start 는 녹음이면 시각(ms), 자료면 쪽 번호다."""

    file_id: int
    location: str
    start: int
    text: str


@dataclass
class Hit(Stored):
    score: float


class VectorStorePort(Protocol):
    """검색 조각과 벡터의 저장소. 원본의 주인은 Spring 이라 언제든 다시 만들 수 있다."""

    def replace(self, file_id: int, chunks: list[Stored], vectors: list[list[float]]) -> None: ...

    def delete(self, file_id: int) -> None: ...

    def search(self, file_ids: list[int], query: list[float], limit: int) -> list[Hit]:
        """file_ids 안에서만 찾아 유사도(코사인)가 높은 순서로 돌려준다."""
        ...


class SttPort(Protocol):
    def transcribe(self, audio: Path, keywords: list[str]) -> list[Segment]: ...


class DocumentPort(Protocol):
    def parse_pdf(self, pdf: Path) -> list[Page]: ...


class EmbeddingPort(Protocol):
    """돌려주는 벡터는 길이 1 이어야 한다."""

    def embed_passages(self, texts: list[str]) -> list[list[float]]: ...

    def embed_query(self, text: str) -> list[float]: ...


class LlmPort(Protocol):
    def ask_json(self, system: str, user: str, schema: dict) -> dict: ...
