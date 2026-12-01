import { useRef, useState } from 'react'
import { api, sendFile } from '../api'
import { referenceMaterials, weekLabel } from '../notes'
import { useData } from '../store'
import type { FileKind } from '../types'
import { Icon, Modal, toast } from './ui'

// 서버(FileKind)가 받는 형식과 같다.
const ACCEPT: Record<FileKind, string> = {
  RECORDING: '.m4a,.mp3,.wav,.aac,.flac,.ogg',
  MATERIAL: '.pdf,.ipynb,.py,.txt,.md',
}

export function DropZone({ accept, onFiles, disabled }: { accept?: string; onFiles: (files: File[]) => void; disabled?: boolean }) {
  const [over, setOver] = useState(false)
  return (
    <label
      className={over ? 'drop over' : 'drop'}
      onDragOver={(e) => {
        e.preventDefault()
        setOver(true)
      }}
      onDragLeave={() => setOver(false)}
      onDrop={(e) => {
        e.preventDefault()
        e.stopPropagation()
        setOver(false)
        if (!disabled) onFiles([...e.dataTransfer.files])
      }}
    >
      <b>파일을 여기에 놓으세요</b>
      <span className="sub">또는 눌러서 파일 고르기</span>
      <input
        type="file"
        multiple
        accept={accept}
        disabled={disabled}
        onChange={(e) => {
          onFiles([...(e.target.files ?? [])])
          e.target.value = ''
        }}
      />
    </label>
  )
}

const kindOf = (name: string): FileKind | null => {
  const extension = name.slice(name.lastIndexOf('.')).toLowerCase()
  return (Object.keys(ACCEPT) as FileKind[]).find((kind) => ACCEPT[kind].split(',').includes(extension)) ?? null
}

/** 녹음을 보내기 전에(전사 비용이 들기 전에) 어떤 자료의 용어를 참고할지 보여 주고, 자료를 더 넣게 한다. */
function References({ week, saved, added, onAdd }: {
  week: number
  saved: { name: string; week: number }[]
  added: File[]
  onAdd: (files: File[]) => void
}) {
  const picker = useRef<HTMLInputElement>(null)
  const label = (from: number) => (from === 0 ? '과목 공통' : weekLabel(from))
  const list = [
    ...added.map((file) => ({ name: file.name, tag: '함께 올림' })),
    ...saved.map((file) => ({ name: file.name, tag: label(file.week) })),
  ]
  const own = week === 0 ? '과목 공통' : weekLabel(week)
  const both = week !== 0 && saved.some((f) => f.week === 0) && (added.length > 0 || saved.some((f) => f.week === week))
  return (
    <section className={list.length ? 'refs' : 'refs none'} aria-live="polite">
      <b>{list.length ? '이 자료의 용어를 참고해 전사합니다' : '참고할 수업 자료가 없습니다'}</b>
      {list.length ? (
        <ul>
          {list.map((item, i) => (
            <li key={`${item.name}-${i}`}>
              <span>{item.name}</span>
              <em>{item.tag}</em>
            </li>
          ))}
        </ul>
      ) : (
        <p>{own} 자료를 함께 올리면 전문 용어를 더 정확하게 적을 수 있습니다.</p>
      )}
      {both && <p>{own} 자료의 용어를 먼저 쓰고, 남는 자리를 과목 공통 자료로 채웁니다.</p>}
      <button type="button" onClick={() => picker.current?.click()}>
        {list.length ? '+ 자료 추가' : `+ ${own} 자료 추가`}
      </button>
      <input
        ref={picker}
        type="file"
        multiple
        hidden
        accept={ACCEPT.MATERIAL}
        onChange={(e) => {
          onAdd([...(e.target.files ?? [])])
          e.target.value = ''
        }}
      />
    </section>
  )
}

