import { useState, type FormEvent } from 'react'
import { api, sendFile, type Range } from '../api'
import { CourseSelect, inRange, useCourse, useKept, WeekRange } from '../components/pickers'
import { PassageLink, Source, toast } from '../components/ui'
import { DropZone } from '../components/UploadModal'
import { clock, isAutoNote, parseAutoNote, weekLabel } from '../notes'
import { href, spot } from '../route'
import { noteSource, useData } from '../store'
import type { Found, NoteView } from '../types'

const ALL: Range = { fromWeek: null, toWeek: null }

export function SearchPage() {
  const [chosen, setChosen] = useKept('search.course', '')
  const [range, setRange] = useKept<Range>('search.range', ALL)
  const [word, setWord] = useKept('search.word', '')
  const [found, setFound] = useKept<Found | null>('search.found', null)
  const [busy, setBusy] = useState(false)
  const course = useCourse(chosen)

  async function find(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    try {
      setFound(await api.search(course, word.trim(), range))
    } catch (error) {
      toast((error as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="detail narrow">
      <h2 className="title">내용 검색</h2>
      <p className="sub">녹음에서 한 말과 자료의 글에서 뜻이 가까운 곳을 찾습니다. 답을 만들지 않고 찾은 곳만 보여 줍니다.</p>
      <div className="bar">
        <CourseSelect value={course} onChange={(c) => { setChosen(c); setRange(ALL); setFound(null) }} />
        <WeekRange course={course} value={range} onChange={setRange} />
      </div>
      <form className="bar" onSubmit={find}>
        <input className="field grow" value={word} onChange={(e) => setWord(e.target.value)} maxLength={500} placeholder="예: 연결 리스트" aria-label="찾을 내용" autoComplete="off" />
        <button className="solid" disabled={busy || !word.trim() || !course}>{busy ? '찾는 중…' : '찾기'}</button>
      </form>
      {found && (
        <>
          {found.hint && <p className="notice">{found.hint}</p>}
          {found.passages.length === 0 && <p className="empty">찾은 곳이 없습니다.</p>}
          {found.passages.map((p, i) => <PassageLink key={i} passage={p} />)}
          {found.passages.length > 0 && <p className="sub">가까운 순서로 최대 6곳입니다. 질문과 관련 없는 곳이 섞일 수 있습니다.</p>}
        </>
      )}
    </div>
  )
}

export function ExamPage() {
  const { courses, notes, loaded } = useData()
  const [chosen, setChosen] = useKept('exam.course', '')
  const [range, setRange] = useKept<Range>('exam.range', ALL)
  const course = useCourse(chosen)

  // 녹음에서 한 말 그대로이므로, AI가 새 노트로 바꾼 뒤에도 녹음별 가장 최근 자동 노트를 쓴다.
  const latest = new Map<string, NoteView>()
  for (const note of notes[course] ?? []) {
    if (!isAutoNote(note.title) || !inRange(note.weeks, range)) continue
    const key = `${note.weeks.join(',')}/${note.title}`
    if ((latest.get(key)?.id ?? 0) < note.id) latest.set(key, note)
  }
  const groups = [...latest.values()]
    .sort((a, b) => a.weeks[0] - b.weeks[0] || a.id - b.id)
    .map((note) => ({ note, source: noteSource(courses, course, note), mentions: parseAutoNote(note.content)?.mentions ?? [] }))
    .filter((g) => g.mentions.length > 0)

  return (
    <div className="detail">
      <h2 className="title">시험 정보</h2>
      <p className="sub">여러 주차의 녹음에서 시험·평가를 말한 곳을 한 번에 봅니다. 정해 둔 단어로 찾기 때문에 빠지거나 상관없는 말이 섞일 수 있습니다.</p>
      <div className="bar">
        <CourseSelect value={course} onChange={(c) => { setChosen(c); setRange(ALL) }} />
        <WeekRange course={course} value={range} onChange={setRange} />
      </div>
      {groups.length === 0 && <p className="empty">{loaded ? '이 범위의 녹음에서 찾은 말이 없습니다.' : '불러오는 중입니다…'}</p>}
      <div className="cards">
        {groups.map(({ note, source, mentions }) => (
          <section key={note.id}>
            <h2>{weekLabel(note.weeks[0])} · {source?.name ?? note.title}</h2>
            {mentions.map((m) => (
              <Source key={m.at} to={source ? spot(source.id, { at: m.at }) : href.note(course, note.id)}
                label={clock(m.at)} text={`“${m.quote}”`} action={source ? '듣기 ▶' : '노트 →'} />
            ))}
          </section>
        ))}
      </div>
    </div>
  )
}

const CONFIG = '{"mcpServers":{"koknote":{"type":"http","url":"http://localhost:8080/mcp"}}}'

export function ConnectPage() {
  const copy = () =>
    (navigator.clipboard ? navigator.clipboard.writeText(CONFIG) : Promise.reject())
      .then(() => toast('복사했습니다.'), () => toast('복사하지 못했습니다. 글자를 선택해 복사하세요.'))
  return (
    <div className="detail">
      <h2 className="title">AI 연결 (MCP)</h2>
      <p className="sub">쓰던 AI에 콕노트를 연결하면, 화면을 누르지 않고 말로 시킬 수 있습니다. 지금은 이 컴퓨터에서만 연결됩니다.</p>
      <div className="split">
        <section>
          <h2>1. 설정 파일에 넣기</h2>
          <p className="sub">Claude Code 는 작업 폴더의 .mcp.json 에 넣습니다.</p>
          <pre className="code">{CONFIG}</pre>
          <button type="button" onClick={copy}>설정 복사</button>
          <h2>AI가 파일을 직접 못 보낼 때</h2>
          <p>AI가 업로드 링크를 알려 줍니다. 링크를 열어 파일을 놓으면 됩니다. 15분 동안 한 번 쓸 수 있습니다.</p>
        </section>
        <section>
          <h2>2. 이렇게 말해 보세요</h2>
          <div className="say">“이 녹음 파일을 자료구조 7주차에 올려 줘”</div>
          <div className="say">“6주차에서 교수님이 시험 얘기한 부분 찾아 줘”</div>
          <div className="say">“3주차부터 6주차까지 정리 노트를 만들어 저장해 줘”</div>
          <h2>AI가 할 수 있는 일</h2>
          <p>과목·녹음 목록 보기, 폴더 만들기, 파일 올리기, 전사 읽기, 자료 읽기, 내용 검색, 노트 읽기, 노트 저장. <b>삭제는 할 수 없습니다.</b></p>
        </section>
      </div>
    </div>
  )
}

/** AI가 만든 일회용 업로드 주소로 파일 하나를 올린다. */
export function UploadLinkPage({ token }: { token: string }) {
  const { refresh } = useData()
  const [file, setFile] = useState<File | null>(null)
  const [rights, setRights] = useState(false)
  const [state, setState] = useState<{ text: string; done: boolean; sending: boolean }>({ text: '', done: false, sending: false })

  async function send() {
    setState({ text: '올리는 중…', done: false, sending: true })
    try {
      await sendFile(`/api/uploads/${encodeURIComponent(token)}`, file!, (ratio) =>
        setState({ text: `올리는 중… ${Math.floor(ratio * 100)}%`, done: false, sending: true }))
      setState({ text: '올렸습니다. 처리가 시작됩니다.', done: true, sending: false })
      void refresh()
    } catch (error) {
      setState({ text: (error as Error).message, done: false, sending: false })
    }
  }

  return (
    <div className="detail narrow">
      <h2 className="title">파일 올리기</h2>
      <p className="sub">AI가 만든 링크입니다. 15분 동안 한 번 쓸 수 있습니다. AI에게 말한 파일을 올려 주세요.</p>
      {!state.done && (
        <>
          <DropZone onFiles={(files) => setFile(files[0] ?? null)} disabled={state.sending} />
          {file && <p><b>{file.name}</b></p>}
          <label className="check">
            <input type="checkbox" checked={rights} onChange={(e) => setRights(e.target.checked)} />
            <span>이 자료를 이용할 권리가 있습니다.</span>
          </label>
          <button type="button" className="solid" disabled={!file || !rights || state.sending} onClick={send}>올리기</button>
        </>
      )}
      <p role="status">{state.text}</p>
      {state.done && <a className="button" href={href.home}>문서에서 확인하기</a>}
    </div>
  )
}
