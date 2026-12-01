"""벡터 DB(ChromaDB)를 AI 서버 안에서 파일 저장 방식으로 쓴다."""

from pathlib import Path

import chromadb
from chromadb.config import Settings

from app.ports import Hit, Stored

COLLECTION = "chunks"
# HNSW 는 근사 검색이다. 기본값은 조각 6천 개 난수 시험에서 상위 6개의 72% 만 맞혀 넉넉하게 올린다(이 값에서 100%).
SEARCH = {"space": "cosine", "ef_search": 400, "max_neighbors": 32, "ef_construction": 200}


class ChromaStore:
    def __init__(self, path: Path):
        path.mkdir(parents=True, exist_ok=True)
        # 사용 통계를 밖으로 보내지 않는다.
        self.client = chromadb.PersistentClient(path=str(path), settings=Settings(anonymized_telemetry=False))
        # 벡터는 임베딩 어댑터가 만들어 넘기므로 Chroma 의 기본 임베딩 모델은 쓰지 않는다.
        self.chunks = self.client.get_or_create_collection(
            COLLECTION, embedding_function=None, configuration={"hnsw": SEARCH})

    def replace(self, file_id: int, chunks: list[Stored], vectors: list[list[float]]) -> None:
        if len(chunks) != len(vectors):
            raise ValueError("조각과 벡터의 수가 다릅니다.")
        self.delete(file_id)
        size = self.client.get_max_batch_size()
        for first in range(0, len(chunks), size):
            part = chunks[first:first + size]
            self.chunks.add(
                ids=[f"{file_id}:{first + i}" for i in range(len(part))],
                embeddings=vectors[first:first + size],
                documents=[c.text for c in part],
                metadatas=[{"file_id": file_id, "location": c.location, "start": c.start} for c in part])

    def delete(self, file_id: int) -> None:
        self.chunks.delete(where={"file_id": file_id})

    def search(self, file_ids: list[int], query: list[float], limit: int) -> list[Hit]:
        if not file_ids:
            return []
        found = self.chunks.query(
            query_embeddings=[query], n_results=limit, where={"file_id": {"$in": list(file_ids)}},
            include=["documents", "metadatas", "distances"])
        # 코사인 거리는 1 - 유사도다.
        return [Hit(meta["file_id"], meta["location"], meta["start"], text, 1 - distance)
                for text, meta, distance in zip(
                    found["documents"][0], found["metadatas"][0], found["distances"][0], strict=True)]