export function UploadModal({ title, folderId, kind, initial, onClose }: {
  title: string
  folderId: number
  /** 없으면 녹음과 자료를 모두 받는다. */
  kind: FileKind | null
  initial: File[]
  onClose: () => void
}) {
  const { courses, refresh } = useData()
  const [files, setFiles] = useState<File[]>(initial)
  const [rights, setRights] = useState(false)
  const [progress, setProgress] = useState<Record<number, string>>({})
  const [sending, setSending] = useState(false)
  const accept = kind ? ACCEPT[kind] : `${ACCEPT.RECORDING},${ACCEPT.MATERIAL}`
  // 녹음 올리기 창은 함께 올릴 자료도 받는다.
  const wrong = files.filter((f) => {
    const found = kindOf(f.name)
    return !found || (kind === 'MATERIAL' && found !== 'MATERIAL')
  })
  const hasRecording = files.some((f) => kindOf(f.name) === 'RECORDING')
  const folders = courses.find((c) => c.folders.some((f) => f.folderId === folderId))?.folders ?? []
  const week = folders.find((f) => f.folderId === folderId)?.week ?? 0
  const saved = referenceMaterials(folders, folderId)
  const added = files.filter((f) => kindOf(f.name) === 'MATERIAL')
  const withoutMaterial = hasRecording && saved.length + added.length === 0

  // 다시 골라도 앞에 고른 파일이 남는다. 같은 파일은 한 번만 넣는다.
  const identity = (f: File) => `${f.name}/${f.size}/${f.lastModified}`
  const add = (chosen: File[]) => setFiles((old) => {
    const have = new Set(old.map(identity))
    return [...old, ...chosen.filter((f) => !have.has(identity(f)))]
  })

  async function send() {
    setSending(true)
    const note = (i: number, text: string) => setProgress((old) => ({ ...old, [i]: text }))
    // 자료의 용어가 전사에 반영되도록, 업로드 주소를 모두 만든 뒤 자료부터 보낸다.
    const order = files.map((file, i) => ({ file, i })).sort((a, b) =>
      Number(kindOf(a.file.name) === 'RECORDING') - Number(kindOf(b.file.name) === 'RECORDING'))
    const ready: { file: File; i: number; path: string }[] = []
    let failed = 0
    for (const item of order) {
      try {
        const upload = await api.createUpload(folderId, item.file.name)
        ready.push({ ...item, path: new URL(upload.uploadUrl).pathname })
      } catch (error) {
        failed++
        note(item.i, (error as Error).message)
      }
    }
    for (const item of ready) {
      try {
        await sendFile(item.path, item.file, (ratio) => note(item.i, `${Math.floor(ratio * 100)}%`))
        note(item.i, '올림')
      } catch (error) {
        failed++
        note(item.i, (error as Error).message)
      }
    }
    await refresh()
    setSending(false)
    if (!failed) {
      toast('올렸습니다. 처리가 끝나면 열 수 있습니다.')
      onClose()
    }
  }

  const started = Object.keys(progress).length > 0
  return (
    <Modal title={title} onClose={() => !sending && onClose()}>
      {!started && <DropZone accept={accept} onFiles={add} />}
      <ul className="chosen">
        {files.map((file, i) => (
          <li key={`${file.name}-${i}`}>
            <span>{file.name}</span>
            <b>{progress[i] ?? (wrong.includes(file) ? '여기에 올릴 수 없는 형식' : '')}</b>
            {!started && (
              <button type="button" aria-label={`${file.name} 빼기`} onClick={() => setFiles((old) => old.filter((f) => f !== file))}>
                <Icon name="x" />
              </button>
            )}
          </li>
        ))}
      </ul>
      {(kind === 'RECORDING' || hasRecording) && !started && (
        <>
          <References week={week} saved={saved} added={added} onAdd={add} />
          <p className="sub">녹음은 전사 비용이 듭니다.</p>
        </>
      )}
      {!started && (
        <label className="check">
          <input type="checkbox" checked={rights} onChange={(e) => setRights(e.target.checked)} />
          <span>이 자료를 이용할 권리가 있습니다.</span>
        </label>
      )}
      <div className="row">
        <button type="button" onClick={onClose} disabled={sending}>
          {started && !sending ? '닫기' : '취소'}
        </button>
        {!started && (
          <button type="button" className="solid" disabled={!files.length || wrong.length > 0 || !rights} onClick={send}>
            {withoutMaterial ? '자료 없이 올리기' : '올리기'}
          </button>
        )}
      </div>
    </Modal>
  )
}
