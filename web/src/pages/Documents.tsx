import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, contentUrl } from '../api'
import { Crumbs, folderCrumbs, Icon, Menu, Modal, toast, type MenuEntry } from '../components/ui'
import { UploadModal } from '../components/UploadModal'
import { day, length, noteTitle, plain, weekLabel, weeksLabel } from '../notes'
import { go, href } from '../route'
import { useData, visibleFiles } from '../store'
import type { FileKind, FileView, NoteView } from '../types'

type Item = { key: string; name: string; date: string; first?: boolean } & (
  | { type: 'folder'; to: string }
  | { type: 'file'; file: FileView }
  | { type: 'note'; note: NoteView; to: string }
)

const stateOf = (file: FileView): [string, string] | null => {
  const working = file.kind === 'RECORDING' ? '전사 중' : '변환 중'
  switch (file.status) {
    case 'WAITING_UPLOAD': return ['warn', '업로드 대기']
    case 'UPLOADED': return ['warn', '대기 중']
    case 'PROCESSING': return ['warn', working]
    case 'FAILED': return ['bad', '실패']
    default: return null
  }
}

const latest = (dates: string[]) => dates.reduce((a, b) => (a > b ? a : b), '')

export function noteCard(course: string, note: NoteView): Item {
  return {
    type: 'note', key: `n${note.id}`, name: noteTitle(note.title), date: note.createdAt, note,
    to: href.note(course, note.id),
  }
}

/** 파형처럼 보이는 장식. 파일마다 모양만 다르다. */
const Wave = ({ seed }: { seed: number }) => (
  <div className="wave" aria-hidden="true">
    {Array.from({ length: 26 }, (_, k) => <i key={k} style={{ height: 10 + ((k * (seed + 3) * 7) % 34) }} />)}
  </div>
)

const lengths = new Map<number, number>()

/** 녹음 길이. 서버 값은 마지막 말이 끝난 시각이라 뒤에 말이 없으면 짧아서, 파일에서 읽는다. */
function Duration({ id }: { id: number }) {
  const [ms, setMs] = useState(lengths.get(id))
  useEffect(() => {
    if (lengths.has(id)) return
    const probe = new Audio()
    probe.preload = 'metadata'
    probe.onloadedmetadata = () => {
      if (!Number.isFinite(probe.duration)) return
      lengths.set(id, probe.duration * 1000)
      setMs(probe.duration * 1000)
    }
    probe.src = contentUrl(id)
    return () => {
      probe.onloadedmetadata = null
      probe.removeAttribute('src')
      probe.load()
    }
  }, [id])
  return ms === undefined ? null : <span className="dur">{length(ms)}</span>
}

export function Card({ item, onOpen, onDots }: {
  item: Item
  onOpen?: (item: Item) => void
  onDots?: (item: Item, anchor: DOMRect) => void
}) {
  let thumb, label: [string, string], to: string | undefined
  if (item.type === 'folder') {
    thumb = <div className="thumb"><Icon name="folder" /></div>
    label = ['t-folder', '폴더']
    to = item.to
  } else if (item.type === 'note') {
    thumb = (
      <div className="thumb memo">
        {plain(item.note.content)}
        <span className="state week">{weeksLabel(item.note.weeks)}</span>
      </div>
    )
    label = ['t-note', '노트']
    to = item.to
  } else {
    const { file } = item
    const state = stateOf(file)
    const badge = state && <span className={`state ${state[0]}`}>{state[1]}</span>
    if (file.kind === 'RECORDING') {
      thumb = (
        <div className="thumb">
          <Wave seed={file.id} />
          {file.status === 'DONE' && <Duration id={file.id} />}
          {badge}
        </div>
      )
      label = ['t-rec', '강의 녹음']
    } else {
      thumb = <div className="thumb slide"><span>{plain(file.preview ?? '')}</span>{badge}</div>
      label = ['t-pdf', file.name.toLowerCase().endsWith('.pdf') ? 'PDF' : '자료']
    }
    to = file.status === 'DONE' ? href.file(file.id) : undefined
  }
  const body = (
    <>
      {thumb}
      <span className="name">{item.name}</span>
      <span className="meta"><em className={label[0]}>{label[1]}</em>{item.date && day(item.date)}</span>
    </>
  )
  return (
    <div className="item">
      {to ? <a className="open" href={to}>{body}</a>
        : <button type="button" className="open" onClick={() => onOpen?.(item)}>{body}</button>}
      {item.type === 'file' && (
        <button type="button" className="dots" aria-label={`${item.name} 메뉴`}
          onClick={(e) => onDots?.(item, e.currentTarget.getBoundingClientRect())}>
          <Icon name="dots" />
        </button>
      )}
    </div>
  )
}

