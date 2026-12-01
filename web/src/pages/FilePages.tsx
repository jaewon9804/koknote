import { memo, useCallback, useEffect, useMemo, useRef, useState, type MouseEvent } from 'react'
import { api, contentUrl } from '../api'
import { Crumbs, folderCrumbs, TimeChip } from '../components/ui'
import { clock, parseAutoNote, segmentAt, silentGaps, withoutImages } from '../notes'
import { href } from '../route'
import { findFile, noteSource, useData, type Located } from '../store'
import type { PageView, Segment } from '../types'

interface Target {
  at: number | null
  location: string | null
  /** 같은 곳을 다시 눌렀을 때도 옮겨 가도록 주소마다 다른 값. */
  seekKey: string
}

export function FilePage({ id, ...target }: Target & { id: number }) {
  const { courses, loaded, error } = useData()
  const found = findFile(courses, id)
  if (!found) return <p className="empty">{!loaded ? '불러오는 중입니다…' : error ?? '없는 파일입니다.'}</p>
  const { course, week, file } = found
  return (
    <>
      <Crumbs items={folderCrumbs(course, week, file.name)} />
      {file.status !== 'DONE' ? <p className="empty">아직 처리가 끝나지 않았습니다.</p>
        : file.kind === 'RECORDING' ? <Recording key={id} {...found} {...target} />
          : <Material key={id} {...found} {...target} />}
    </>
  )
}

const Quiet = ({ ms }: { ms: number }) =>
  ms > 30_000 ? <div className="skip">말이 없는 시간 약 {Math.max(1, Math.round(ms / 60_000))}분</div> : null

const Lines = memo(function Lines({ segments, end, current, onPick }: {
  segments: Segment[]
  /** 녹음 길이. 마지막 말 뒤의 조용한 시간을 알려 준다. */
  end: number
  current: number
  onPick: (ms: number) => void
}) {
  return (
    <>
      {segments.map((segment, i) => (
        <div key={i}>
          <Quiet ms={segment.startMs - (i ? segments[i - 1].endMs : 0)} />
          <button type="button" data-line={i} className={i === current ? 'line on' : 'line'} onClick={() => onPick(segment.startMs)}>
            <time>{clock(segment.startMs)}</time>
            <span>{segment.text}</span>
          </button>
        </div>
      ))}
      <Quiet ms={end - segments[segments.length - 1].endMs} />
    </>
  )
})

