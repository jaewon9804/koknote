"""콕노트 AI 서버. 데이터의 주인은 Spring 이고, 여기에는 다시 만들 수 있는 검색 색인만 둔다."""

import os
import shutil
import tempfile
from collections.abc import Iterator
from contextlib import contextmanager
from functools import lru_cache
from pathlib import Path
from typing import Literal

from fastapi import Depends, FastAPI, File, Form, Request, UploadFile
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from app import documents, notes, rag, terms
from app.adapters.chroma import ChromaStore
from app.adapters.clova import ClovaSpeech
from app.adapters.upstage import SolarLlm, UpstageDocumentParse, UpstageEmbedding
from app.chunking import Unit
from app.ports import DocumentPort, EmbeddingPort, Hit, LlmPort, ProviderError, SttPort, VectorStorePort

app = FastAPI(title="koknote-ai")


def _env(name: str) -> str:
    value = os.environ.get(name)
    if not value:
        raise ProviderError(f"환경 변수 {name} 가 설정되지 않았습니다.")
    return value


@lru_cache
def stt() -> SttPort:
    return ClovaSpeech(_env("CLOVA_SPEECH_INVOKE_URL"), _env("CLOVA_SPEECH_SECRET"))


@lru_cache
def parser() -> DocumentPort:
    return UpstageDocumentParse(_env("UPSTAGE_API_KEY"))


@lru_cache
def llm() -> LlmPort:
    return SolarLlm(_env("UPSTAGE_API_KEY"))


@lru_cache
def embedder() -> EmbeddingPort:
    return UpstageEmbedding(_env("UPSTAGE_API_KEY"))


@lru_cache
def store() -> VectorStorePort:
    return ChromaStore(Path(os.environ.get("INDEX_PATH", "/data/chroma")))


@app.exception_handler(ProviderError)
def provider_failed(_: Request, error: ProviderError) -> JSONResponse:
    return JSONResponse(status_code=502, content={"message": str(error)})


@contextmanager
def saved(upload: UploadFile) -> Iterator[Path]:
    """업로드를 임시 파일로 두고 끝나면 지운다. 파일 이름은 확장자만 믿고 쓴다."""
    suffix = Path(upload.filename or "").suffix.lower()
    with tempfile.TemporaryDirectory() as folder:
        path = Path(folder) / f"upload{suffix}"
        with path.open("wb") as target:
            shutil.copyfileobj(upload.file, target)
        yield path


@app.get("/health")
def health() -> dict:
    return {"status": "ok"}


@app.post("/transcriptions")
def transcribe(file: UploadFile = File(...), keywords: str = Form(""), engine: SttPort = Depends(stt)) -> dict:
    words = [w.strip() for w in keywords.split(",") if w.strip()]
    with saved(file) as path:
        segments = engine.transcribe(path, words)
    return {"segments": [{"startMs": s.start_ms, "endMs": s.end_ms, "text": s.text} for s in segments]}


@app.post("/documents")
def convert(file: UploadFile = File(...), engine: DocumentPort = Depends(parser)) -> dict:
    with saved(file) as path:
        pages = documents.convert(path, engine)
    return {"pages": [{"number": p.number, "text": p.text} for p in pages]}


class TermsRequest(BaseModel):
    documents: list[str]
    background: list[str] = []


@app.post("/terms")
def select_terms(request: TermsRequest, model: LlmPort = Depends(llm)) -> dict:
    return {"terms": terms.select(request.documents, request.background, model)}


class UnitBody(BaseModel):
    start: int
    end: int
    text: str


class IndexRequest(BaseModel):
    kind: Literal["recording", "material"]
    suffix: str
    title: str
    units: list[UnitBody]


class SearchRequest(BaseModel):
    query: str = Field(min_length=1, max_length=500)
    fileIds: list[int]
    limit: int = Field(default=6, ge=1, le=20)


class AnswerRequest(BaseModel):
    question: str = Field(min_length=1, max_length=500)
    fileIds: list[int]


def _source(hit: Hit) -> dict:
    return {"fileId": hit.file_id, "location": hit.location, "start": hit.start, "text": hit.text}


@app.put("/index/{file_id}")
def index(file_id: int, request: IndexRequest, vectors: EmbeddingPort = Depends(embedder),
          chunks: VectorStorePort = Depends(store)) -> dict:
    units = [Unit(u.start, u.end, u.text) for u in request.units]
    count = rag.index(file_id, request.kind, request.suffix, request.title, units, vectors, chunks)
    return {"chunks": count}


@app.delete("/index/{file_id}")
def remove(file_id: int, chunks: VectorStorePort = Depends(store)) -> None:
    chunks.delete(file_id)


@app.post("/search")
def search(request: SearchRequest, vectors: EmbeddingPort = Depends(embedder),
           chunks: VectorStorePort = Depends(store)) -> dict:
    hits = rag.search(request.query, request.fileIds, request.limit, vectors, chunks)
    return {"hits": [{**_source(h), "score": h.score} for h in hits]}


@app.post("/answer")
def answer(request: AnswerRequest, vectors: EmbeddingPort = Depends(embedder),
           chunks: VectorStorePort = Depends(store), model: LlmPort = Depends(llm)) -> dict:
    coverage, text, cited = rag.answer(request.question, request.fileIds, vectors, chunks, model)
    return {"answerable": coverage != "none", "coverage": coverage, "answer": text,
            "sources": [{"number": n, **_source(h)} for n, h in cited]}


class NoteRequest(BaseModel):
    segments: list[UnitBody]


@app.post("/notes")
def write_note(request: NoteRequest, model: LlmPort = Depends(llm)) -> dict:
    return {"markdown": notes.write([Unit(u.start, u.end, u.text) for u in request.segments], model)}
