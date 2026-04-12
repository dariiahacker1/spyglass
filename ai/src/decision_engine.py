import hashlib
from typing import Any, Dict, List, Optional, Tuple

from .llm_client import call_llm
from .services.history_store import (
    build_server_evidence,
    format_history_for_prompt,
    retrieve_similar_episodes,
)


def merge_allowed_outcomes(policy: dict, override: Optional[List[str]]) -> List[str]:
    policy_allowed = policy["decision"]["allowedOutcomes"]

    if override and len(override) > 0:
        override_set = set(override)
        policy_set = set(policy_allowed)
        if not override_set.issubset(policy_set):
            bad = sorted(list(override_set - policy_set))
            raise ValueError(
                f"allowedOutcomes override contains values not present in policy.allowedOutcomes: {bad}"
            )
        return override

    return policy_allowed


def merge_threshold(policy: dict, override: Optional[float]) -> float:
    base = float(policy["decision"]["threshold"]["base"])
    if override is None:
        return base
    return float(override)


def sanitize_variables(policy: dict, raw: Dict[str, Any]) -> Dict[str, Any]:
    context = policy.get("context") or {}
    whitelist = set(context.get("variableWhitelist") or [])
    redact_rules = context.get("redact") or []

    sanitized = {k: v for k, v in (raw or {}).items() if k in whitelist}
    redact_by_var = {r.get("var"): r.get("strategy") for r in redact_rules if r.get("var")}

    for key, strategy in redact_by_var.items():
        if key not in sanitized:
            continue

        value = sanitized[key]

        if strategy == "drop":
            sanitized.pop(key, None)
        elif strategy == "mask":
            sanitized[key] = "***"
        elif strategy == "hash":
            digest = hashlib.sha256(str(value).encode("utf-8")).hexdigest()[:16]
            sanitized[key] = f"hash:{digest}"

    return sanitized


def build_prompts(policy: dict, req_meta: Dict[str, Any], history_text: str) -> Tuple[str, str]:
    prompt_cfg = policy["prompt"]

    system_prompt = prompt_cfg.get("system", "").strip()
    instructions = prompt_cfg.get("instructions", []) or []
    instructions_text = "\n".join(f"- {i}" for i in instructions)

    variables = req_meta.get("variables") or {}
    patch_cfg = policy.get("patch") or {}

    allowed_patch_keys = patch_cfg.get("keys") or []
    required_patch_keys = patch_cfg.get("requiredKeys") or []
    patch_schema = patch_cfg.get("schema") or {}

    patch_schema_lines = []
    for k, v in patch_schema.items():
        t = v.get("type")
        enum = v.get("enum")
        rule = f"{k}: {t}"
        if enum:
            rule += f" (allowed: {enum})"
        patch_schema_lines.append(rule)

    patch_schema_text = "\n".join(patch_schema_lines)
    example_patch = {k: "<value>" for k in required_patch_keys}

    user_prompt = (
        "Decision context:\n"
        f"- processId: {req_meta.get('processId')}\n"
        f"- gatewayId: {req_meta.get('gatewayId')}\n"
        f"- processInstanceKey: {req_meta.get('processInstanceKey')}\n"
        f"- allowedOutcomes: {req_meta.get('allowedOutcomes')}\n"
        f"- threshold: {req_meta.get('threshold')}\n"
        f"- variables: {variables}\n"
        "\n"
        "Similar historical cases:\n"
        f"{history_text}\n"
        "\n"
        "Patch configuration:\n"
        f"- allowedPatchKeys: {allowed_patch_keys}\n"
        f"- requiredPatchKeys: {required_patch_keys}\n"
        "\n"
        "Patch schema:\n"
        f"{patch_schema_text}\n"
        "\n"
        "Instructions:\n"
        f"{instructions_text}\n"
        "- patch must contain only keys from allowedPatchKeys\n"
        "- patch must include every key from requiredPatchKeys\n"
        "- patch values must follow the patch schema\n"
        "- do not place patch variables at the top level\n"
        "- use similar historical cases only as supporting context\n"
        "- if you are uncertain, lower confidence but still return valid JSON\n"
        "- evidence must be a short array of strings\n"
        "\n"
        "Return exactly one JSON object with this structure:\n"
        "{"
        "\"outcome\": string, "
        "\"confidence\": number, "
        "\"reason\": string, "
        "\"patch\": object, "
        "\"evidence\": string[]"
        "}\n"
        "\n"
        "Example patch structure (values are placeholders):\n"
        f"{example_patch}\n"
        "\n"
        "Do not include markdown fences.\n"
        "Do not include explanations.\n"
        "Return JSON only.\n"
    )

    return system_prompt, user_prompt


