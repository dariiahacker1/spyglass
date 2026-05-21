import time

from fastapi import FastAPI, HTTPException

from .decision_engine import (
    merge_allowed_outcomes,
    merge_threshold,
    run_decision,
    sanitize_variables,
)
from .models import (
    DecisionReq,
    DecisionResp,
    PolicyContextSpecResp,
)
from .policy_store import build_context_spec, load_policy
from .services.history_store import write_episode

app = FastAPI(title="Spyglass AI Decision Engine")

@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/api/v1/policies/{policy_id}/context-spec", response_model=PolicyContextSpecResp)
def get_policy_context_spec(policy_id: str):
    try:
        policy = load_policy(policy_id)
    except Exception as e:
        raise HTTPException(status_code=404, detail=str(e))

    spec = build_context_spec(policy)
    return PolicyContextSpecResp(**spec)


def build_manual_fallback_result(reason: str) -> dict:
    return {
        "auto": False,
        "outcome": None,
        "confidence": 0.0,
        "reason": reason,
        "evidence": [],
        "patch": {},
    }

@app.post("/api/v1/decision", response_model=DecisionResp)
def decision(req: DecisionReq):
    start = time.time()

    try:
        policy = load_policy(req.policyId)
    except Exception as e:
        raise HTTPException(status_code=404, detail=str(e))

    scope = policy["scope"]
    if req.processId != scope["processId"] or req.gatewayId != scope["gatewayId"]:
        raise HTTPException(
            status_code=400,
            detail=(
                f"Policy scope mismatch: request ({req.processId}, {req.gatewayId}) "
                f"does not match policy scope ({scope['processId']}, {scope['gatewayId']})"
            ),
        )

    try:
        allowed = merge_allowed_outcomes(policy, req.allowedOutcomes)
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"allowedOutcomes override invalid: {e}")

    if not allowed:
        raise HTTPException(status_code=400, detail="allowedOutcomes is empty")

    threshold = merge_threshold(policy, req.threshold)
    if threshold < 0 or threshold > 1:
        raise HTTPException(status_code=400, detail="threshold must be 0..1")

    safe_variables = sanitize_variables(policy, req.variables or {})

    req_meta = {
        "processId": req.processId,
        "gatewayId": req.gatewayId,
        "processInstanceKey": req.processInstanceKey,
        "allowedOutcomes": allowed,
        "threshold": threshold,
        "variables": safe_variables,
    }

    try:
        result = run_decision(policy, req_meta)
    except Exception as e:
        result = build_manual_fallback_result(
            f"Decision engine failed; falling back to manual review. {str(e)}"
        )

    try:
        write_episode(policy, req_meta, safe_variables, result)
    except Exception:
        # History persistence must never break the runtime decision path
        pass

    return DecisionResp(
        auto=bool(result["auto"]),
        outcome=result.get("outcome"),
        confidence=float(result["confidence"]),
        reason=str(result["reason"]),
        evidence=result.get("evidence", []) or [],
        latencyMs=int((time.time() - start) * 1000),
        patch=result.get("patch", {}) or {},
    )