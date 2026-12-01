import json
from pathlib import Path

import httpx

from app.ports import ProviderError, Segment

# 강도 2 이상은 부스팅한 단어를 말한 구간이 통째로 빠지는 것을 평가에서 확인했다. API 최솟값이 1 이다.
BOOST_WEIGHT = 1


class ClovaSpeech:
    """CLOVA Speech 장문 인식(로컬 파일 업로드, sync)."""

    def __init__(self, invoke_url: str, secret: str, client: httpx.Client | None = None):
        self.url = invoke_url.rstrip("/") + "/recognizer/upload"
        self.secret = secret
        # 2시간이 넘는 녹음도 있어 응답을 오래 기다린다.
        self.client = client or httpx.Client(timeout=httpx.Timeout(1800, connect=30))

    def transcribe(self, audio: Path, keywords: list[str]) -> list[Segment]:
        params = {
            "language": "ko-KR",
            "completion": "sync",
            "fullText": True,
            "wordAlignment": True,
            "diarization": {"enable": False},
        }
        if keywords:
            params["boostings"] = [{"words": ",".join(keywords), "weight": BOOST_WEIGHT}]
        try:
            with audio.open("rb") as media:
                response = self.client.post(
                    self.url,
                    headers={"X-CLOVASPEECH-API-KEY": self.secret},
                    files={
                        "params": (None, json.dumps(params, ensure_ascii=False), "application/json"),
                        "media": (audio.name, media, "application/octet-stream"),
                    },
                )
        except httpx.HTTPError as error:
            raise ProviderError(f"전사 서버에 연결하지 못했습니다 ({type(error).__name__}).") from error
        if response.status_code != 200:
            raise ProviderError(f"전사 요청이 거절됐습니다 (HTTP {response.status_code}). {response.text[:200]}")
        result = response.json()
        if result.get("result") != "COMPLETED":
            raise ProviderError(f"전사에 실패했습니다: {result.get('message')}")
        return [
            Segment(start_ms=s["start"], end_ms=s["end"], text=s["text"].strip())
            for s in result.get("segments", [])
            if s["text"].strip()
        ]
