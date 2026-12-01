import { useState } from 'react'
import { api, sendFile } from '../api'
import { useData } from '../store'
import type { FileKind } from '../types'
import { Modal, toast } from './ui'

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

export function UploadModal({ title, folderId, kind, initial, onClose }: {
  title: string
  folderId: number
  /** 없으면 녹음과 자료를 모두 받는다. */
  kind: FileKind | null
  initial: File[]
  onClose: () => void
}) {
  const { refresh } = useData()
  const [files, setFiles] = useState<File[]>(initial)
  const [rights, setRights] = useState(false)
  const [progress, setProgress] = useState<Record<number, string>>({})
  const [sending, setSending] = useState(false)
  const accept = kind ? ACCEPT[kind] : `${ACCEPT.RECORDING},${ACCEPT.MATERIAL}`
  const wrong = files.filter((f) => {
    const found = kindOf(f.name)
    return !found || (kind !== null && found !== kind)
  })
  const hasRecording = files.some((f) => kindOf(f.name) === 'RECORDING')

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
      {!started && <DropZone accept={accept} onFiles={setFiles} />}
      <ul className="chosen">
        {files.map((file, i) => (
          <li key={`${file.name}-${i}`}>
            <span>{file.name}</span>
            <b>{progress[i] ?? (wrong.includes(file) ? '여기에 올릴 수 없는 형식' : '')}</b>
          </li>
        ))}
      </ul>
      {hasRecording && !started && (
        <p className="sub">녹음은 전사 비용이 듭니다. 수업 자료를 함께 또는 먼저 올리면 자료의 용어를 전사에 반영합니다.</p>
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
            올리기
          </button>
        )}
      </div>
    </Modal>
  )
}