def validate_llm_output(policy: dict, llm: dict) -> dict:
    if not isinstance(llm, dict):
        raise ValueError("LLM output must be a JSON object")

    required = ["confidence", "reason", "patch", "evidence"]
    for k in required:
        if k not in llm:
            raise ValueError(f"LLM output missing field: {k}")

    if "outcome" not in llm or llm["outcome"] is None:
        llm["outcome"] = ""

    if not isinstance(llm.get("reason"), str):
        llm["reason"] = str(llm.get("reason") or "")

    if not isinstance(llm.get("patch"), dict):
        llm["patch"] = {}

    if not isinstance(llm.get("evidence"), list):
        llm["evidence"] = []

    conf = llm.get("confidence", 0.0)
    if not isinstance(conf, (int, float)):
        raise ValueError("LLM field 'confidence' must be number")

    return llm


def apply_guardrails(policy: dict, result: dict, ctx: Optional[dict]) -> dict:
    guardrails = policy.get("guardrails") or []
    ctx = ctx or {}

    for rule in guardrails:
        cond = rule.get("if") or {}
        then = rule.get("then") or {}

        var = cond.get("var")
        op = cond.get("op")
        expected = cond.get("value")

        if not var or not op:
            continue

        actual = ctx.get(var)
        if actual is None:
            continue

        triggered = False

        try:
            if op == "gt":
                triggered = actual > expected
            elif op == "lt":
                triggered = actual < expected
            elif op == "eq":
                triggered = actual == expected
            elif op == "neq":
                triggered = actual != expected
            elif op == "in":
                triggered = isinstance(expected, list) and actual in expected
        except Exception:
            triggered = False

        if triggered:
            if "forceAuto" in then:
                result["auto"] = bool(then["forceAuto"])
            if "forceOutcome" in then and then["forceOutcome"] is not None:
                result["outcome"] = str(then["forceOutcome"])
            if "reason" in then and then["reason"] is not None:
                result["reason"] = str(then["reason"])

    return result


def validate_and_filter_patch(policy: dict, patch: Dict[str, Any]) -> Dict[str, Any]:
    allowed_keys = set(policy["patch"]["keys"])
    schema = policy["patch"]["schema"]

    filtered: Dict[str, Any] = {}

    for k, v in (patch or {}).items():
        if k not in allowed_keys:
            continue

        rules = schema.get(k, {})
        t = rules.get("type")

        if t == "number":
            if not isinstance(v, (int, float)):
                continue
        elif t == "boolean":
            if not isinstance(v, bool):
                continue
        elif t == "string":
            if not isinstance(v, str):
                continue
        else:
            continue

        if "enum" in rules:
            allowed = rules["enum"]
            if isinstance(allowed, list) and v not in allowed:
                continue

        if "min" in rules and isinstance(v, (int, float)):
            if v < rules["min"]:
                continue
        if "max" in rules and isinstance(v, (int, float)):
            if v > rules["max"]:
                continue

        if "maxLen" in rules and isinstance(v, str):
            if len(v) > int(rules["maxLen"]):
                continue

        filtered[k] = v

    return filtered


