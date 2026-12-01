import json
import tempfile
from pathlib import Path

import httpx
from pypdf import PdfReader, PdfWriter

from app.ports import MalformedReply, Page, ProviderError

BASE_URL = "https://api.upstage.ai/v1"
PAGES_PER_REQUEST = 100  # Document Parse 동기 호출 한도
# 머리말·꼬리말(쪽 번호)은 용어와 요약에 잡음이 된다.
SKIPPED = {"header", "footer"}


def _check(response: httpx.Response, what: str) -> dict:
    if response.status_code != 200:
        raise ProviderError(f"{what} 요청이 거절됐습니다 (HTTP {response.status_code}). {response.text[:200]}")
    return response.json()


class UpstageDocumentParse:
    def __init__(self, key: str, client: httpx.Client | None = None):
        self.headers = {"Authorization": f"Bearer {key}"}
        self.client = client or httpx.Client(timeout=httpx.Timeout(600, connect=30))

    def parse_pdf(self, pdf: Path) -> list[Page]:
        try:
            total = len(PdfReader(pdf).pages)
        except Exception as error:
            raise ProviderError("PDF 파일을 읽을 수 없습니다.") from error
        pages: list[Page] = []
        for start in range(0, total, PAGES_PER_REQUEST):
            if total <= PAGES_PER_REQUEST:
                pages += self._parse(pdf, 0)
                continue
            writer = PdfWriter()
            writer.append(pdf, pages=(start, min(start + PAGES_PER_REQUEST, total)))
            with tempfile.NamedTemporaryFile(suffix=".pdf") as part:
                writer.write(part)
                part.flush()
                pages += self._parse(Path(part.name), start)
        return pages

    def _parse(self, pdf: Path, offset: int) -> list[Page]:
        # ocr=auto: force 로 하면 원래 글자였던 곳까지 이미지로 읽어 오탈자가 생긴다.
        data = {"model": "document-parse", "mode": "standard", "ocr": "auto", "output_formats": '["text"]'}
        try:
            with pdf.open("rb") as file:
                response = self.client.post(
                    f"{BASE_URL}/document-digitization", headers=self.headers, data=data,
                    files={"document": ("document.pdf", file, "application/pdf")},
                )
        except httpx.HTTPError as error:
            raise ProviderError(f"문서 변환 서버에 연결하지 못했습니다 ({type(error).__name__}).") from error
        return to_pages(_check(response, "문서 변환"), offset)


def to_pages(result: dict, offset: int = 0) -> list[Page]:
    texts: dict[int, list[str]] = {n: [] for n in range(1, result["usage"]["pages"] + 1)}
    for element in result["elements"]:
        if element["category"] in SKIPPED:
            continue
        text = (element["content"].get("text") or "").replace("image placeholder", "").strip()
        if text:
            texts.setdefault(element["page"], []).append(text)
    return [Page(number=offset + n, text="\n".join(parts)) for n, parts in sorted(texts.items())]


class UpstageEmbedding:
    BATCH = 50

    def __init__(self, key: str, client: httpx.Client | None = None):
        self.headers = {"Authorization": f"Bearer {key}"}
        self.client = client or httpx.Client(timeout=httpx.Timeout(120, connect=30))

    def embed_passages(self, texts: list[str]) -> list[list[float]]:
        vectors: list[list[float]] = []
        for start in range(0, len(texts), self.BATCH):
            vectors += self._embed("embedding-passage", texts[start:start + self.BATCH])
        return vectors

    def embed_query(self, text: str) -> list[float]:
        return self._embed("embedding-query", [text])[0]

    def _embed(self, model: str, texts: list[str]) -> list[list[float]]:
        try:
            response = self.client.post(f"{BASE_URL}/embeddings", headers=self.headers,
                                        json={"model": model, "input": texts})
        except httpx.HTTPError as error:
            raise ProviderError(f"임베딩 서버에 연결하지 못했습니다 ({type(error).__name__}).") from error
        data = _check(response, "임베딩")["data"]
        return [item["embedding"] for item in sorted(data, key=lambda item: item["index"])]


class SolarLlm:
    def __init__(self, key: str, model: str = "solar-pro4", client: httpx.Client | None = None):
        self.headers = {"Authorization": f"Bearer {key}"}
        self.model = model
        self.client = client or httpx.Client(timeout=httpx.Timeout(300, connect=30))

    def ask_json(self, system: str, user: str, schema: dict) -> dict:
        body = {
            "model": self.model,
            "temperature": 0,
            "max_tokens": 8000,
            "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
            "response_format": {"type": "json_schema",
                                "json_schema": {"name": "result", "strict": True, "schema": schema}},
        }
        try:
            response = self.client.post(f"{BASE_URL}/chat/completions", headers=self.headers, json=body)
        except httpx.HTTPError as error:
            raise ProviderError(f"Solar 서버에 연결하지 못했습니다 ({type(error).__name__}).") from error
        choice = _check(response, "Solar")["choices"][0]
        if choice.get("finish_reason") != "stop":
            raise MalformedReply(f"Solar 응답이 끝까지 오지 않았습니다: {choice.get('finish_reason')}")
        try:
            return json.loads(choice["message"]["content"])
        except json.JSONDecodeError as error:
            raise MalformedReply("Solar 응답의 형식이 깨졌습니다.") from error
