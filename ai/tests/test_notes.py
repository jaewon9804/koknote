import unittest

from app import notes
from app.chunking import Unit


class FakeLlm:
    def __init__(self, topics=()):
        self.reply, self.calls = {"topics": list(topics)}, 0

    def ask_json(self, system, user, schema):
        self.calls += 1
        return self.reply


class NotesTest(unittest.TestCase):
    def test_topic_time_comes_from_the_segment_and_bad_numbers_are_dropped(self):
        segments = [Unit(65_000, 66_000, "오늘은 스택을 배웁니다")]
        text = notes.write(segments, FakeLlm(topics=[
            {"title": "스택", "summary": "설명", "segment": 0}, {"title": "없는 곳", "summary": "x", "segment": 9}]))
        self.assertIn("### 스택 [01:05]", text)
        self.assertNotIn("없는 곳", text)

    def test_every_exam_mention_is_found_by_code_and_close_ones_are_grouped(self):
        segments = [Unit(0, 1, "빈칸 채우기가 있어"), Unit(20_000, 1, "시험은 6장까지야"), Unit(40_000, 1, "스택은"),
                    Unit(300_000, 1, "다음 설명"), Unit(900_000, 1, "과제는 다음 주까지"), Unit(950_000, 1, "끝")]
        found = notes.exam_mentions(segments)
        self.assertEqual(len(found), 2)
        self.assertEqual(found[0], "- [00:00] “빈칸 채우기가 있어 시험은 6장까지야 스택은”")
        self.assertTrue(found[1].startswith("- [15:00] “과제는"))

    def test_long_quote_is_shortened_and_nothing_to_say_is_empty(self):
        self.assertTrue(notes.exam_mentions([Unit(0, 1, "시험 " + "가" * 700)])[0].endswith("…”"))
        self.assertEqual(notes.write([Unit(0, 1, "안녕하세요")], FakeLlm()), "")

    def test_long_recording_is_split_into_parts(self):
        llm = FakeLlm()
        self.assertEqual(notes.write([Unit(i, i, "가" * 1000) for i in range(20)], llm), "")
        self.assertEqual(llm.calls, 3)


if __name__ == "__main__":
    unittest.main()
