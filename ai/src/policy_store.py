import json
import os
from typing import Any, Dict

from jsonschema import Draft202012Validator

from .db import get_connection

BASE_DIR = os.path.dirname(__file__)
SCHEMA_PATH = os.path.join(BASE_DIR, "policy.schema.json")

_schema_validator: Draft202012Validator | None = None


def _get_schema_validator() -> Draft202012Validator:
    global _schema_validator
    if _schema_validator is None:
        with open(SCHEMA_PATH, "r", encoding="utf-8") as f:
            schema = json.load(f)
        _schema_validator = Draft202012Validator(schema)
    return _schema_validator


def _validate_policy_schema(policy: Dict[str, Any]) -> Dict[str, Any]:
    validator = _get_schema_validator()
    errors = sorted(validator.iter_errors(policy), key=lambda e: list(e.path))

    if errors:
        lines = []
        for e in errors[:30]:
            where = ".".join(str(p) for p in e.path) if e.path else "<root>"
            lines.append(f"- {where}: {e.message}")
        raise RuntimeError("Policy schema validation failed:\n" + "\n".join(lines))

    return policy


def load_policy(policy_id: str) -> dict:
    """
    Loads policy_json from PostgreSQL, parses it, and validates it against policy.schema.json.
    Rewriter validates on write.
    AI validates again on read/runtime for safety.
    """
    with get_connection() as conn:
        with conn.cursor() as cur:
            cur.execute(
                """
                select policy_json
                from policies
                where policy_id = %s
                """,
                (policy_id,),
            )
            row = cur.fetchone()

    if row is None:
        raise RuntimeError(f"Policy not found in database: {policy_id}")

    raw_policy = row[0]

    if isinstance(raw_policy, dict):
        policy = raw_policy
    elif isinstance(raw_policy, str):
        try:
            policy = json.loads(raw_policy)
        except json.JSONDecodeError as e:
            raise RuntimeError(f"Stored policy_json is not valid JSON for policyId={policy_id}: {e}") from e
    else:
        raise RuntimeError(
            f"Unsupported policy_json type from database for policyId={policy_id}: {type(raw_policy)}"
        )

    return _validate_policy_schema(policy)


def build_context_spec(policy: dict) -> dict:
    context = policy.get("context") or {}
    decision = policy.get("decision") or {}
    patch = policy.get("patch") or {}
    threshold_cfg = decision.get("threshold") or {}

    return {
        "policyId": policy["policyId"],
        "processId": policy["scope"]["processId"],
        "gatewayId": policy["scope"]["gatewayId"],
        "variableWhitelist": context.get("variableWhitelist", []) or [],
        "allowedOutcomes": decision.get("allowedOutcomes", []) or [],
        "threshold": float(threshold_cfg.get("base", 0.0) or 0.0),
        "patchKeys": patch.get("keys", []) or [],
        "patchRequiredKeys": patch.get("requiredKeys", []) or [],
    }