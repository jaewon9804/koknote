import { useCallback, useEffect, useState } from 'react'
import { Chat } from './components/Chat'
import { rememberCourse } from './components/pickers'
import { Icon, Toast, type IconName } from './components/ui'
import { Documents } from './pages/Documents'
import { FilePage } from './pages/FilePages'
import { NotePage, NotesPage, WritePage } from './pages/NotePages'
import { ConnectPage, ExamPage, SearchPage, UploadLinkPage } from './pages/ToolPages'
import { href, useRoute, type Route } from './route'
import { findFile, useData } from './store'

const MENU: [string, string, IconName, Route['page'][]][] = [
  ['문서', href.home, 'folder', ['home', 'course', 'week', 'file', 'note', 'write']],
  ['내용 검색', '#/search', 'search', ['search']],
  ['시험 정보', '#/exam', 'flag', ['exam']],
  ['요약 노트', '#/notes', 'book', ['notes']],
  ['AI 연결', '#/connect', 'plug', ['connect', 'upload']],
]

function Page({ route }: { route: Route }) {
  switch (route.page) {
    case 'home': return <Documents />
    // key: 폴더를 옮기면 검색어와 열린 창을 비운다.
    case 'course': return <Documents key={route.course} course={route.course} />
    case 'week': return <Documents key={`${route.course}/${route.week}`} course={route.course} week={route.week} />
    case 'file': return <FilePage id={route.id} at={route.at} location={route.location} seekKey={route.key} />
    case 'note': return <NotePage course={route.course} id={route.id} />
    case 'write': return <WritePage course={route.course} week={route.week} />
    case 'search': return <SearchPage />
    case 'exam': return <ExamPage />
    case 'notes': return <NotesPage />
    case 'connect': return <ConnectPage />
    case 'upload': return <UploadLinkPage key={route.token} token={route.token} />
  }
}

export function App() {
  const route = useRoute()
  const { courses, error } = useData()
  const [chat, setChat] = useState(false)
  const closeChat = useCallback(() => setChat(false), [])

  // 화면을 옮기면 위에서부터 보여 준다. 특정 시각·쪽으로 가는 경우는 그 화면이 다시 옮긴다.
  const place = JSON.stringify({ ...route, at: null, location: null, key: null })
  useEffect(() => {
    // 최신 브라우저의 scrollTo 는 값을 돌려주므로 효과 함수가 그 값을 돌려주지 않게 감싼다.
    window.scrollTo(0, 0)
  }, [place])

  const open = route.page === 'file' ? findFile(courses, route.id) : null
  const course = open?.course ?? ('course' in route ? route.course : null)
  const week = open?.week ?? ('week' in route ? route.week : null)
  if (course) rememberCourse(course)

  return (
    <div className={chat ? 'app chatting' : 'app'}>
      <nav className="rail" aria-label="메뉴">
        <a className="logo" href={href.home} aria-label="콕노트 처음으로"><i>콕</i></a>
        {MENU.map(([label, to, icon, pages]) => (
          <a key={label} href={to} className={pages.includes(route.page) ? 'on' : ''}>
            <Icon name={icon} />
            {label}
          </a>
        ))}
      </nav>
      <main className="page">
        {error && <p className="notice" role="alert">{error}</p>}
        <Page route={route} />
      </main>
      {!chat && (
        <button type="button" className="fab" onClick={() => setChat(true)}>
          <Icon name="chat" />질문하기
        </button>
      )}
      <Chat open={chat} onClose={closeChat} course={course} week={week} />
      <Toast />
    </div>
  )
}
