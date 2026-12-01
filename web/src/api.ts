import type { CourseView, Found, FolderView, NoteView, PageView, Reply, Segment, Upload } from './types'

const OFFLINE = '서버에 연결하지 못했습니다. 콕노트 서버가 켜져 있는지 확인하세요.'

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, init)
  } catch {
    throw new Error(OFFLINE)
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    // 서버가 꺼져 있으면 개발 서버의 프록시가 본문 없는 5xx 를 돌려준다.
    throw new Error(body?.message ?? (body === null && response.status >= 500 ? OFFLINE : `요청에 실패했습니다 (${response.status}).`))
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

const post = <T>(path: string, body: unknown) =>
  request<T>(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })

function query(values: Record<string, string | number | boolean | null | undefined>): string {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined) params.set(key, String(value))
  }
  return params.toString()
}

export interface Range {
  fromWeek: number | null
  toWeek: number | null
}

export const api = {
  lectures: () => request<CourseView[]>('/api/lectures'),
  createFolder: (course: string, week: number) => post<FolderView>('/api/folders', { course, week }),
  createUpload: (folderId: number, fileName: string) => post<Upload>('/api/uploads', { folderId, fileName }),
  segments: (fileId: number) => request<Segment[]>(`/api/files/${fileId}/segments`),
  pages: (fileId: number) => request<PageView[]>(`/api/files/${fileId}/page-list`),
  remove: (fileId: number) => request<void>(`/api/files/${fileId}`, { method: 'DELETE' }),
  retry: (fileId: number) => request<void>(`/api/files/${fileId}/retry`, { method: 'POST' }),
  search: (course: string, q: string, range: Range) =>
    request<Found>(`/api/search?${query({ course, q, ...range })}`),
  ask: (course: string, question: string, range: Range) => post<Reply>('/api/questions', { course, question, ...range }),
  notes: (course: string) => request<NoteView[]>(`/api/notes?${query({ course, includeReplaced: true })}`),
  saveNote: (course: string, weeks: number[], title: string, content: string) =>
    post<NoteView>('/api/notes', { course, weeks, title, content }),
}

export const contentUrl = (fileId: number) => `/api/files/${fileId}/content`

/** 서버가 준 업로드 주소의 경로만 써서 같은 출처(개발 서버의 프록시)로 보낸다. */
export function sendFile(uploadPath: string, file: File, onProgress: (ratio: number) => void): Promise<void> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    xhr.open('PUT', uploadPath)
    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable) onProgress(event.loaded / event.total)
    }
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) return resolve()
      let message: string | undefined
      try {
        message = JSON.parse(xhr.responseText).message
      } catch {
        message = undefined
      }
      reject(new Error(message ?? `올리지 못했습니다 (${xhr.status}).`))
    }
    xhr.onerror = () => reject(new Error(OFFLINE))
    xhr.send(file)
  })
}
