import { useState } from 'react'
import type { Range } from '../api'
import { weekLabel } from '../notes'
import { useData } from '../store'

const memory = new Map<string, unknown>()

/** 다른 화면에 다녀와도 남는 값(찾은 결과, 고른 과목). 새로 고치면 사라진다. */
export function useKept<T>(key: string, initial: T): [T, (value: T) => void] {
  const [value, setValue] = useState<T>(() => (memory.has(key) ? (memory.get(key) as T) : initial))
  return [
    value,
    (next: T) => {
      memory.set(key, next)
      setValue(next)
    },
  ]
}

let visited = ''

/** 문서에서 마지막으로 본 과목. 검색·시험 정보·요약 노트는 이 과목부터 보여 준다. */
export function rememberCourse(course: string) {
  visited = course
}

/** 고른 과목이 없거나 사라졌으면 마지막으로 본 과목, 그것도 없으면 녹음·자료가 있는 첫 과목을 쓴다. */
export function useCourse(chosen: string): string {
  const { courses } = useData()
  const known = [chosen, visited].find((name) => courses.some((c) => c.course === name))
  if (known) return known
  const filled = courses.find((c) => c.folders.some((f) => f.files.length > 0))
  return (filled ?? courses[0])?.course ?? ''
}

export function CourseSelect({ value, onChange }: { value: string; onChange: (course: string) => void }) {
  const { courses } = useData()
  return (
    <select aria-label="과목" value={value} onChange={(e) => onChange(e.target.value)}>
      {courses.map((c) => (
        <option key={c.course}>{c.course}</option>
      ))}
    </select>
  )
}

/** 비워 두면(null) 처음 주차부터, 마지막 주차까지다. 과목 공통 자료는 서버가 항상 포함한다. */
export function WeekRange({ course, value, onChange }: { course: string; value: Range; onChange: (range: Range) => void }) {
  const { courses } = useData()
  const weeks = courses.find((c) => c.course === course)?.folders.map((f) => f.week).filter((w) => w > 0) ?? []
  const select = (label: string, key: keyof Range, empty: string) => (
    <select
      aria-label={label}
      value={value[key] ?? ''}
      onChange={(e) => onChange({ ...value, [key]: e.target.value === '' ? null : Number(e.target.value) })}
    >
      <option value="">{empty}</option>
      {weeks.map((week) => (
        <option key={week} value={week}>
          {weekLabel(week)}
        </option>
      ))}
    </select>
  )
  return (
    <>
      {select('시작 주차', 'fromWeek', '처음')}
      <span>부터</span>
      {select('끝 주차', 'toWeek', '마지막')}
      <span>까지</span>
    </>
  )
}

/** 주차 범위에 한 주라도 걸치는지. 서버의 노트 조회와 같은 기준. */
export const inRange = (weeks: number[], { fromWeek, toWeek }: Range) =>
  weeks.some((week) => week >= (fromWeek ?? 0) && week <= (toWeek ?? 30))
