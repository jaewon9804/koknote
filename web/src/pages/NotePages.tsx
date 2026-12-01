import { useState, type FormEvent } from 'react'
import Markdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { api, type Range } from '../api'
import { CourseSelect, inRange, useCourse, useKept, WeekRange } from '../components/pickers'
import { Crumbs, folderCrumbs, Source, toast } from '../components/ui'
import { clock, day, noteTitle, parseAutoNote, weekLabel, weeksLabel } from '../notes'
import { go, href, spot } from '../route'
import { noteSource, useData } from '../store'
import { Card, noteCard } from './Documents'

export function NotePage({ course, id }: { course: string; id: number }) {
  const { courses, notes, loaded, error } = useData()
  const all = notes[course] ?? []
  const note = all.find((n) => n.id === id)
  if (!note) return <p className="empty">{!loaded ? '불러오는 중입니다…' : error ?? '없는 노트입니다.'}</p>

  const auto = parseAutoNote(note.content)
  const source = noteSource(courses, course, note)
  const older = all.filter((n) => n.replacedById === note.id)
  const week = note.weeks.length === 1 ? note.weeks[0] : undefined
  const at = (ms: number) => (source ? spot(source.id, { at: ms }) : href.note(course, note.id))

  return (
    <>
      <Crumbs items={folderCrumbs(course, week, noteTitle(note.title))} />
      <div className="detail">
        <h2 className="title">{noteTitle(note.title)}</h2>
        <p className="sub">{weeksLabel(note.weeks)} · {day(note.createdAt)}{auto && ' · 자동으로 만든 노트라 전사 오류가 들어갈 수 있습니다.'}</p>
        {note.replacedById !== null && (
          <p className="notice">새 노트로 바뀐 이전 버전입니다. <a href={href.note(course, note.replacedById)}>새 노트 보기</a></p>
        )}
        {auto ? (
          <div className="split">
            <section>
              <h2>시험에 대해 말한 곳</h2>
              <p className="sub">녹음에서 한 말 그대로입니다. 정해 둔 단어로 찾아 빠진 것이 있을 수 있습니다.</p>
              {auto.mentions.length === 0 && <p className="empty">찾은 말이 없습니다.</p>}
              {auto.mentions.map((m) => (
                <Source key={m.at} to={at(m.at)} label={clock(m.at)} text={`“${m.quote}”`} action={source ? '듣기 ▶' : ''} />
              ))}
            </section>
            <section>
              <h2>다룬 내용</h2>
              {auto.topics.map((topic, i) => (
                <details key={i} open={i === 0}>
                  <summary><time>{clock(topic.at)}</time>{topic.title}</summary>
                  <p>{topic.summary}</p>
                  {source && <Source to={at(topic.at)} label={clock(topic.at)} text="이 설명 듣기" action="듣기 ▶" />}
                </details>
              ))}
            </section>
          </div>
        ) : (
          <article className="sheet markdown">
            <Markdown remarkPlugins={[remarkGfm]}>{note.content}</Markdown>
          </article>
        )}
        {older.length > 0 && (
          <>
            <h2>이전 버전</h2>
            <ul>
              {older.map((n) => <li key={n.id}><a href={href.note(course, n.id)}>{noteTitle(n.title)}</a> · {day(n.createdAt)}</li>)}
            </ul>
          </>
        )}
      </div>
    </>
  )
}

/** 저장된 노트를 주차 범위로 모아 본다. */
export function NotesPage() {
  const { notes, loaded } = useData()
  const [chosen, setChosen] = useKept('notes.course', '')
  const [range, setRange] = useKept<Range>('notes.range', { fromWeek: null, toWeek: null })
  const course = useCourse(chosen)
  const found = (notes[course] ?? [])
    .filter((n) => n.replacedById === null && inRange(n.weeks, range))
    .sort((a, b) => a.weeks[0] - b.weeks[0] || a.id - b.id)
  return (
    <div className="detail">
      <h2 className="title">요약 노트</h2>
      <p className="sub">녹음을 올리면 자동으로 만든 노트와, 직접 쓰거나 AI가 저장한 노트를 주차 순서로 모읍니다.</p>
      <div className="bar">
        <CourseSelect value={course} onChange={(c) => { setChosen(c); setRange({ fromWeek: null, toWeek: null }) }} />
        <WeekRange course={course} value={range} onChange={setRange} />
      </div>
      {found.length === 0
        ? <p className="empty">{loaded ? '이 범위에 저장된 노트가 없습니다.' : '불러오는 중입니다…'}</p>
        : <div className="grid">{found.map((n) => <Card key={n.id} item={noteCard(course, n)} />)}</div>}
      <p className="say">여러 주차를 하나로 정리하려면, 연결한 AI에게 “{course || '과목'} 3주차부터 6주차까지 정리 노트를 만들어 저장해 줘”라고 말해 보세요.</p>
    </div>
  )
}

export function WritePage({ course, week }: { course: string; week: number }) {
  const { refresh } = useData()
  const [title, setTitle] = useState('')
  const [content, setContent] = useState('')
  const [saving, setSaving] = useState(false)

  async function save(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      await api.saveNote(course, [week], title.trim(), content.trim())
      await refresh()
      toast('저장했습니다.')
      go(href.week(course, week))
    } catch (error) {
      toast((error as Error).message)
      setSaving(false)
    }
  }

  return (
    <>
      <Crumbs items={folderCrumbs(course, week, '새 노트')} />
      <div className="detail narrow">
        <h2 className="title">새 노트 쓰기</h2>
        <p className="sub">{course} {weekLabel(week)}에 저장합니다. 마크다운으로 쓸 수 있습니다.</p>
        <form className="write" onSubmit={save}>
          <input className="field" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="제목" aria-label="제목" maxLength={200} />
          <textarea className="field" value={content} onChange={(e) => setContent(e.target.value)} placeholder="내용" aria-label="내용" />
          <button className="solid" disabled={saving || !title.trim() || !content.trim()}>저장</button>
        </form>
      </div>
    </>
  )
}
