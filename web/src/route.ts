import { useSyncExternalStore } from 'react'

export type Route =
  | { page: 'home' }
  | { page: 'course'; course: string }
  | { page: 'week'; course: string; week: number }
  | { page: 'file'; id: number; at: number | null; location: string | null; key: string }
  | { page: 'note'; course: string; id: number }
  | { page: 'write'; course: string; week: number }
  | { page: 'search' }
  | { page: 'exam' }
  | { page: 'notes' }
  | { page: 'connect' }
  | { page: 'upload'; token: string }

const part = encodeURIComponent

function decode(value: string): string {
  try {
    return decodeURIComponent(value)
  } catch {
    return value
  }
}

export function parse(hash: string): Route {
  const [path, search = ''] = hash.replace(/^#\/?/, '').split('?')
  const [a, b, c, d] = path.split('/').map(decode)
  const params = new URLSearchParams(search)
  if (a === 'c' && b) {
    if (c === 'w') return { page: 'week', course: b, week: Number(d) }
    if (c === 'write') return { page: 'write', course: b, week: Number(d) }
    if (c === 'note') return { page: 'note', course: b, id: Number(d) }
    return { page: 'course', course: b }
  }
  if (a === 'file' && b) {
    const at = params.get('t')
    return { page: 'file', id: Number(b), at: at === null ? null : Number(at), location: params.get('p'), key: search }
  }
  if (a === 'upload' && b) return { page: 'upload', token: b }
  if (a === 'search' || a === 'exam' || a === 'notes' || a === 'connect') return { page: a }
  return { page: 'home' }
}

export const href = {
  home: '#/',
  course: (course: string) => `#/c/${part(course)}`,
  week: (course: string, week: number) => `#/c/${part(course)}/w/${week}`,
  write: (course: string, week: number) => `#/c/${part(course)}/write/${week}`,
  note: (course: string, id: number) => `#/c/${part(course)}/note/${id}`,
  file: (id: number) => `#/file/${id}`,
}

let visit = 0

/** 녹음의 시각이나 자료의 위치로 가는 주소. 같은 곳을 다시 눌러도 동작하도록 번호를 붙인다. */
export function spot(fileId: number, target: { at?: number | null; location?: string | null }): string {
  const params = new URLSearchParams()
  if (target.at !== null && target.at !== undefined) params.set('t', String(target.at))
  else if (target.location) params.set('p', target.location)
  params.set('r', `${Date.now()}-${visit++}`)
  return `#/file/${fileId}?${params}`
}

export const go = (to: string) => {
  window.location.hash = to
}

function subscribe(onChange: () => void) {
  window.addEventListener('hashchange', onChange)
  return () => window.removeEventListener('hashchange', onChange)
}

export function useRoute(): Route {
  return parse(useSyncExternalStore(subscribe, () => window.location.hash))
}
