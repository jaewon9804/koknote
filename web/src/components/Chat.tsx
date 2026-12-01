import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, type Range } from '../api'
import { weekLabel } from '../notes'
import type { Reply } from '../types'
import { CourseSelect, useCourse, WeekRange } from './pickers'
import { Icon, PassageLink } from './ui'

interface Turn {
  question: string
  scope: string
  reply?: Reply
  error?: string
}

const TAGS = { full: ['ok', '답함'], partial: ['warn', '일부만 있음'], none: ['bad', '근거 없음'] } as const

type Mode = 'week' | 'all' | 'range'

export function Chat({ open, onClose, course: here, week }: {
  open: boolean
  onClose: () => void
  /** 지금 보고 있는 과목과 주차. */
  course: string | null
  week: number | null
}) {
  const [chosen, setChosen] = useState('')
  const course = useCourse(chosen)
  const [mode, setMode] = useState<Mode>('all')
  const [range, setRange] = useState<Range>({ fromWeek: null, toWeek: null })
  const [turns, setTurns] = useState<Turn[]>([])
  const [text, setText] = useState('')
  const [pending, setPending] = useState(false)
  const input = useRef<HTMLInputElement>(null)
  const last = useRef<HTMLDivElement>(null)

  // 다른 폴더로 가면 질문 범위도 따라간다.
  useEffect(() => {
    if (here) setChosen(here)
    setMode(week ? 'week' : 'all')
  }, [here, week])

  useEffect(() => {
    if (open && innerWidth > 600) input.current?.focus()
  }, [open])

  useEffect(() => {
    last.current?.scrollIntoView({ block: 'start' })
  }, [turns])

  useEffect(() => {
    if (!open) return
    const key = (event: KeyboardEvent) => event.key === 'Escape' && onClose()
    document.addEventListener('keydown', key)
    return () => document.removeEventListener('keydown', key)
  }, [open, onClose])

  // '이번 주'는 지금 보는 폴더의 과목에서만 쓴다.
  const weekHere = week && course === here ? week : null
  const active: Mode = mode === 'week' && !weekHere ? 'all' : mode

  async function ask(event: FormEvent) {
    event.preventDefault()
    const question = text.trim()
    if (!question || pending || !course) return
    const asked: Range =
      active === 'week' ? { fromWeek: weekHere, toWeek: weekHere }
        : active === 'range' ? range
          : { fromWeek: null, toWeek: null }
    const scope = active === 'week' ? `${course} ${weekLabel(weekHere!)}`
      : active === 'range' ? `${course} ${asked.fromWeek ?? '처음'}~${asked.toWeek ?? '마지막'}주차` : `${course} 전체`
    const index = turns.length
    setTurns([...turns, { question, scope }])
    setText('')
    setPending(true)
    const finish = (result: Partial<Turn>) =>
      setTurns((old) => old.map((turn, i) => (i === index ? { ...turn, ...result } : turn)))
    try {
      finish({ reply: await api.ask(course, question, asked) })
    } catch (error) {
      finish({ error: (error as Error).message })
    } finally {
      setPending(false)
    }
  }

  const choice = (key: Mode, label: string) => (
    <button type="button" className={active === key ? 'on' : ''} aria-pressed={active === key} onClick={() => setMode(key)}>
      {label}
    </button>
  )
  const closeOnNarrow = () => innerWidth < 1100 && onClose()

  return (
    <aside className="chat" aria-label="질문하기" hidden={!open}>
      <header>
        <b>질문하기</b>
        <button type="button" onClick={onClose} aria-label="닫기">
          <Icon name="x" />
        </button>
      </header>
      <div className="scope">
        <CourseSelect value={course} onChange={setChosen} />
        {weekHere && choice('week', weekLabel(weekHere))}
        {choice('all', '과목 전체')}
        {choice('range', '주차 선택')}
        {active === 'range' && (
          <div className="bar">
            <WeekRange course={course} value={range} onChange={setRange} />
          </div>
        )}
      </div>
      <div className="log" aria-live="polite">
        <div className="bot">수업 녹음과 자료에서 답을 찾아 출처와 함께 알려 줍니다. 질문마다 따로 답합니다.</div>
        {turns.map((turn, i) => (
          <div key={i} ref={i === turns.length - 1 ? last : undefined} className="turn">
            <div className="me">{turn.question}</div>
            <div className="bot">
              {!turn.reply && !turn.error && <p>답을 찾는 중입니다…</p>}
              {turn.error && <p className="error">{turn.error}</p>}
              {turn.reply && (
                <>
                  <span className={`tag ${TAGS[turn.reply.coverage]?.[0] ?? 'warn'}`}>
                    {TAGS[turn.reply.coverage]?.[1] ?? '답함'}
                  </span>
                  <p>{turn.reply.answer}</p>
                  {turn.reply.hint && <p className="sub">{turn.reply.hint}</p>}
                </>
              )}
              <p className="sub">{turn.scope}에서 찾음</p>
            </div>
            {turn.reply?.sources.map((source) => (
              <PassageLink key={`${source.number}-${source.fileId}-${source.location}`} passage={source} onClick={closeOnNarrow} />
            ))}
          </div>
        ))}
      </div>
      <form className="ask" onSubmit={ask}>
        <input
          ref={input}
          value={text}
          onChange={(e) => setText(e.target.value)}
          maxLength={500}
          placeholder={course ? '궁금한 것을 물어보세요' : '먼저 과목을 만들어 주세요'}
          aria-label="질문"
          autoComplete="off"
        />
        <button disabled={pending || !text.trim() || !course}>보내기</button>
      </form>
    </aside>
  )
}
