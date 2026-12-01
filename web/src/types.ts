// 서버(backend)의 Views, SearchService, UploadService 와 같은 모양.

export type FileKind = 'RECORDING' | 'MATERIAL'
export type FileStatus = 'WAITING_UPLOAD' | 'UPLOADED' | 'PROCESSING' | 'DONE' | 'FAILED'

export interface FileView {
  id: number
  name: string
  kind: FileKind
  status: FileStatus
  message: string | null
  createdAt: string
  durationMs: number | null
  preview: string | null
}

export interface FolderView {
  folderId: number
  week: number
  files: FileView[]
}

export interface CourseView {
  course: string
  folders: FolderView[]
}

export interface NoteView {
  id: number
  weeks: number[]
  title: string
  content: string
  createdAt: string
  replacedById: number | null
}

export interface Segment {
  startMs: number
  endMs: number
  text: string
}

export interface PageView {
  number: number
  location: string
  text: string
}

export interface Passage {
  number: number | null
  fileId: number
  fileName: string
  kind: FileKind
  week: number
  location: string
  startMs: number | null
  text: string
}

export interface Found {
  passages: Passage[]
  hint: string | null
}

export interface Reply {
  answerable: boolean
  coverage: 'full' | 'partial' | 'none'
  answer: string
  sources: Passage[]
  hint: string | null
}

export interface Upload {
  fileId: number
  fileName: string
  uploadUrl: string
}
