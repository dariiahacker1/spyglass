import hashlib
import uuid
from datetime import datetime, timezone
from typing import Any, Dict, List

from qdrant_client.http.models import PointStruct

from .embeddings import encode
from .qdrant_store import search_cases, upsert_cases


def _stable_hash(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()[:32]


def _required_int(config: Dict[str, Any], field: str) -> int:
    value = config.get(field)
    if value is None:
        raise RuntimeError(f"history.{field} is required when history retrieval is enabled")
    return int(value)


def build_history_context(policy: dict, safe_variables: Dict[str, Any]) -> Dict[str, Any]:
    history_cfg = policy.get("history") or {}
    fields = history_cfg.get("storeContextFields") or []
    return {k: safe_variables[k] for k in fields if k in safe_variables}


def build_index_text(policy: dict, req_meta: Dict[str, Any], safe_variables: Dict[str, Any]) -> str:
    history_cfg = policy.get("history") or {}
    fields = history_cfg.get("indexContextFields") or []

    parts = [
        f"policyId={policy['policyId']}",
        f"processId={req_meta['processId']}",
        f"gatewayId={req_meta['gatewayId']}",
    ]

    for key in fields:
        if key in safe_variables:
            parts.append(f"{key}={safe_variables[key]}")

    return "\n".join(parts)


def build_episode_payload(
    policy: dict,
    req_meta: Dict[str, Any],
    safe_variables: Dict[str, Any],
    result: Dict[str, Any],
) -> Dict[str, Any]:
    context_vars = build_history_context(policy, safe_variables)

    return {
        "episode_id": str(uuid.uuid4()),
        "created_at": datetime.now(timezone.utc).isoformat(),
        "policy_id": policy["policyId"],
        "process_id": req_meta["processId"],
        "gateway_id": req_meta["gatewayId"],
        "process_instance_key": req_meta.get("processInstanceKey"),
        "threshold": req_meta["threshold"],
        "allowed_outcomes": req_meta.get("allowedOutcomes") or [],
        "context_vars": context_vars,
        "outcome": result.get("outcome"),
        "confidence": float(result.get("confidence", 0.0) or 0.0),
        "auto": bool(result.get("auto")),
        "reason": result.get("reason") or "",
        "patch": result.get("patch") or {},
    }


def write_episode(
    policy: dict,
    req_meta: Dict[str, Any],
    safe_variables: Dict[str, Any],
    result: Dict[str, Any],
) -> None:
    history_cfg = policy.get("history") or {}
    if not history_cfg.get("enabled") or not history_cfg.get("write"):
        return

    index_text = build_index_text(policy, req_meta, safe_variables)
    vectors = encode([index_text])
    if not vectors:
        return

    payload = build_episode_payload(policy, req_meta, safe_variables, result)

    point_id = _stable_hash(
        f"{payload['process_id']}|"
        f"{payload['gateway_id']}|"
        f"{payload.get('process_instance_key')}|"
        f"{payload['created_at']}"
    )

    point = PointStruct(
        id=point_id,
        vector=vectors[0],
        payload=payload,
    )
    upsert_cases([point])


def retrieve_similar_episodes(
    policy: dict,
    req_meta: Dict[str, Any],
    safe_variables: Dict[str, Any],
) -> List[Dict[str, Any]]:
    history_cfg = policy.get("history") or {}
    if not history_cfg.get("enabled") or not history_cfg.get("retrieve"):
        return []

    query_text = build_index_text(policy, req_meta, safe_variables)
    vectors = encode([query_text])
    if not vectors:
        return []

    top_k = _required_int(history_cfg, "topK")
    hits = search_cases(
        vector=vectors[0],
        process_id=req_meta["processId"],
        gateway_id=req_meta["gatewayId"],
        limit=top_k,
    )

    current_process_instance_key = req_meta.get("processInstanceKey")
    results: List[Dict[str, Any]] = []

    for hit in hits:
        payload = hit.payload or {}

        if (
            current_process_instance_key is not None
            and payload.get("process_instance_key") == current_process_instance_key
        ):
            continue

        results.append(
            {
                "episodeId": str(payload.get("episode_id") or hit.id),
                "score": float(hit.score),
                "outcome": payload.get("outcome"),
                "auto": payload.get("auto"),
                "confidence": payload.get("confidence"),
                "reason": payload.get("reason") or "",
                "contextVars": payload.get("context_vars") or {},
                "patch": payload.get("patch") or {},
            }
        )

    return results


def format_history_for_prompt(policy: dict, episodes: List[Dict[str, Any]]) -> str:
    if not episodes:
        return "No similar historical cases found."

    history_cfg = policy.get("history") or {}
    max_prompt_cases = _required_int(history_cfg, "maxPromptCases")

    lines: List[str] = []
    for idx, ep in enumerate(episodes[:max_prompt_cases], start=1):
        lines.append(
            f"{idx}. "
            f"score={ep['score']:.4f}; "
            f"outcome={ep.get('outcome')}; "
            f"auto={ep.get('auto')}; "
            f"confidence={ep.get('confidence')}; "
            f"context={ep.get('contextVars')}; "
            f"patch={ep.get('patch')}"
        )

    lines.append(
        "Use similar historical cases only as supporting context. "
        "Current policy, current variables, and server-side guardrails take precedence."
    )
    return "\n".join(lines)


def build_server_evidence(episodes: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    evidence: List[Dict[str, Any]] = []

    for ep in episodes:
        evidence.append(
            {
                "type": "history_case",
                "summary": (
                    f"context={ep.get('contextVars')}, "
                    f"patch={ep.get('patch')}"
                ),
                "episodeId": ep["episodeId"],
                "score": ep["score"],
                "outcome": ep.get("outcome"),
                "auto": ep.get("auto"),
            }
        )

    return evidence
