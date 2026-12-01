# 콕노트 (가칭)

수업 녹음과 자료를 과목·주차 폴더에 올리면 전사하고, MCP 로 연결한 AI 가 가져다 정리하는 학습 도우미.

```
web (React) ─┐
            ├─ backend (Spring, 데이터의 주인, MCP 서버) ─ ai (FastAPI, 계산) ─ CLOVA · Document Parse · Solar
MCP 클라이언트 ─┘                 └─ MySQL                         └─ ChromaDB (벡터 DB)
```

## 실행

제출한 압축 파일(backend, frontend, ai) 세 개를 같은 폴더에 풀면 `backend/`, `web/`, `ai/`, `scripts/` 가 모이고 아래 명령이 동작한다.

`.env` 에 `UPSTAGE_API_KEY`, `CLOVA_SPEECH_INVOKE_URL`, `CLOVA_SPEECH_SECRET` 이 필요하다.

아래 명령은 macOS·Linux 용이다. Windows 는 [Windows에서 실행](#windows에서-실행)을 따른다.

```bash
backend/build.sh
```

```bash
docker compose up --build
```

- API: http://localhost:8080/api/lectures
- MCP(Streamable HTTP): http://localhost:8080/mcp

웹 화면은 다른 터미널에서 실행한다(Node 22.18 이상). 주소는 http://localhost:5173 이어야 하며, 서버는 다른 출처의 요청을 거절한다.

```bash
npm --prefix web install
```

```bash
npm --prefix web run dev
```

## Windows에서 실행

PowerShell 에서 실행한다. `backend/build.sh` 대신 아래 첫 번째 명령을 쓴다(Git Bash 는 경로가 바뀌어 실패할 수 있다). 이 방법은 Windows 에서 직접 시험하지는 못했고, 같은 빌드 명령을 macOS 에서 확인했다.

1. Docker Desktop 을 설치해 켜 두고, Node.js 22.18 이상을 설치한다.
2. 압축 파일 세 개를 같은 폴더(예: `C:\koknote`)에 푼다. 겹치는 파일은 덮어쓴다. 그 폴더에 `.env`, `docker-compose.yml`, `backend`, `web`, `ai` 가 있으면 된다.
3. 첫 번째 PowerShell 창에서 백엔드를 빌드한다. 처음에는 내려받느라 몇 분 걸릴 수 있다.

```powershell
cd C:\koknote
docker run --rm -u root -v "${PWD}/backend:/work" -v koknote-gradle:/gradle-home -e GRADLE_USER_HOME=/gradle-home -w /work gradle:8.14.4-jdk21 gradle --no-daemon build
```

4. `BUILD SUCCESSFUL` 이 나오면 같은 창에서 서버를 켠다.

```powershell
docker compose up --build
```

5. 두 번째 PowerShell 창에서 웹 화면을 켠다.

```powershell
cd C:\koknote
npm --prefix web install
npm --prefix web run dev
```

6. 브라우저에서 http://localhost:5173 을 연다. 처음에는 데이터가 없으니 과목 폴더를 만들고 파일을 올린다.

| 증상 | 해결 |
|---|---|
| 스크립트를 실행할 수 없다는 오류 | `npm` 대신 `npm.cmd` 를 쓴다 |
| Docker 에 연결할 수 없다는 오류 | Docker Desktop 이 켜져 있는지 확인한다 |
| `port is already allocated` | 8080 이나 5173 을 쓰는 프로그램을 끈다 |

끝낼 때는 각 창에서 `Ctrl+C` 를 누른 뒤 `docker compose down` 을 실행한다.

## 웹 화면 (`web/`)

Vite + React + TypeScript. 개발 서버가 `/api` 를 8080 으로 넘긴다.

| 메뉴 | 기능 |
|---|---|
| 문서 | 과목·주차 폴더, 올리기, 녹음 재생과 전사, 자료 글, 요약 노트, 새 노트, 다시 시도, 파일 삭제. 녹음 올리기 창에서 용어를 참고할 자료를 보여 주고 함께 추가 |
| 내용 검색 | 뜻이 가까운 곳 찾기 |
| 시험 정보 | 녹음에서 시험·평가를 말한 곳 모으기 |
| 요약 노트 | 저장된 노트를 주차 범위로 모으기 |
| AI 연결 | MCP 설정. AI 가 주는 업로드 링크(`/#/upload/…`)도 이 화면에서 받는다 |
| 질문하기 | 주차·과목 범위로 묻고 출처 보기 |

## 시험

```bash
backend/build.sh test
```

```bash
docker run --rm koknote-ai python -m unittest discover -s tests
```

```bash
npm --prefix web test
```

```bash
npm --prefix web run build
```

실행 중인 서버를 실제 API 로 확인(비용이 드니 짧은 파일 사용):

```bash
python3 scripts/mcp_check.py 녹음.m4a 자료.pdf
```

## MCP 도구

`list_lectures`, `create_folder`, `create_upload`, `search_course`, `get_transcript`, `get_material`, `get_notes`, `save_note`

삭제·전사 재실행은 열지 않는다. 파일은 도구 인자로 받지 않고 일회용 업로드 주소로 받는다.

## 검색과 질문 답변 (RAG)

처리가 끝난 파일은 조각으로 잘라(`ai/app/chunking.py`) 업스테이지 임베딩으로 바꿔 벡터 DB 인 ChromaDB 에 둔다(`ai/app/adapters/chroma.py`, AI 서버 안에서 파일 저장 방식, `data/index/chroma`, 사용 통계 전송 끔). 검색은 코사인 유사도의 HNSW 근사 검색이다.

```bash
curl -s -G http://localhost:8080/api/search --data-urlencode course=자료구조 --data-urlencode q=질문
```

`POST /api/questions {"course","question","fromWeek","toWeek"}` 는 찾은 조각만 근거로 Solar 가 답한다. 실제 있는 출처가 없으면 거절한다.
조각 크기는 시작값이며 크기를 바꿔 가며 비교하지는 않았다.

## 파일 삭제

문서 화면의 ⋮ 메뉴 또는 `DELETE /api/files/{id}` 로 지운다. 원본, 전사·쪽 글, 검색 색인, 그 녹음으로 자동으로 만든 노트, 업로드 주소를 함께 지우며 되돌릴 수 없다.
직접 쓰거나 AI 가 저장한 노트는 남는다. 처리 중인 파일은 끝난 뒤에 지울 수 있고, 검색 색인을 못 지우면 아무것도 지우지 않는다. MCP 에는 열지 않는다.

## 정리 노트

녹음 처리가 끝나면 노트를 하나 만든다(`ai/app/notes.py`). 시험 관련 말은 코드가 단어(시험, 출제, 빈칸 등)로 찾아 전사 원문을 시각과 함께 보여 주고, 주제 정리는 LLM 이 한다.

새 노트를 저장할 때 대신할 노트 ID 를 지정하면(`replaces`) 옛 노트는 지우지 않고 조회에서 뺀다.
`backend/build.sh` 는 Docker 메모리가 작으면 실패하므로 서버를 끄고(`docker compose down`) 실행한다.

## 아직 없는 것

로그인(그래서 이 컴퓨터에서만 접속), 폴더·과목·노트 삭제, 시험 일정·범위 카드, 주제 지도, 웹의 퀴즈, 서비스 안에서 작업까지 하는 챗봇, 배포용 웹 서버 구성, 2시간 이상 녹음 확인(84분까지 확인: 전사 약 40초).