function Recording({ course, file, at, seekKey }: Located & Target) {
  const { courses, notes } = useData()
  const [segments, setSegments] = useState<Segment[] | null>(null)
  const [failure, setFailure] = useState<string | null>(null)
  const [now, setNow] = useState(0)
  const [playing, setPlaying] = useState(false)
  const [started, setStarted] = useState(false)
  const [audioMs, setAudioMs] = useState<number | null>(null)
  const audio = useRef<HTMLAudioElement>(null)

  useEffect(() => {
    api.segments(file.id).then(setSegments).catch((e: Error) => setFailure(e.message))
  }, [file.id])

  // 이 녹음의 가장 최근 요약 노트. 시험에 대해 말한 곳을 표시하는 데 쓴다.
  const note = useMemo(
    () => (notes[course] ?? []).filter((n) => noteSource(courses, course, n)?.id === file.id).at(-1),
    [notes, courses, course, file.id],
  )
  const mentions = useMemo(() => (note ? parseAutoNote(note.content)?.mentions ?? [] : []), [note])
  // 서버의 durationMs 는 마지막 말이 끝난 시각이다. 파일 길이를 읽으면 그 값을 쓴다.
  const total = audioMs ?? file.durationMs ?? segments?.at(-1)?.endMs ?? 0
  const gaps = useMemo(() => silentGaps(segments ?? [], total), [segments, total])

  const seek = useCallback((ms: number, play: boolean) => {
    const player = audio.current
    if (!player) return
    player.currentTime = ms / 1000
    setNow(ms)
    setStarted(true)
    if (play) player.play().catch(() => {})
  }, [])
  const pick = useCallback((ms: number) => seek(ms, true), [seek])

  // 다른 화면이나 시험 언급의 시각을 눌러 들어온 경우
  const ready = segments !== null
  useEffect(() => {
    if (at === null || !ready) return
    seek(at, true)
    const index = segmentAt(segments!, at)
    document.querySelector(`[data-line="${Math.max(0, index)}"]`)?.scrollIntoView({ block: 'center' })
    // segments 는 ready 가 될 때 한 번 정해진다.
  }, [at, seekKey, ready, seek])

  const toggle = () => {
    const player = audio.current!
    setStarted(true)
    if (player.paused) player.play().catch(() => setFailure('이 브라우저에서 재생하지 못했습니다.'))
    else player.pause()
  }
  const percent = (ms: number) => `${total ? Math.min(100, (ms / total) * 100) : 0}%`
  const jump = (event: MouseEvent<HTMLDivElement>) => {
    const box = event.currentTarget.getBoundingClientRect()
    seek(((event.clientX - box.left) / box.width) * total, true)
  }
  const current = started && segments ? segmentAt(segments, now) : -1

  return (
    <div className="detail">
      <h2 className="title">{file.name}</h2>
      <p className="sub">문장을 누르면 그 시각부터 재생합니다. 전사에는 오류가 있을 수 있습니다.</p>
      {file.message && <p className="notice">{file.message}</p>}
      {failure && <p className="notice">{failure}</p>}
      <audio
        ref={audio}
        src={contentUrl(file.id)}
        preload="metadata"
        onDurationChange={(e) => {
          const seconds = e.currentTarget.duration
          if (Number.isFinite(seconds)) setAudioMs(seconds * 1000)
        }}
        onTimeUpdate={(e) => setNow(e.currentTarget.currentTime * 1000)}
        onPlay={() => setPlaying(true)}
        onPause={() => setPlaying(false)}
        onError={() => setFailure('녹음 파일을 재생하지 못했습니다.')}
      />
      <div className="split rec">
        <div className="player">
          <div className="controls">
            <button type="button" className="play" onClick={toggle}>{playing ? '■ 멈춤' : '▶ 재생'}</button>
            <button type="button" onClick={() => seek(Math.max(0, now - 10_000), playing)}>10초 뒤로</button>
            <button type="button" onClick={() => seek(Math.min(total, now + 10_000), playing)}>10초 앞으로</button>
            <span className="clock">{clock(now)} / {clock(total)}</span>
          </div>
          <div className="timeline" onClick={jump} aria-label="녹음 전체 위치">
            {gaps.map(([a, b]) => <div key={a} className="gap" style={{ left: percent(a), width: percent(b - a) }} />)}
            {mentions.map((m) => <div key={m.at} className="exam" style={{ left: percent(m.at) }} />)}
            <div className="head" style={{ left: percent(now) }} />
          </div>
          <div className="legend">
            <span><i className="mark" />시험에 대한 말</span>
            <span><i className="quiet" />말이 없는 시간</span>
          </div>
          {note && (
            <div className="marks">
              {mentions.length > 0 && (
                <>
                  <span>시험에 대해 말한 곳</span>
                  <div>{mentions.map((m) => <TimeChip key={m.at} fileId={file.id} at={m.at} />)}</div>
                </>
              )}
              <a className="button" href={href.note(course, note.id)}>요약 노트 보기</a>
            </div>
          )}
        </div>
        <div className="lines">
          {segments === null ? <p className="empty">{failure ?? '전사를 불러오는 중입니다…'}</p>
            : segments.length === 0 ? <p className="empty">전사된 말이 없습니다.</p>
              : <Lines segments={segments} end={total} current={current} onPick={pick} />}
        </div>
      </div>
    </div>
  )
}

function Material({ file, location, seekKey }: Located & Target) {
  const [pages, setPages] = useState<PageView[] | null>(null)
  const [failure, setFailure] = useState<string | null>(null)

  useEffect(() => {
    api.pages(file.id).then(setPages).catch((e: Error) => setFailure(e.message))
  }, [file.id])

  useEffect(() => {
    if (pages && location) document.querySelector('.sheet.on')?.scrollIntoView({ block: 'center' })
  }, [pages, location, seekKey])

  const pdf = file.name.toLowerCase().endsWith('.pdf')
  const page = pages?.find((p) => p.location === location)
  return (
    <div className="detail">
      <h2 className="title">{file.name}</h2>
      <p className="sub">원본에서 뽑은 글입니다. 그림과 배치는 원본에서 확인하세요.</p>
      <a className="button" href={contentUrl(file.id) + (pdf && page ? `#page=${page.number}` : '')} target="_blank" rel="noreferrer">
        원본 {pdf ? 'PDF' : '파일'} 열기
      </a>
      {file.message && <p className="notice">{file.message}</p>}
      {pages === null ? <p className="empty">{failure ?? '불러오는 중입니다…'}</p> : (
        <div className="cards">
          {pages.map((p) => (
            <section key={p.number} className={p.location === location ? 'sheet on' : 'sheet'}>
              <b>{p.location}</b>
              <pre>{withoutImages(p.text)}</pre>
            </section>
          ))}
        </div>
      )}
    </div>
  )
}
