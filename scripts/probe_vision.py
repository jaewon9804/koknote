"""업스테이지 대화 모델이 이미지를 읽는지 확인하는 시험.

사용법: python3 scripts/probe_vision.py 출력폴더
추측으로 맞힐 수 없게 무작위 코드와 도형이 있는 시험 이미지를 만들고, 이미지 없이 묻는 대조군과 비교한다.
"""

import base64
import json
import secrets
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

from smoke_test import USER_AGENT, load_env

MODELS = ["solar-pro4", "solar-pro-4", "solar-mini-4", "solar-mini-4-5-preview", "solar-docvision-preview"]
QUESTION = "이미지에 적힌 CODE 값과 네모의 색을 알려 줘. 이미지가 보이지 않으면 '이미지 없음'이라고만 답해."


def make_image(folder: Path, code: str) -> Path:
    stream = (f"BT /F1 32 Tf 30 140 Td (CODE: {code}) Tj ET\n0.1 0.6 0.2 rg 30 30 80 80 re f\n").encode()
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 200] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
        b"<< /Length %d >>\nstream\n%s\nendstream" % (len(stream), stream),
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    data, offsets = b"%PDF-1.4\n", []
    for number, body in enumerate(objects, 1):
        offsets.append(len(data))
        data += b"%d 0 obj\n%s\nendobj\n" % (number, body)
    xref = len(data)
    data += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
    data += b"".join(b"%010d 00000 n \n" % o for o in offsets)
    data += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, xref)
    pdf = folder / "vision_test.pdf"
    pdf.write_bytes(data)
    subprocess.run(["pdftoppm", "-png", "-r", "100", "-singlefile", str(pdf), str(folder / "vision_test")], check=True)
    return folder / "vision_test.png"


def ask(model: str, content, key: str) -> str:
    body = {"model": model, "messages": [{"role": "user", "content": content}], "temperature": 0, "max_tokens": 2000}
    request = urllib.request.Request(
        "https://api.upstage.ai/v1/chat/completions", data=json.dumps(body).encode(),
        headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json", "User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            reply = json.load(response)
    except urllib.error.HTTPError as error:
        return f"HTTP {error.code} | {error.read().decode(errors='replace')[:300]}"
    answer = (reply["choices"][0]["message"].get("content") or "").strip().replace("\n", " ")
    return f"200 | 입력 토큰 {reply.get('usage', {}).get('prompt_tokens')} | 응답 모델 {reply.get('model')} | {answer[:200]}"


if __name__ == "__main__":
    key = load_env()["UPSTAGE_API_KEY"]
    code = "".join(secrets.choice("ACDEFHJKMNPRTVWXY34679") for _ in range(6))
    image = make_image(Path(sys.argv[1]), code)
    url = "data:image/png;base64," + base64.b64encode(image.read_bytes()).decode()
    print(f"정답: CODE {code}, 네모는 초록색 | 이미지 {image}")
    for model in MODELS:
        with_image = [{"type": "text", "text": QUESTION}, {"type": "image_url", "image_url": {"url": url}}]
        print(f"\n[{model}]\n  이미지 첨부: {ask(model, with_image, key)}")
        print(f"  이미지 없음: {ask(model, QUESTION, key)}")
