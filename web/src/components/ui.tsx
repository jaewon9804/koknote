import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { href, spot } from '../route'
import { clock, withoutImages } from '../notes'
import type { Passage } from '../types'

const ICONS = {
  folder: <path d="M3 7a2 2 0 0 1 2-2h4l2 3h8a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />,
  home: <path d="M4 11l8-7 8 7v8a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z" />,
  back: <path d="M15 5l-7 7 7 7" />,
  search: (
    <>
      <circle cx="11" cy="11" r="7" />
      <path d="M20 20l-4-4" />
    </>
  ),
  sort: <path d="M7 20V5M4 8l3-3 3 3M17 4v15M14 16l3 3 3-3" />,
  dots: (
    <>
      <circle cx="12" cy="5" r="1.4" />
      <circle cx="12" cy="12" r="1.4" />
      <circle cx="12" cy="19" r="1.4" />
    </>
  ),
  chat: <path d="M4 5h16v11H9l-5 4z" />,
  x: <path d="M6 6l12 12M18 6L6 18" />,
  mic: (
    <>
      <rect x="9" y="3" width="6" height="11" rx="3" />
      <path d="M5 11a7 7 0 0 0 14 0M12 18v3" />
    </>
  ),
  file: <path d="M6 3h8l4 4v14H6zM14 3v4h4M12 17v-6M9 14l3-3 3 3" />,
  pen: <path d="M4 20l1-4L16 5l3 3L8 19zM14 7l3 3" />,
  plus: <path d="M12 5v14M5 12h14" />,
  flag: <path d="M6 21V4h11l-2 4 2 4H6" />,
  book: <path d="M12 6C10 4 7 4 4 5v14c3-1 6-1 8 1 2-2 5-2 8-1V5c-3-1-6-1-8 1zM12 6v14" />,
  plug: <path d="M9 3v5M15 3v5M7 8h10v3a5 5 0 0 1-10 0zM12 16v5" />,
}

export type IconName = keyof typeof ICONS

export const Icon = ({ name }: { name: IconName }) => (
  <svg className="icon" viewBox="0 0 24 24" aria-hidden="true">
    {ICONS[name]}
  </svg>
)

export function Source({ to, label, text, action, onClick }: {
  to: string
  label: string
  text: string
  action: string
  onClick?: () => void
}) {
  return (
    <a className="source" href={to} onClick={onClick}>
      <b>{label}</b>
      <span>{text}</span>
      <em>{action}</em>
    </a>
  )
}

/** 검색 결과와 답변의 출처. 녹음은 그 시각부터 듣고, 자료는 그 위치를 연다. */
export function PassageLink({ passage, onClick }: { passage: Passage; onClick?: () => void }) {
  const recording = passage.startMs !== null
  // 답변의 [번호] 표시와 맞춰 볼 수 있게 번호를 붙인다.
  const number = passage.number === null ? '' : `[${passage.number}] `
  return (
    <Source
      to={spot(passage.fileId, { at: passage.startMs, location: passage.location })}
      label={number + (recording ? clock(passage.startMs!) : passage.location)}
      text={`${passage.fileName} · ${withoutImages(passage.text)}`}
      action={recording ? '듣기 ▶' : '보기 →'}
      onClick={onClick}
    />
  )
}

export const TimeChip = ({ fileId, at }: { fileId: number; at: number }) => (
  <a className="chip" href={spot(fileId, { at })}>
    ▶ {clock(at)}
  </a>
)

export interface Crumb {
  label: string
  to?: string
}

export function Crumbs({ items }: { items: Crumb[] }) {
  const up = items.length > 1 ? items[items.length - 2].to : undefined
  return (
    <nav className="crumb" aria-label="현재 위치">
      {up && (
        <a href={up} aria-label="한 단계 위로">
          <Icon name="back" />
        </a>
      )}
      {items.map((item, i) => (
        <span key={i} className="step">
          {i > 0 && <span aria-hidden="true">›</span>}
          <a href={item.to} aria-current={i === items.length - 1 ? 'page' : undefined}>
            <Icon name={i === 0 ? 'home' : 'folder'} />
            {item.label}
          </a>
        </span>
      ))}
    </nav>
  )
}

export const folderCrumbs = (course?: string, week?: number, last?: string): Crumb[] => [
  { label: '홈', to: href.home },
  ...(course ? [{ label: course, to: href.course(course) }] : []),
  ...(course && week !== undefined
    ? [{ label: week === 0 ? '공통 자료' : `${week}주차`, to: href.week(course, week) }]
    : []),
  ...(last ? [{ label: last }] : []),
]

export function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  // 닫아도 되는지는 그때의 상태(올리는 중인지)에 달려 있어 항상 최신 함수를 부른다.
  const close = useRef(onClose)
  close.current = onClose
  // 창을 열 때 한 번만 초점을 옮긴다.
  useEffect(() => {
    box.current?.querySelector<HTMLElement>('input, select, textarea, button')?.focus()
    const onKey = (event: KeyboardEvent) => event.key === 'Escape' && close.current()
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [])
  return (
    <div className="modal" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="box" role="dialog" aria-modal="true" aria-label={title} ref={box}>
        <h3>{title}</h3>
        {children}
      </div>
    </div>
  )
}

export interface MenuEntry {
  label: string
  icon?: IconName
  danger?: boolean
  run: () => void
}

export function Menu({ anchor, entries, onClose }: { anchor: DOMRect; entries: MenuEntry[]; onClose: () => void }) {
  const ref = useRef<HTMLDivElement>(null)
  const [position, setPosition] = useState({ left: -9999, top: 0 })
  useLayoutEffect(() => {
    const menu = ref.current!
    const left = Math.max(8, Math.min(anchor.left, innerWidth - menu.offsetWidth - 8))
    const below = anchor.bottom + 6 + menu.offsetHeight <= innerHeight
    setPosition({ left, top: scrollY + (below ? anchor.bottom + 6 : anchor.top - menu.offsetHeight - 6) })
    menu.querySelector('button')?.focus({ preventScroll: true })
  }, [anchor])
  useEffect(() => {
    const away = (event: MouseEvent) => !ref.current?.contains(event.target as Node) && onClose()
    const key = (event: KeyboardEvent) => event.key === 'Escape' && onClose()
    document.addEventListener('mousedown', away)
    document.addEventListener('keydown', key)
    window.addEventListener('hashchange', onClose)
    return () => {
      document.removeEventListener('mousedown', away)
      document.removeEventListener('keydown', key)
      window.removeEventListener('hashchange', onClose)
    }
  }, [onClose])
  return (
    <div className="menu" ref={ref} style={position}>
      {entries.map((entry) => (
        <button
          key={entry.label}
          type="button"
          className={entry.danger ? 'danger' : undefined}
          onClick={() => {
            onClose()
            entry.run()
          }}
        >
          {entry.icon && <Icon name={entry.icon} />}
          {entry.label}
        </button>
      ))}
    </div>
  )
}

export function toast(message: string) {
  window.dispatchEvent(new CustomEvent('toast', { detail: message }))
}

export function Toast() {
  const [message, setMessage] = useState<string | null>(null)
  useEffect(() => {
    let timer = 0
    const show = (event: Event) => {
      setMessage((event as CustomEvent<string>).detail)
      clearTimeout(timer)
      timer = window.setTimeout(() => setMessage(null), 3500)
    }
    window.addEventListener('toast', show)
    return () => window.removeEventListener('toast', show)
  }, [])
  return (
    <div className="toast" role="status" hidden={!message}>
      {message}
    </div>
  )
}
