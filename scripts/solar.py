"""Upstage Solar 호출 (JSON 스키마 강제)."""

import json
import sys

from smoke_test import post

MODEL = "solar-pro4"


def ask_json(system: str, user: str, schema: dict, key: str) -> tuple[dict, dict]:
    body = {
        "model": MODEL,
        "temperature": 0,
        "max_tokens": 8000,
        "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
        "response_format": {"type": "json_schema", "json_schema": {"name": "result", "strict": True, "schema": schema}},
    }
    reply = post("https://api.upstage.ai/v1/chat/completions", key, json.dumps(body).encode(), "application/json")
    choice = reply["choices"][0]
    if choice.get("finish_reason") != "stop":
        sys.exit(f"Solar 응답이 끝까지 오지 않았습니다: {choice.get('finish_reason')}")
    return json.loads(choice["message"]["content"]), reply.get("usage", {})


def array_of(properties: dict, name: str) -> dict:
    item = {"type": "object", "properties": properties, "required": list(properties), "additionalProperties": False}
    return {
        "type": "object",
        "properties": {name: {"type": "array", "items": item}},
        "required": [name],
        "additionalProperties": False,
    }
