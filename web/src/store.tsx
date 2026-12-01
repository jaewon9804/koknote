import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { api } from './api'
import { isAutoNote, autoNoteFile } from './notes'
import type { CourseView, FileView, FolderView, NoteView } from './types'

interface Data {
  courses: CourseView[]
  /** 과목 이름별 노트. 새 노트로 바뀐 옛 노트도 들어 있다. */
  notes: Record<string, NoteView[]>
  loaded: boolean
  error: string | null
}

const Context = createContext<(Data & { refresh: () => Promise<void> }) | null>(null)

const POLL_MS = 4000
/** 업로드 주소의 유효 시간(서버 설정 upload-ttl)과 같다. */
const TICKET_MS = 15 * 60_000
const NOTE_WAIT_MS = 10 * 60_000

/** 주소만 만들고 파일을 보내지 않은 채 시간이 지난 것은 보여 주지 않는다. */
export function visibleFiles(folder: FolderView): FileView[] {
  return folder.files.filter(
    (file) => file.status !== 'WAITING_UPLOAD' || Date.now() - Date.parse(file.createdAt) < TICKET_MS,
  )
}

/** 처리 중인 파일이나 곧 생길 노트가 있으면 주기적으로 다시 읽는다. */
function busy({ courses, notes }: Data): boolean {
  return courses.some((course) =>
    course.folders.some((folder) =>
      visibleFiles(folder).some((file) => {
        if (file.status === 'UPLOADED' || file.status === 'PROCESSING' || file.status === 'WAITING_UPLOAD') return true
        return (
          file.kind === 'RECORDING' &&
          file.status === 'DONE' &&
          !file.message &&
          Date.now() - Date.parse(file.createdAt) < NOTE_WAIT_MS &&
          !(notes[course.course] ?? []).some((n) => isAutoNote(n.title) && autoNoteFile(n.title) === file.name)
        )
      }),
    ),
  )
}

export function DataProvider({ children }: { children: ReactNode }) {
  const [data, setData] = useState<Data>({ courses: [], notes: {}, loaded: false, error: null })
  const queue = useRef<Promise<void>>(Promise.resolve())
  const waiting = useRef(false)

  const load = useCallback(async () => {
    waiting.current = false
    try {
      const courses = await api.lectures()
      const entries = await Promise.all(courses.map(async (c) => [c.course, await api.notes(c.course)] as const))
      setData({ courses, notes: Object.fromEntries(entries), loaded: true, error: null })
    } catch (error) {
      setData((old) => ({ ...old, loaded: true, error: (error as Error).message }))
    }
  }, [])

  // 진행 중인 요청이 끝난 뒤 한 번 더 읽어, 저장 직후의 변경이 빠지지 않게 한다. 대기는 하나만 둔다.
  const refresh = useCallback(() => {
    if (!waiting.current) {
      waiting.current = true
      queue.current = queue.current.then(load)
    }
    return queue.current
  }, [load])

  const polling = data.error !== null || busy(data)

  useEffect(() => {
    void refresh()
    const onMove = () => void refresh()
    window.addEventListener('hashchange', onMove)
    return () => window.removeEventListener('hashchange', onMove)
  }, [refresh])

  useEffect(() => {
    if (!polling) return
    const timer = setInterval(() => void refresh(), POLL_MS)
    return () => clearInterval(timer)
  }, [polling, refresh])

  const value = useMemo(() => ({ ...data, refresh }), [data, refresh])
  return <Context.Provider value={value}>{children}</Context.Provider>
}

export function useData() {
  const value = useContext(Context)
  if (!value) throw new Error('DataProvider 가 없습니다.')
  return value
}

export interface Located {
  course: string
  week: number
  file: FileView
}

export function findFile(courses: CourseView[], id: number): Located | null {
  for (const course of courses) {
    for (const folder of course.folders) {
      const file = folder.files.find((f) => f.id === id)
      if (file) return { course: course.course, week: folder.week, file }
    }
  }
  return null
}

/** 자동 정리 노트가 가리키는 녹음. 같은 이름이 여럿이면 가장 나중에 올린 것. */
export function noteSource(courses: CourseView[], course: string, note: NoteView): FileView | null {
  if (!isAutoNote(note.title)) return null
  const folders = courses.find((c) => c.course === course)?.folders ?? []
  const matches = folders
    .filter((folder) => note.weeks.includes(folder.week))
    .flatMap((folder) => folder.files)
    .filter((file) => file.kind === 'RECORDING' && file.status === 'DONE' && file.name === autoNoteFile(note.title))
  // 노트보다 먼저 올라온 녹음 중 마지막 것이 그 노트의 녹음이다.
  const earlier = matches.filter((file) => Date.parse(file.createdAt) <= Date.parse(note.createdAt))
  return (earlier.length ? earlier : matches).sort((a, b) => b.id - a.id)[0] ?? null
}
