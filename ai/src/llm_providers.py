import json
import os
import re
from abc import ABC, abstractmethod
from typing import Any, Dict, Optional

import requests
from openai import OpenAI


def _extract_json(text: str) -> str:
    t = (text or "").strip()

    if t.startswith("```"):
        t = re.sub(r"^```[a-zA-Z0-9_-]*\s*", "", t)
        t = re.sub(r"\s*```$", "", t).strip()

    start_obj = t.find("{")
    start_arr = t.find("[")
    if start_obj == -1 and start_arr == -1:
        return t

    start = start_obj if (start_obj != -1 and (start_arr == -1 or start_obj < start_arr)) else start_arr
    return t[start:].strip()


def _parse_json_text(text: str) -> Dict[str, Any]:
    try:
        obj = json.loads(_extract_json(text))
    except Exception as e:
        raise RuntimeError(f"LLM did not return valid JSON: {e}\nRaw:\n{text}") from e

    if not isinstance(obj, dict):
        raise RuntimeError(f"LLM returned non-object JSON: {type(obj)}")

    return obj


def _normalize_llm_obj(obj: Dict[str, Any]) -> Dict[str, Any]:
    try:
        confidence = float(obj.get("confidence", 0.0) or 0.0)
    except Exception as e:
        raise RuntimeError(f"Invalid confidence: {obj.get('confidence')}") from e

    normalized = {
        "outcome": obj.get("outcome"),
        "confidence": confidence,
        "reason": obj.get("reason") or "",
        "patch": obj.get("patch") or {},
        "evidence": obj.get("evidence") or [],
    }

    if not isinstance(normalized["outcome"], str) or not normalized["outcome"].strip():
        raise RuntimeError(f"LLM output missing/invalid field: outcome. Got: {obj}")

    normalized["outcome"] = normalized["outcome"].strip()

    if not isinstance(normalized["reason"], str):
        normalized["reason"] = str(normalized["reason"])

    if not isinstance(normalized["patch"], dict):
        normalized["patch"] = {}

    if not isinstance(normalized["evidence"], list):
        normalized["evidence"] = []

    normalized["evidence"] = [str(x) for x in normalized["evidence"]]

    if normalized["confidence"] < 0:
        normalized["confidence"] = 0.0
    if normalized["confidence"] > 1:
        normalized["confidence"] = 1.0

    return normalized


def build_patch_schema_from_policy(policy: dict) -> Dict[str, Any]:
    policy_patch_schema = policy.get("patch", {}).get("schema", {}) or {}
    required_keys = set(policy.get("patch", {}).get("requiredKeys", []) or [])

    patch_properties: Dict[str, Any] = {}
    required_fields = []

    for key, rules in policy_patch_schema.items():
        field_type = rules.get("type")
        if field_type not in {"string", "number", "boolean"}:
            continue

        is_required = key in required_keys

        if is_required:
            schema: Dict[str, Any] = {"type": field_type}
            required_fields.append(key)
        else:
            schema = {"type": [field_type, "null"]}

        if "enum" in rules:
            enum_values = list(rules["enum"])
            if not is_required:
                enum_values = enum_values + [None]
            schema["enum"] = enum_values

        if field_type == "string" and "maxLen" in rules:
            schema["maxLength"] = int(rules["maxLen"])

        if field_type == "number":
            if "min" in rules:
                schema["minimum"] = rules["min"]
            if "max" in rules:
                schema["maximum"] = rules["max"]

        patch_properties[key] = schema

    return {
        "type": "object",
        "additionalProperties": False,
        "properties": patch_properties,
        "required": required_fields,
    }


def build_json_schema(policy: dict) -> Dict[str, Any]:
    return {
        "type": "object",
        "required": ["outcome", "confidence", "reason", "patch", "evidence"],
        "additionalProperties": False,
        "properties": {
            "outcome": {"type": "string"},
            "confidence": {"type": "number"},
            "reason": {"type": "string"},
            "patch": build_patch_schema_from_policy(policy),
            "evidence": {
                "type": "array",
                "items": {"type": "string"},
            },
        },
    }


class BaseLLMProvider(ABC):
    @abstractmethod
    def generate(self, policy: dict, system_prompt: str, user_prompt: str) -> Dict[str, Any]:
        raise NotImplementedError


