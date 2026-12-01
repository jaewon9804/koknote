import type { FolderView } from './types'

// 화면 계산 중 서버 값의 모양에 기대는 것들. 테스트는 notes.test.ts.

const AUTO_SUFFIX = / 자동 정리$/

/** 녹음을 올리면 서버가 만드는 노트인지. */
export const isAutoNote = (title: string) => AUTO_SUFFIX.test(title)
export const autoNoteFile = (title: string) => title.replace(AUTO_SUFFIX, '')
/** 화면에서는 '요약 노트'로 부른다. 저장된 제목은 바꾸지 않는다. */
export const noteTitle = (title: string) => title.replace(AUTO_SUFFIX, ' 요약 노트')

export interface Mention {
  at: number
  quote: string
}

export interface Topic {
  at: number
  title: string
  summary: string
}

export interface AutoNote {
  mentions: Mention[]
  topics: Topic[]
}

const millis = (minutes: string, seconds: string) => (Number(minutes) * 60 + Number(seconds)) * 1000

/**
 * 자동 정리 노트(ai/app/notes.py 의 모양)를 나눈다. 모양이 다르면 null 을 돌려주고, 화면은 글 그대로 보여 준다.
 */
export function parseAutoNote(content: string): AutoNote | null {
  const note: AutoNote = { mentions: [], topics: [] }
  let section: 'mentions' | 'topics' | null = null
  for (const raw of content.split('\n')) {
    const line = raw.trim()
    if (!line) continue
    if (line === '## 시험·평가 관련 말 (녹음 그대로)') section = 'mentions'
    else if (line === '## 다룬 내용') section = 'topics'
    else if (section === 'mentions') {
      const found = /^- \[(\d+):(\d\d)\] “(.*)”$/.exec(line)
      if (!found) return null
      note.mentions.push({ at: millis(found[1], found[2]), quote: found[3] })
    } else if (section === 'topics') {
      const heading = /^### (.+) \[(\d+):(\d\d)\]$/.exec(line)
      if (heading) note.topics.push({ title: heading[1], at: millis(heading[2], heading[3]), summary: '' })
      else {
        const topic = note.topics.at(-1)
        if (!topic) return null
        topic.summary = topic.summary ? `${topic.summary} ${line}` : line
      }
    } else return null
  }
  if (!note.mentions.length && !note.topics.length) return null
  note.topics.sort((a, b) => a.at - b.at)
  return note
}

/** 말이 threshold 넘게 없는 구간. end(녹음 길이)를 주면 마지막 말 뒤도 본다. */
export function silentGaps(
  segments: { startMs: number; endMs: number }[],
  end = 0,
  threshold = 30_000,
): [number, number][] {
  const gaps: [number, number][] = []
  let spoken = 0
  for (const segment of segments) {
    if (segment.startMs - spoken > threshold) gaps.push([spoken, segment.startMs])
    spoken = Math.max(spoken, segment.endMs)
  }
  if (segments.length && end - spoken > threshold) gaps.push([spoken, end])
  return gaps
}

/** 시각(ms) 이하에서 시작한 마지막 문장의 번호. 없으면 -1. */
export function segmentAt(segments: { startMs: number }[], ms: number): number {
  let found = -1
  for (let i = 0; i < segments.length && segments[i].startMs <= ms; i++) found = i
  return found
}

const two = (value: number) => String(value).padStart(2, '0')

/** 서버·노트와 같은 표기(분이 60을 넘을 수 있다). */
export function clock(ms: number): string {
  const seconds = Math.floor(ms / 1000)
  return `${two(Math.floor(seconds / 60))}:${two(seconds % 60)}`
}

export function length(ms: number): string {
  const seconds = Math.floor(ms / 1000)
  const hours = Math.floor(seconds / 3600)
  const rest = `${two(Math.floor(seconds / 60) % 60)}:${two(seconds % 60)}`
  return hours ? `${hours}:${rest}` : rest
}

export function day(iso: string): string {
  const date = new Date(iso)
  return `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`
}

export const weekLabel = (week: number) => (week === 0 ? '공통 자료' : `${week}주차`)

export function weeksLabel(weeks: number[]): string {
  if (weeks.length === 1) return weekLabel(weeks[0])
  const consecutive = weeks.every((week, i) => i === 0 || week === weeks[i - 1] + 1)
  if (consecutive && weeks[0] > 0) return `${weeks[0]}~${weeks.at(-1)}주차`
  return weeks.map(weekLabel).join(', ')
}

/** 문서 변환기가 그림 자리에 남기는 표시(![image](...))는 화면에서 뺀다. */
export const withoutImages = (text: string) => text.replace(/!\[[^\]]*\](\([^)]*\)?)?\n?/g, '')

/** 카드 미리보기에 쓸, 마크다운 기호를 뺀 글. */
export function plain(markdown: string): string {
  return withoutImages(markdown)
    .replace(/^\s*(#{1,6}|[-*>]|\d+\.)\s+/gm, '')
    .replace(/[*_`]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 120)
}

/**
 * 이 폴더에 녹음을 올릴 때 용어를 참고하는 자료. 서버(ProcessingService)는 이 폴더의 자료를 먼저 쓰고
 * 남는 자리를 과목 공통(0주차) 자료로 채운다. 파일이 아직 안 온 것과 처리에 실패한 것은 빠진다.
 */
export function referenceMaterials(folders: FolderView[], folderId: number): { name: string; week: number }[] {
  const target = folders.find((f) => f.folderId === folderId)
  if (!target) return []
  const common = target.week === 0 ? [] : folders.filter((f) => f.week === 0)
  return [target, ...common].flatMap((folder) =>
    folder.files
      .filter((f) => f.kind === 'MATERIAL' && ['UPLOADED', 'PROCESSING', 'DONE'].includes(f.status))
      .map((f) => ({ name: f.name, week: folder.week })),
  )
}
