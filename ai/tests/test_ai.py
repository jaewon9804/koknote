"""외부 API 를 부르지 않는 시험. 실행: python -m unittest discover -s tests"""

import json
import tempfile
import unittest
from pathlib import Path

import httpx
from fastapi.testclient import TestClient

from app import documents, terms
from app.adapters.clova import ClovaSpeech
from app.adapters.upstage import to_pages
from app.main import app, stt
from app.ports import ProviderError, Segment


class FakeLlm:
    def ask_json(self, system, user, schema):
        return {"terms": ["스택", "지어낸말", "push", "push"]}


class TermsTest(unittest.TestCase):
    def test_llm_cannot_add_words_outside_candidates(self):
        self.assertEqual(terms.select(["스택 스택 push push print print"], [], FakeLlm()), ["스택", "push"])

    def test_code_words_and_short_words_are_not_candidates(self):
        found = terms.candidates(["print return 큐 ab 연결리스트"], [])
        self.assertEqual(found, ["연결리스트"])


class DocumentsTest(unittest.TestCase):
    def test_notebook_cells_become_pages(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "a.ipynb"
            path.write_text(json.dumps({"cells": [{"source": ["x = 1\n", "y = 2"]}, {"source": "# 설명"}]}))
            pages = documents.convert(path, parser=None)
        self.assertEqual([(p.number, p.text) for p in pages], [(1, "x = 1\ny = 2"), (2, "# 설명")])

    def test_unknown_format_is_rejected(self):
        with self.assertRaises(ProviderError):
            documents.convert(Path("a.exe"), parser=None)

    def test_parse_result_drops_headers_and_placeholders(self):
        result = {"usage": {"pages": 2}, "elements": [
            {"page": 1, "category": "header", "content": {"text": "머리말"}},
            {"page": 1, "category": "figure", "content": {"text": "image placeholder 스택"}},
            {"page": 1, "category": "footer", "content": {"text": "1"}},
        ]}
        self.assertEqual([(p.number, p.text) for p in to_pages(result, offset=100)], [(101, "스택"), (102, "")])


class ClovaTest(unittest.TestCase):
    def run_with(self, keywords):
        sent = {}

        def handle(request: httpx.Request) -> httpx.Response:
            sent["body"] = request.read().decode(errors="replace")
            return httpx.Response(200, json={"result": "COMPLETED", "segments": [
                {"start": 0, "end": 900, "text": " 안녕 "}, {"start": 900, "end": 1000, "text": " "}]})

        engine = ClovaSpeech("https://example.test", "secret", httpx.Client(transport=httpx.MockTransport(handle)))
        with tempfile.NamedTemporaryFile(suffix=".mp3") as audio:
            segments = engine.transcribe(Path(audio.name), keywords)
        return segments, sent["body"]

    def test_boosting_uses_minimum_weight(self):
        segments, body = self.run_with(["스택", "큐"])
        self.assertIn('"weight": 1', body)
        self.assertEqual(segments, [Segment(0, 900, "안녕")])

    def test_no_keywords_means_no_boosting(self):
        self.assertNotIn("boostings", self.run_with([])[1])


class ApiTest(unittest.TestCase):
    def test_provider_failure_is_returned_as_502(self):
        class Broken:
            def transcribe(self, audio, keywords):
                raise ProviderError("전사 실패")

        app.dependency_overrides[stt] = Broken
        try:
            response = TestClient(app).post("/transcriptions", files={"file": ("a.mp3", b"x")})
        finally:
            app.dependency_overrides.clear()
        self.assertEqual((response.status_code, response.json()), (502, {"message": "전사 실패"}))


if __name__ == "__main__":
    unittest.main()
