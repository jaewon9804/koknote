"""자료 파일을 쪽(셀) 단위 글자로 바꾼다. 글로 된 파일은 API 없이 직접 읽는다."""

import json
from pathlib import Path

from app.ports import DocumentPort, Page, ProviderError

TEXT_SUFFIXES = {".py", ".txt", ".md"}
LINES_PER_PAGE = 60  # 글 파일은 줄 묶음을 한 쪽으로 본다.


def _read_text(path: Path) -> str:
    data = path.read_bytes()
    for encoding in ("utf-8-sig", "cp949"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue
    raise ProviderError("글자 인코딩을 알 수 없는 파일입니다.")


def _notebook_pages(path: Path) -> list[Page]:
    try:
        cells = json.loads(_read_text(path))["cells"]
        sources = ["".join(cell["source"]) for cell in cells]
    except (json.JSONDecodeError, KeyError, TypeError) as error:
        raise ProviderError("노트북(ipynb) 형식이 아닙니다.") from error
    # 출력 셀 내용은 길고 잡음이 많아 코드와 설명만 읽는다.
    return [Page(number=n, text=text.strip()) for n, text in enumerate(sources, 1)]


def convert(path: Path, parser: DocumentPort) -> list[Page]:
    suffix = path.suffix.lower()
    if suffix == ".pdf":
        return parser.parse_pdf(path)
    if suffix == ".ipynb":
        return _notebook_pages(path)
    if suffix in TEXT_SUFFIXES:
        lines = _read_text(path).splitlines()
        return [
            Page(number=i // LINES_PER_PAGE + 1, text="\n".join(lines[i:i + LINES_PER_PAGE]))
            for i in range(0, len(lines), LINES_PER_PAGE)
        ]
    raise ProviderError("지원하지 않는 형식입니다. PDF, ipynb, py, txt, md 만 가능합니다.")