class OpenAIProvider(BaseLLMProvider):
    def __init__(self) -> None:
        api_key = os.getenv("OPENAI_API_KEY")
        if not api_key:
            raise RuntimeError("OPENAI_API_KEY is not set")
        self.client = OpenAI(api_key=api_key)
        self.model = os.getenv("OPENAI_MODEL", "gpt-4.1-mini")

    def generate(self, policy: dict, system_prompt: str, user_prompt: str) -> Dict[str, Any]:
        schema = build_json_schema(policy)

        response = self.client.responses.create(
            model=self.model,
            input=[
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            text={
                "format": {
                    "type": "json_schema",
                    "name": "decision_response",
                    "schema": schema,
                    "strict": True,
                }
            },
        )

        text = getattr(response, "output_text", None)
        if not text:
            raise RuntimeError(f"OpenAI response missing output_text: {response}")

        return _normalize_llm_obj(_parse_json_text(text))


class OpenAICompatibleProvider(BaseLLMProvider):
    def __init__(self) -> None:
        base_url = os.getenv("OPENAI_COMPAT_BASE_URL")
        model = os.getenv("OPENAI_COMPAT_MODEL")
        if not base_url:
            raise RuntimeError("OPENAI_COMPAT_BASE_URL is not set")
        if not model:
            raise RuntimeError("OPENAI_COMPAT_MODEL is not set")

        self.client = OpenAI(
            api_key=os.getenv("OPENAI_COMPAT_API_KEY", "dummy"),
            base_url=base_url,
        )
        self.model = model
        self.temperature = float(os.getenv("LLM_TEMPERATURE", "0.0"))
        self.max_tokens = int(os.getenv("LLM_NUM_PREDICT", "160"))

    def generate(self, policy: dict, system_prompt: str, user_prompt: str) -> Dict[str, Any]:
        schema = build_json_schema(policy)

        completion = self.client.chat.completions.create(
            model=self.model,
            temperature=self.temperature,
            max_tokens=self.max_tokens,
            messages=[
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            response_format={
                "type": "json_schema",
                "json_schema": {
                    "name": "decision_response",
                    "schema": schema,
                    "strict": True,
                },
            },
        )

        choices = getattr(completion, "choices", None) or []
        if not choices:
            raise RuntimeError("OpenAI-compatible provider returned no choices")

        message = getattr(choices[0], "message", None)
        text = getattr(message, "content", None) if message else None
        if not text:
            raise RuntimeError(f"OpenAI-compatible provider returned empty content: {completion}")

        return _normalize_llm_obj(_parse_json_text(text))


class OllamaProvider(BaseLLMProvider):
    def __init__(self) -> None:
        self.endpoint = os.getenv("OLLAMA_ENDPOINT", "http://ollama:11434/api/chat")
        self.model = os.getenv("OLLAMA_MODEL", "phi4-mini")
        self.timeout = float(os.getenv("LLM_TIMEOUT_SEC", "60"))
        self.temperature = float(os.getenv("LLM_TEMPERATURE", "0.0"))
        self.num_ctx = int(os.getenv("LLM_NUM_CTX", "1024"))
        self.num_predict = int(os.getenv("LLM_NUM_PREDICT", "256"))
        self.stream = os.getenv("LLM_STREAM", "false").lower() == "true"
        self.session = requests.Session()

    def generate(self, policy: dict, system_prompt: str, user_prompt: str) -> Dict[str, Any]:
        schema = build_json_schema(policy)

        payload = {
            "model": self.model,
            "stream": self.stream,
            "think": False,
            "format": schema,
            "options": {
                "temperature": self.temperature,
                "num_predict": self.num_predict,
                "num_ctx": self.num_ctx,
            },
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
        }

        resp = self.session.post(self.endpoint, json=payload, timeout=self.timeout)
        resp.raise_for_status()
        data = resp.json()

        text = ((data.get("message") or {}).get("content") or "").strip()
        if not text:
            raise RuntimeError(f"Ollama response missing message.content: {data}")

        return _normalize_llm_obj(_parse_json_text(text))

# class OllamaProvider(BaseLLMProvider):
#     def __init__(self) -> None:
#         self.endpoint = os.getenv("OLLAMA_ENDPOINT", "http://ollama:11434/api/chat")
#         self.model = os.getenv("OLLAMA_MODEL", "phi4-mini")
#         self.timeout = float(os.getenv("LLM_TIMEOUT_SEC", "60"))
#         self.temperature = float(os.getenv("LLM_TEMPERATURE", "0.0"))
#         self.num_ctx = int(os.getenv("LLM_NUM_CTX", "1024"))
#         self.num_predict = int(os.getenv("LLM_NUM_PREDICT", "160"))
#         self.stream = os.getenv("LLM_STREAM", "false").lower() == "true"
#         self.session = requests.Session()
#
#     def generate(self, policy: dict, system_prompt: str, user_prompt: str) -> Dict[str, Any]:
#         schema = build_json_schema(policy)
#
#         payload = {
#             "model": self.model,
#             "stream": self.stream,
#             "format": schema,
#             "options": {
#                 "temperature": self.temperature,
#                 "num_predict": self.num_predict,
#                 "num_ctx": self.num_ctx,
#             },
#             "messages": [
#                 {"role": "system", "content": system_prompt},
#                 {"role": "user", "content": user_prompt},
#             ],
#         }
#
#         resp = self.session.post(self.endpoint, json=payload, timeout=self.timeout)
#         resp.raise_for_status()
#         data = resp.json()
#
#         text = ((data.get("message") or {}).get("content") or "").strip()
#         if not text:
#             raise RuntimeError(f"Ollama response missing message.content: {data}")
#
#         return _normalize_llm_obj(_parse_json_text(text))