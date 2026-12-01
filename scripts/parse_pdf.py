"""Upstage Document Parse 로 PDF 를 변환하고 pdftotext 와 쪽별로 비교한다.

사용법: python3 scripts/parse_pdf.py 자료.pdf [standard|enhanced] [force|auto]
결과 JSON 이 이미 있으면 API 를 다시 부르지 않는다(쪽당 과금).
"""

import json
import re
import subprocess
import sys
import uuid
from collections import Counter
from pathlib import Path

from smoke_test import load_env, post

ROOT = Path(__file__).resolve().parent.parent


def parse(pdf: Path, key: str, mode: str, ocr: str = "force") -> dict:
    boundary = uuid.uuid4().hex
    fields = [
        ("model", "document-parse"),
        ("mode", mode),
        ("ocr", ocr),  # force 는 쪽 전체를 이미지로 읽고, auto 는 필요할 때만 읽는다.
        ("output_formats", '["markdown", "text"]'),
    ]
    parts = [
        f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode()
        for name, value in fields
    ]
    parts.append(
        f'--{boundary}\r\nContent-Disposition: form-data; name="document"; filename="document.pdf"\r\n'
        "Content-Type: application/pdf\r\n\r\n".encode()
        + pdf.read_bytes()
        + b"\r\n"
    )
    parts.append(f"--{boundary}--\r\n".encode())
    return post(
        "https://api.upstage.ai/v1/document-digitization",
        key,
        b"".join(parts),
        f"multipart/form-data; boundary={boundary}",
    )


def words(text: str) -> Counter:
    return Counter(re.findall(r"[A-Za-z_]{2,}|[가-힣]{2,}|\d+", text))


if __name__ == "__main__":
    pdf = Path(sys.argv[1])
    mode = sys.argv[2] if len(sys.argv) > 2 else "standard"
    ocr = sys.argv[3] if len(sys.argv) > 3 else "force"
    suffix = "" if ocr == "force" else f"_{ocr}"
    out = ROOT / "samples" / f"{pdf.stem}.parse_{mode}{suffix}.json"
    if out.exists():
        result = json.loads(out.read_text(encoding="utf-8"))
        print("저장된 결과 사용:", out.name)
    else:
        result = parse(pdf, load_env()["UPSTAGE_API_KEY"], mode, ocr)
        out.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    out.with_suffix(".md").write_text(result["content"].get("markdown", ""), encoding="utf-8")

    pages = result["usage"]["pages"]
    by_page = {p: [] for p in range(1, pages + 1)}
    for element in result["elements"]:
        by_page[element["page"]].append(element)
    print("처리 쪽수:", pages, "| 요소:", dict(Counter(e["category"] for e in result["elements"])))
    print("쪽 | pdftotext 글자 | parse 글자 | parse 에만 있는 단어 수")
    for page, elements in by_page.items():
        old = subprocess.run(
            ["pdftotext", "-f", str(page), "-l", str(page), "-layout", str(pdf), "-"],
            capture_output=True, text=True, check=True,
        ).stdout
        new = "\n".join(e["content"].get("text") or e["content"].get("markdown") or "" for e in elements)
        extra = words(new) - words(old)
        size = lambda s: len(re.sub(r"\s", "", s))
        print(f"{page:2} | {size(old):5} | {size(new):5} | {sum(extra.values()):3}  {' '.join(list(extra)[:8])}")