function NewFolder({ course, taken, onClose }: { course: string | null; taken: number[]; onClose: () => void }) {
  const { refresh } = useData()
  const free = Array.from({ length: 31 }, (_, w) => w).filter((w) => !taken.includes(w))
  const [name, setName] = useState('')
  const [week, setWeek] = useState(free.find((w) => w > Math.max(0, ...taken)) ?? free[0])
  const [saving, setSaving] = useState(false)

  async function save(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    try {
      // 과목은 첫 폴더(공통 자료)를 만들 때 함께 생긴다.
      await api.createFolder(course ?? name.trim(), course === null ? 0 : week)
      await refresh()
      onClose()
      go(course === null ? href.course(name.trim()) : href.week(course, week))
    } catch (error) {
      toast((error as Error).message)
      setSaving(false)
    }
  }

  return (
    <Modal title={course === null ? '새 과목 폴더' : '새 주차 폴더'} onClose={onClose}>
      <form onSubmit={save}>
        {course === null
          ? <input className="field" value={name} onChange={(e) => setName(e.target.value)} placeholder="과목 이름" aria-label="과목 이름" maxLength={100} />
          : (
            <select className="field" value={week} onChange={(e) => setWeek(Number(e.target.value))} aria-label="주차">
              {free.map((w) => <option key={w} value={w}>{weekLabel(w)}</option>)}
            </select>
          )}
        <div className="row">
          <button type="button" onClick={onClose}>취소</button>
          <button className="solid" disabled={saving || (course === null ? !name.trim() : week === undefined)}>만들기</button>
        </div>
      </form>
    </Modal>
  )
}

function DeleteFile({ file, onClose }: { file: FileView; onClose: () => void }) {
  const { refresh } = useData()
  const [deleting, setDeleting] = useState(false)

  async function remove() {
    setDeleting(true)
    try {
      await api.remove(file.id)
      await refresh()
      onClose()
      toast('삭제했습니다.')
    } catch (error) {
      toast((error as Error).message)
      setDeleting(false)
    }
  }

  return (
    <Modal title={`'${file.name}' 삭제`} onClose={() => !deleting && onClose()}>
      <p>
        {file.kind === 'RECORDING'
          ? '녹음 원본, 전사, 검색 색인, 이 녹음으로 자동으로 만든 요약 노트를 삭제합니다.'
          : '자료 원본, 원본에서 뽑은 글, 검색 색인을 삭제합니다.'}
      </p>
      <p className="sub">직접 쓴 노트와 AI가 저장한 노트는 남습니다. 삭제하면 되돌릴 수 없습니다.</p>
      <div className="row">
        <button type="button" onClick={onClose} disabled={deleting}>취소</button>
        <button type="button" className="danger" onClick={remove} disabled={deleting}>
          {deleting ? '삭제 중…' : '삭제'}
        </button>
      </div>
    </Modal>
  )
}

