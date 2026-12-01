import tempfile
import unittest
from pathlib import Path

from app import rag
from app.chunking import Unit, location, material_chunks, transcript_chunks
from app.adapters.chroma import ChromaStore
from app.ports import MalformedReply, Stored


class ChunkingTest(unittest.TestCase):
    def test_transcript_chunks_overlap_by_one_segment(self):
        units = [Unit(i * 10_000, i * 10_000 + 9_000, f"{i}" * 150) for i in range(7)]
        chunks = transcript_chunks(units)
        self.assertEqual([(c.start, c.end) for c in chunks],
                         [(0, 29_000), (20_000, 49_000), (40_000, 69_000)])

    def test_last_overlap_alone_is_not_repeated(self):
        self.assertEqual(len(transcript_chunks([Unit(0, 1, "가" * 400)])), 1)

    def test_short_pages_join_the_next_and_tail_joins_the_previous(self):
        units = [Unit(1, 1, "제목"), Unit(2, 2, "나" * 60), Unit(3, 3, ""), Unit(4, 4, "끝")]
        chunks = material_chunks(units, "pdf")
        self.assertEqual([(c.start, c.end) for c in chunks], [(1, 4)])
        self.assertIn("제목", chunks[0].text)

    def test_long_page_is_split_and_keeps_its_page(self):
        chunks = material_chunks([Unit(5, 5, "\n".join("가" * 90 for _ in range(30)))], "pdf")
        self.assertGreater(len(chunks), 2)
        self.assertTrue(all(c.start == 5 and len(c.text) <= 800 for c in chunks))

    def test_locations(self):
        self.assertEqual(location("recording", "m4a", 61_000, 125_000), "녹음 01:01~02:05")
        self.assertEqual(location("material", "pdf", 6, 6), "6쪽")
        self.assertEqual(location("material", "ipynb", 3, 4), "셀 3~4")
        self.assertEqual(location("material", "py", 2, 2), "줄 61~120")


class StoreTest(unittest.TestCase):
    def test_search_ranks_by_similarity_within_allowed_files(self):
        with tempfile.TemporaryDirectory() as folder:
            store = ChromaStore(Path(folder))
            store.replace(1, [Stored(1, "1쪽", 1, "가"), Stored(1, "2쪽", 2, "나")], [[1.0, 0.0], [0.0, 1.0]])
            store.replace(2, [Stored(2, "1쪽", 1, "남")], [[1.0, 0.0]])
            found = store.search([1], [1.0, 0.0], 5)
            self.assertEqual([(h.file_id, h.location, h.start, h.text) for h in found],
                             [(1, "1쪽", 1, "가"), (1, "2쪽", 2, "나")])
            self.assertAlmostEqual(found[0].score, 1.0, places=5)
            self.assertAlmostEqual(found[1].score, 0.0, places=5)
            self.assertEqual(store.search([], [1.0, 0.0], 5), [])
            store.replace(1, [Stored(1, "3쪽", 3, "다")], [[1.0, 0.0]])
            self.assertEqual([h.text for h in store.search([1], [1.0, 0.0], 5)], ["다"])

    def test_deleted_file_is_gone_and_data_survives_reopen(self):
        with tempfile.TemporaryDirectory() as folder:
            store = ChromaStore(Path(folder))
            store.replace(1, [Stored(1, "1쪽", 1, "가")], [[1.0, 0.0]])
            store.replace(2, [Stored(2, "1쪽", 1, "남")], [[1.0, 0.0]])
            store.delete(1)
            store.delete(99)
            self.assertEqual([h.text for h in ChromaStore(Path(folder)).search([1, 2], [1.0, 0.0], 5)], ["남"])


class FakeEmbedding:
    def embed_passages(self, texts):
        return [[1.0, 0.0] for _ in texts]

    def embed_query(self, text):
        return [1.0, 0.0]


class FakeLlm:
    def __init__(self, **reply):
        self.reply = reply

    def ask_json(self, system, user, schema):
        return self.reply


def reply(coverage="full", answer="답 [1]", citations=(1,), code="", missing=""):
    return FakeLlm(coverage=coverage, answer=answer, citations=list(citations), code=code, missing=missing)


class AnswerTest(unittest.TestCase):
    def ask(self, llm, file_ids=(1,)):
        with tempfile.TemporaryDirectory() as folder:
            store = ChromaStore(Path(folder))
            rag.index(1, "material", "pdf", "과목", [Unit(6, 6, "스택은 나중에 넣은 것이 먼저 나온다" * 3)],
                      FakeEmbedding(), store)
            return rag.answer("순서는?", list(file_ids), FakeEmbedding(), store, llm)

    def test_valid_citation_is_returned_and_invalid_marker_removed(self):
        coverage, text, cited = self.ask(reply(answer="후입선출 [1] [9]", citations=(1, 9)))
        self.assertEqual((coverage, text), ("full", "후입선출 [1]"))
        self.assertEqual([(n, h.location) for n, h in cited], [(1, "6쪽")])

    def test_partial_answer_is_announced_by_code(self):
        coverage, text, _ = self.ask(reply("partial", missing="작동 방식"))
        self.assertEqual(coverage, "partial")
        self.assertTrue(text.startswith(rag.PARTIAL_NOTICE))
        self.assertIn("자료에 설명이 없는 부분: 작동 방식", text)

    def test_code_not_in_sources_is_flagged(self):
        self.assertNotIn("확인되지 않습니다", self.ask(reply(code="스택은 나중에 넣은 것이"))[1])
        self.assertIn("확인되지 않습니다", self.ask(reply(code="def push(self, x):"))[1])

    def test_answer_without_real_source_is_refused(self):
        for llm in (reply(citations=(7,)), reply("none")):
            self.assertEqual(self.ask(llm), ("none", rag.REFUSAL, []))

    def test_broken_reply_is_asked_again_with_single_quotes(self):
        asked = []

        class Flaky:
            def ask_json(self, system, user, schema):
                asked.append(user)
                if len(asked) == 1:
                    raise MalformedReply("깨짐")
                return {"ok": True}

        self.assertEqual(rag.ask_safely(Flaky(), "s", 'setwd("")', {}), {"ok": True})
        self.assertEqual(asked, ['setwd("")', "setwd('')"])

    def test_no_searchable_file_is_refused_without_llm(self):
        self.assertEqual(self.ask(None, file_ids=()), ("none", rag.REFUSAL, []))


if __name__ == "__main__":
    unittest.main()