def repair_or_manual_fallback(result: dict, allowed_outcomes: List[str]) -> dict:
    patch = result.get("patch") or {}
    outcome = result.get("outcome")

    if (not outcome or not isinstance(outcome, str) or not outcome.strip()) and isinstance(patch, dict):
        patch_decision = patch.get("decision")
        if isinstance(patch_decision, str) and patch_decision in allowed_outcomes:
            result["outcome"] = patch_decision

    outcome = result.get("outcome")
    if (not outcome or not isinstance(outcome, str) or not outcome.strip()) and isinstance(patch, dict):
        status = patch.get("status")
        if status == "APPROVED" and "Approve" in allowed_outcomes:
            result["outcome"] = "Approve"
        elif status == "DECLINED" and "Decline" in allowed_outcomes:
            result["outcome"] = "Decline"

    outcome = result.get("outcome")
    if not outcome or not isinstance(outcome, str) or outcome not in allowed_outcomes:
        fallback_outcome = "Decline" if "Decline" in allowed_outcomes else allowed_outcomes[0]

        result["auto"] = False
        result["outcome"] = fallback_outcome
        result["confidence"] = 0.0
        result["patch"] = {}

        original_reason = result.get("reason") or ""
        result["reason"] = (
            f"LLM could not produce a valid decision. Falling back to manual path. {original_reason}".strip()
        )

    return result


def enforce_required_patch_keys(policy: dict, result: dict) -> dict:
    patch_cfg = policy.get("patch") or {}
    apply_mode = patch_cfg.get("applyMode")
    required_keys = patch_cfg.get("requiredKeys") or []

    if apply_mode == "never":
        return result

    if not result.get("auto"):
        return result

    patch = result.get("patch") or {}

    missing = []
    for key in required_keys:
        value = patch.get(key)
        if value is None:
            missing.append(key)
        elif isinstance(value, str) and not value.strip():
            missing.append(key)

    if missing:
        original_reason = result.get("reason") or ""
        result["auto"] = False
        result["patch"] = {}
        result["reason"] = (
            f"Model returned incomplete patch for auto-apply. Missing required patch keys: {missing}. "
            f"Falling back to manual path. {original_reason}"
        ).strip()

    return result

def normalize_model_evidence(items: List[Any]) -> List[dict]:
    normalized: List[dict] = []

    for item in items or []:
        if isinstance(item, str):
            text = item.strip()
            if text:
                normalized.append({
                    "type": "model_reason",
                    "summary": text,
                })
            continue

        if isinstance(item, dict):
            summary = item.get("summary")
            if isinstance(summary, str) and summary.strip():
                normalized.append({
                    "type": str(item.get("type") or "model_reason"),
                    "summary": summary.strip(),
                    "episodeId": item.get("episodeId"),
                    "score": item.get("score"),
                    "outcome": item.get("outcome"),
                    "auto": item.get("auto"),
                })

    return normalized

def run_decision(policy: dict, req_meta: Dict[str, Any]) -> dict:
    safe_variables = req_meta.get("variables") or {}

    similar_episodes = retrieve_similar_episodes(policy, req_meta, safe_variables)
    history_text = format_history_for_prompt(policy, similar_episodes)

    system_prompt, user_prompt = build_prompts(policy, req_meta, history_text=history_text)

    llm_raw = call_llm(policy, system_prompt, user_prompt) or {}
    llm_result = validate_llm_output(policy, llm_raw)

    outcome = llm_result.get("outcome")
    confidence = float(llm_result.get("confidence", 0.0) or 0.0)
    reason = llm_result.get("reason", "") or ""
    patch = llm_result.get("patch", {}) or {}
    model_evidence = normalize_model_evidence(llm_result.get("evidence", []) or [])

    threshold = float(req_meta["threshold"])
    auto = confidence >= threshold

    result = {
        "auto": auto,
        "outcome": outcome,
        "confidence": confidence,
        "reason": reason,
        "patch": patch,
        "evidence": model_evidence,
    }

    safe_patch = validate_and_filter_patch(policy, result["patch"])
    result["patch"] = safe_patch

    guardrail_ctx = {
        **safe_variables,
        **safe_patch,
    }
    result = apply_guardrails(policy, result, ctx=guardrail_ctx)

    allowed = req_meta["allowedOutcomes"]
    result = repair_or_manual_fallback(result, allowed)
    result = enforce_required_patch_keys(policy, result)

    apply_mode = policy["patch"]["applyMode"]
    if apply_mode == "never":
        result["patch"] = {}
    elif apply_mode == "onlyIfAutoTrue" and not result["auto"]:
        result["patch"] = {}

    server_history_evidence = build_server_evidence(similar_episodes)
    result["evidence"] = server_history_evidence + model_evidence

    return result