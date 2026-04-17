import json
import hashlib
from pathlib import Path
from datetime import datetime, timezone
from typing import Any, Dict, List

from qdrant_client import QdrantClient
from qdrant_client.http.models import PointStruct

from services.embeddings import encode
from services.history_store import build_index_text
from services.qdrant_store import (
    QDRANT_URL,
    COL_CASES,
    ensure_collection_exists,
    upsert_cases,
)


ROOT = Path(__file__).resolve().parent
POLICY_PATH = ROOT / "loan_approve_policy.json"


def load_policy() -> Dict[str, Any]:
    with POLICY_PATH.open("r", encoding="utf-8") as f:
        return json.load(f)


def stable_id(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()[:32]


def recreate_collection() -> None:
    client = QdrantClient(url=QDRANT_URL)
    collections = client.get_collections().collections
    existing = {c.name for c in collections}

    if COL_CASES in existing:
        client.delete_collection(COL_CASES)

    ensure_collection_exists(client)


def build_seed_cases() -> List[Dict[str, Any]]:
    return [
        {
            "process_instance_key": 1001,
            "context_vars": {
                "age": 36,
                "loanAmount": 7500,
                "monthlyIncome": 4300,
                "existingDebt": 250,
                "employmentStatus": "FULL_TIME",
                "loanPurpose": "CAR",
                "requestedTermMonths": 24,
                "creditScore": 730,
            },
            "result": {
                "outcome": "Approve",
                "confidence": 0.91,
                "auto": True,
                "reason": "Strong affordability and stable employment.",
                "patch": {
                    "decision": "Approve",
                    "reviewComment": "Approved automatically due to strong affordability and good credit profile."
                },
            },
        },
        {
            "process_instance_key": 1002,
            "context_vars": {
                "age": 44,
                "loanAmount": 52000,
                "monthlyIncome": 1900,
                "existingDebt": 1300,
                "employmentStatus": "UNEMPLOYED",
                "loanPurpose": "BUSINESS",
                "requestedTermMonths": 12,
                "creditScore": 390,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.96,
                "auto": True,
                "reason": "Very high repayment risk and weak affordability.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Declined automatically due to very high financial risk and weak repayment capacity."
                },
            },
        },
        {
            "process_instance_key": 1003,
            "context_vars": {
                "age": 28,
                "loanAmount": 14500,
                "monthlyIncome": 2550,
                "existingDebt": 650,
                "employmentStatus": "PART_TIME",
                "loanPurpose": "PERSONAL",
                "requestedTermMonths": 36,
                "creditScore": 615,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.69,
                "auto": False,
                "reason": "Borderline affordability with moderate risk indicators.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Manual review recommended due to borderline affordability and moderate risk."
                },
            },
        },
        {
            "process_instance_key": 1004,
            "context_vars": {
                "age": 23,
                "loanAmount": 11000,
                "monthlyIncome": 3400,
                "existingDebt": 150,
                "employmentStatus": "FULL_TIME",
                "loanPurpose": "HOME_IMPROVEMENT",
                "requestedTermMonths": 24,
                "creditScore": 260,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.99,
                "auto": True,
                "reason": "Credit score is below the minimum acceptable threshold.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Declined automatically due to minimum credit score guardrail."
                },
            },
        },
        {
            "process_instance_key": 1005,
            "context_vars": {
                "age": 32,
                "loanAmount": 12500,
                "monthlyIncome": 2250,
                "existingDebt": 1050,
                "employmentStatus": "FULL_TIME",
                "loanPurpose": "CAR",
                "requestedTermMonths": 18,
                "creditScore": 585,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.71,
                "auto": False,
                "reason": "Debt burden is high relative to income.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Manual review recommended because affordability remains weak."
                },
            },
        },
        {
            "process_instance_key": 1006,
            "context_vars": {
                "age": 39,
                "loanAmount": 6000,
                "monthlyIncome": 4000,
                "existingDebt": 100,
                "employmentStatus": "FULL_TIME",
                "loanPurpose": "PERSONAL",
                "requestedTermMonths": 12,
                "creditScore": 710,
            },
            "result": {
                "outcome": "Approve",
                "confidence": 0.88,
                "auto": True,
                "reason": "Low debt and strong repayment capacity.",
                "patch": {
                    "decision": "Approve",
                    "reviewComment": "Approved automatically because the application appears financially sustainable."
                },
            },
        },
        {
            "process_instance_key": 1007,
            "context_vars": {
                "age": 27,
                "loanAmount": 21000,
                "monthlyIncome": 2400,
                "existingDebt": 850,
                "employmentStatus": "PART_TIME",
                "loanPurpose": "OTHER",
                "requestedTermMonths": 48,
                "creditScore": 605,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.67,
                "auto": False,
                "reason": "Requested amount and repayment profile indicate elevated risk.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Manual review recommended because repayment risk appears elevated."
                },
            },
        },
        {
            "process_instance_key": 1008,
            "context_vars": {
                "age": 17,
                "loanAmount": 3000,
                "monthlyIncome": 900,
                "existingDebt": 0,
                "employmentStatus": "UNEMPLOYED",
                "loanPurpose": "PERSONAL",
                "requestedTermMonths": 12,
                "creditScore": 650,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.99,
                "auto": True,
                "reason": "Applicant is below the minimum eligible age.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Declined automatically due to age guardrail."
                },
            },
        },
        {
            "process_instance_key": 1009,
            "context_vars": {
                "age": 46,
                "loanAmount": 9500,
                "monthlyIncome": 4700,
                "existingDebt": 200,
                "employmentStatus": "FULL_TIME",
                "loanPurpose": "HOME_IMPROVEMENT",
                "requestedTermMonths": 24,
                "creditScore": 695,
            },
            "result": {
                "outcome": "Approve",
                "confidence": 0.85,
                "auto": True,
                "reason": "Stable income and acceptable risk profile.",
                "patch": {
                    "decision": "Approve",
                    "reviewComment": "Approved automatically based on a stable repayment profile."
                },
            },
        },
        {
            "process_instance_key": 1010,
            "context_vars": {
                "age": 34,
                "loanAmount": 14000,
                "monthlyIncome": 2500,
                "existingDebt": 900,
                "employmentStatus": "CONTRACT",
                "loanPurpose": "CAR",
                "requestedTermMonths": 30,
                "creditScore": 575,
            },
            "result": {
                "outcome": "Decline",
                "confidence": 0.70,
                "auto": False,
                "reason": "Affordability is uncertain and income stability is weaker.",
                "patch": {
                    "decision": "Decline",
                    "reviewComment": "Manual review recommended because the case is financially borderline."
                },
            },
        },
    ]


