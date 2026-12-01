import assert from 'node:assert/strict'
import { test } from 'node:test'
import { clock, length, noteTitle, parseAutoNote, plain, segmentAt, silentGaps, weeksLabel } from './notes.ts'

test('자동 정리 노트를 시험 언급과 주제로 나누고 주제는 시간순으로 둔다', () => {
  const note = parseAutoNote(`## 시험·평가 관련 말 (녹음 그대로)
- [00:27] “빈칸 채우기도 있을 거야”
- [81:49] “다음 주에 시험 보고”

## 다룬 내용
### 나중 주제 [40:51]
설명 두 번째

### 처음 주제 [02:21]
설명 첫 번째
이어지는 줄`)
  assert.deepEqual(note?.mentions.map((m) => m.at), [27_000, 4_909_000])
  assert.deepEqual(note?.topics.map((t) => t.title), ['처음 주제', '나중 주제'])
  assert.equal(note?.topics[0].summary, '설명 첫 번째 이어지는 줄')
})

test('시험 언급이 없는 노트도 읽는다', () => {
  assert.equal(parseAutoNote('## 다룬 내용\n### 주제 [00:00]\n내용')?.mentions.length, 0)
})

test('다른 모양의 노트는 나누지 않는다', () => {
  assert.equal(parseAutoNote('# 총정리\n- 스택'), null)
  assert.equal(parseAutoNote('## 다룬 내용\n시각 없는 글'), null)
  assert.equal(parseAutoNote(''), null)
})

test('30초가 넘게 말이 없는 곳을 찾는다', () => {
  const gaps = silentGaps([
    { startMs: 40_000, endMs: 50_000 },
    { startMs: 60_000, endMs: 70_000 },
    { startMs: 200_000, endMs: 210_000 },
  ])
  assert.deepEqual(gaps, [[0, 40_000], [70_000, 200_000]])
})

test('녹음 길이를 알면 마지막 말 뒤의 조용한 곳도 찾는다', () => {
  const segments = [{ startMs: 0, endMs: 370_000 }]
  assert.deepEqual(silentGaps(segments, 600_000), [[370_000, 600_000]])
  assert.deepEqual(silentGaps(segments, 380_000), [])
  assert.deepEqual(silentGaps([], 600_000), [])
})

test('시각에 해당하는 문장', () => {
  const segments = [{ startMs: 1000 }, { startMs: 5000 }]
  assert.equal(segmentAt(segments, 0), -1)
  assert.equal(segmentAt(segments, 4999), 0)
  assert.equal(segmentAt(segments, 9000), 1)
})

test('표기', () => {
  assert.equal(clock(4_909_000), '81:49')
  assert.equal(length(5_012_000), '1:23:32')
  assert.equal(length(62_000), '01:02')
  assert.equal(weeksLabel([3, 4, 5]), '3~5주차')
  assert.equal(weeksLabel([0]), '공통 자료')
  assert.equal(weeksLabel([3, 6]), '3주차, 6주차')
  assert.equal(noteTitle('a.m4a 자동 정리'), 'a.m4a 요약 노트')
})

test('미리보기에서 그림 자리 표시와 마크다운 기호를 뺀다', () => {
  assert.equal(plain('6장. 스택\n![image](/image/placeholder)\n- START'), '6장. 스택 START')
  assert.equal(plain('## 제목\n![image](/image/plac'), '제목')
})