export function Documents({ course, week }: { course?: string; week?: number }) {
  const { courses, notes, loaded, refresh } = useData()
  const [word, setWord] = useState('')
  const [byDate, setByDate] = useState(false)
  const [menu, setMenu] = useState<{ anchor: DOMRect; entries: MenuEntry[] } | null>(null)
  const [folderOpen, setFolderOpen] = useState(false)
  const [removing, setRemoving] = useState<FileView | null>(null)
  const [upload, setUpload] = useState<{ kind: FileKind | null; files: File[] } | null>(null)
  const closeMenu = useCallback(() => setMenu(null), [])

  const found = courses.find((c) => c.course === course)
  const folder = found?.folders.find((f) => f.week === week)
  const missing = loaded && ((course !== undefined && !found) || (week !== undefined && !folder))
  const current = notes[course ?? '']?.filter((n) => n.replacedById === null) ?? []

  let items: Item[] = []
  if (course === undefined) {
    items = courses.map((c) => ({
      type: 'folder', key: c.course, name: c.course, to: href.course(c.course),
      date: latest(c.folders.flatMap((f) => f.files.map((x) => x.createdAt))),
    }))
  } else if (week === undefined && found) {
    items = [
      ...found.folders.map((f): Item => ({
        type: 'folder', key: `w${f.week}`, name: weekLabel(f.week), to: href.week(course, f.week), first: f.week === 0,
        date: latest(f.files.map((x) => x.createdAt)),
      })),
      // 여러 주차를 묶은 노트는 과목 폴더에 둔다.
      ...current.filter((n) => n.weeks.length > 1).map((n) => noteCard(course, n)),
    ]
  } else if (folder) {
    items = [
      ...visibleFiles(folder).map((file): Item => ({
        type: 'file', key: `f${file.id}`, name: file.name, date: file.createdAt, file,
      })),
      ...current.filter((n) => n.weeks.length === 1 && n.weeks[0] === week).map((n) => noteCard(course!, n)),
    ]
  }
  const shown = items
    .filter((item) => item.name.toLowerCase().includes(word.trim().toLowerCase()))
    .sort((a, b) =>
      byDate ? b.date.localeCompare(a.date)
        : Number(b.first ?? false) - Number(a.first ?? false) || a.name.localeCompare(b.name, 'ko', { numeric: true }))

  const newEntries: MenuEntry[] = folder
    ? [
      { label: '강의 녹음 올리기', icon: 'mic', run: () => setUpload({ kind: 'RECORDING', files: [] }) },
      { label: 'PDF·수업 자료 올리기', icon: 'file', run: () => setUpload({ kind: 'MATERIAL', files: [] }) },
      { label: '새 노트 쓰기', icon: 'pen', run: () => go(href.write(course!, week!)) },
    ]
    : [{ label: course ? '새 주차 폴더' : '새 과목 폴더', icon: 'folder', run: () => setFolderOpen(true) }]

  const openUnready = (item: Item) => {
    if (item.type !== 'file') return
    const { file } = item
    toast(file.status === 'FAILED'
      ? `${file.message ?? '처리에 실패했습니다.'} ⋮ 에서 다시 시도할 수 있습니다.`
      : '처리가 끝나면 열 수 있습니다.')
  }

  const dots = (item: Item, anchor: DOMRect) => {
    if (item.type !== 'file') return
    const { file } = item
    const entries: MenuEntry[] = []
    if (file.status === 'DONE') entries.push({ label: '열기', run: () => go(href.file(file.id)) })
    if (file.status !== 'WAITING_UPLOAD') {
      entries.push({ label: '원본 파일 열기', run: () => window.open(contentUrl(file.id), '_blank', 'noopener') })
    }
    if (file.status === 'FAILED') {
      entries.push({
        label: '다시 시도',
        run: () => api.retry(file.id).then(refresh).catch((error: Error) => toast(error.message)),
      })
    }
    if (file.message) entries.push({ label: '처리 안내 보기', run: () => toast(file.message!) })
    // 처리 중인 파일은 서버가 삭제를 받지 않는다.
    if (file.status !== 'PROCESSING') entries.push({ label: '삭제', danger: true, run: () => setRemoving(file) })
    setMenu({ anchor, entries })
  }

  const empty = word ? '이름이 맞는 항목이 없습니다.'
    : folder ? '아직 파일이 없습니다. 새로 만들기를 누르거나 파일을 끌어다 놓으세요.'
      : '아직 폴더가 없습니다. 새로 만들기를 눌러 시작하세요.'

  return (
    <div
      className="documents"
      onDragOver={(e) => folder && e.preventDefault()}
      onDrop={(e) => {
        if (!folder || !e.dataTransfer.files.length) return
        e.preventDefault()
        setUpload({ kind: null, files: [...e.dataTransfer.files] })
      }}
    >
      <div className="top">
        <h1>문서</h1>
        <label className="search">
          <Icon name="search" />
          <input value={word} onChange={(e) => setWord(e.target.value)} placeholder="이 폴더에서 이름 검색" aria-label="이 폴더에서 이름 검색" />
        </label>
        <button type="button" className="sort" onClick={() => setByDate(!byDate)}>
          <Icon name="sort" />
          <span>{byDate ? '최신순' : '이름순'}</span>
        </button>
      </div>
      <Crumbs items={folderCrumbs(course, week)} />
      {missing ? <p className="empty">없는 폴더입니다. <a href={href.home}>처음으로 가기</a></p>
        : !loaded ? <p className="empty">불러오는 중입니다…</p>
          : (
            <>
              <div className="grid">
                {!word && (
                  <div className="item">
                    <button type="button" className="new"
                      onClick={(e) => setMenu({ anchor: e.currentTarget.getBoundingClientRect(), entries: newEntries })}>
                      <Icon name="plus" />새로 만들기
                    </button>
                  </div>
                )}
                {shown.map((item) => <Card key={item.key} item={item} onOpen={openUnready} onDots={dots} />)}
              </div>
              {!shown.length && <p className="empty">{empty}</p>}
            </>
          )}
      {menu && <Menu {...menu} onClose={closeMenu} />}
      {folderOpen && (
        <NewFolder course={course ?? null} taken={found?.folders.map((f) => f.week) ?? []} onClose={() => setFolderOpen(false)} />
      )}
      {removing && <DeleteFile file={removing} onClose={() => setRemoving(null)} />}
      {upload && folder && (
        <UploadModal
          title={`${course} ${weekLabel(week!)}에 ${upload.kind === 'RECORDING' ? '강의 녹음' : upload.kind === 'MATERIAL' ? '수업 자료' : '파일'} 올리기`}
          folderId={folder.folderId}
          kind={upload.kind}
          initial={upload.files}
          onClose={() => setUpload(null)}
        />
      )}
    </div>
  )
}