def build_point(policy: Dict[str, Any], case_: Dict[str, Any]) -> PointStruct:
    req_meta = {
        "processId": policy["scope"]["processId"],
        "gatewayId": policy["scope"]["gatewayId"],
        "threshold": policy["decision"]["threshold"]["base"],
        "allowedOutcomes": policy["decision"]["allowedOutcomes"],
        "processInstanceKey": case_["process_instance_key"],
    }

    safe_variables = case_["context_vars"]
    result = case_["result"]

    index_text = build_index_text(policy, req_meta, safe_variables)
    vector = encode([index_text])[0]

    payload = {
        "episode_id": f"seed-{case_['process_instance_key']}",
        "created_at": datetime.now(timezone.utc).isoformat(),
        "policy_id": policy["policyId"],
        "process_id": req_meta["processId"],
        "gateway_id": req_meta["gatewayId"],
        "process_instance_key": req_meta["processInstanceKey"],
        "threshold": req_meta["threshold"],
        "allowed_outcomes": req_meta["allowedOutcomes"],
        "context_vars": {
            key: safe_variables[key]
            for key in policy["history"]["storeContextFields"]
            if key in safe_variables
        },
        "outcome": result["outcome"],
        "confidence": float(result["confidence"]),
        "auto": bool(result["auto"]),
        "reason": result["reason"],
        "patch": result["patch"],
    }

    point_id = stable_id(
        f"{payload['process_id']}|{payload['gateway_id']}|{payload['process_instance_key']}"
    )

    return PointStruct(
        id=point_id,
        vector=vector,
        payload=payload,
    )


def main() -> None:
    policy = load_policy()
    recreate_collection()

    seed_cases = build_seed_cases()
    points = [build_point(policy, case_) for case_ in seed_cases]
    upsert_cases(points)

    print(f"Inserted {len(points)} seed episodes into '{COL_CASES}'.")


if __name__ == "__main__":
    main()