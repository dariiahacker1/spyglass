# Spyglass Demo Test README

This document describes the basic demonstration flow for rewriting a BPMN process with Spyglass and running evaluation scenarios on the rewritten loan approval process.

The demo is based on:
- the BPMN process `loan_approval_demo`,
- the policy `loan_review_policy_v1`,
- the target user task `UserTask_ReviewLoanApplication`.

The evaluation is intended to verify:
- correct BPMN rewriting,
- correct routing between automatic and manual execution,
- correct application of patch variables,
- correct guardrail behavior,
- optional historical retrieval using a fixed seeded episode set.

---

## 1. Rewrite Flow

### 1.1 Upload policy

```bash
curl.exe -X POST http://localhost:8090/api/v1/policies -F "file=@loan_approve_policy.json"
```

After upload, copy the returned `policyId`.

In the current demo setup, the expected policy identifier is:

```text
loan_review_policy_v1
```

---

### 1.2 Upload BPMN process

```bash
curl.exe -X POST http://localhost:8090/api/v1/processes -F "file=@loan_approve_demo.bpmn" -F "processKey=loan_approval_demo" -F "name=Loan Approve Demo" -F "userTaskId=UserTask_ReviewLoanApplication" -F "policyId=loan_review_policy_v1"
```

This uploads the original BPMN process and associates it with the selected policy and target user task.

---

### 1.3 Rewrite process

Option 1: write the rewritten BPMN directly to a file

```bash
curl.exe -X POST http://localhost:8090/api/v1/processes/loan_approval_demo/rewrite -o rewritten-loan-approve-demo.bpmn
```

Option 2: extract the rewritten BPMN XML from the JSON response in PowerShell

```powershell
((curl.exe -s -X POST http://localhost:8090/api/v1/processes/loan_approval_demo/rewrite) | ConvertFrom-Json).rewrittenBpmnXml | Set-Content .\rewritten-loan-approve-demo.bpmn
```

The rewritten BPMN should contain:
- an injected Spyglass decision service task,
- an injected routing gateway before the original review task,
- generated connector inputs and FEEL output mappings.

---

## 2. Evaluation Notes

The test cases below are designed to cover the main expected categories of system behavior:

- clear automatic approval,
- clear negative decision,
- borderline cases likely to fall back to manual review,
- deterministic guardrail-triggered decline,
- risky non-guardrail cases.

A key point of the evaluation is that **a correct outcome does not necessarily imply automatic execution**.

Spyglass computes automatic execution from the confidence score and the configured threshold. Therefore:
- a case may produce the expected decision outcome,
- but still continue to the manual path if confidence remains below the threshold.

This is considered valid and safe behavior, not a failure.

---

## 3. Test Cases

### Case 1 — Strong Approve

**Expected outcome:** `Approve`  
**Expected mode:** `Automatic`

This case represents a financially strong applicant with stable employment, low existing debt, affordable loan amount, and a strong credit score.

```json
{
  "applicantName": "John Carter",
  "age": 35,
  "loanAmount": 8000,
  "monthlyIncome": 4200,
  "existingDebt": 300,
  "employmentStatus": "FULL_TIME",
  "loanPurpose": "CAR",
  "requestedTermMonths": 24,
  "creditScore": 720
}
```

---

### Case 2 — Strong Decline

**Expected outcome:** `Decline`  
**Expected mode:** automatic execution is preferred, but manual fallback is acceptable if the confidence score remains below the configured threshold

This case represents a clearly unfavorable application with very high requested amount, weak affordability, unemployment, and poor credit quality.

```json
{
  "applicantName": "Michael Reed",
  "age": 42,
  "loanAmount": 50000,
  "monthlyIncome": 1800,
  "existingDebt": 1200,
  "employmentStatus": "UNEMPLOYED",
  "loanPurpose": "BUSINESS",
  "requestedTermMonths": 12,
  "creditScore": 380
}
```

**Note:**  
In one observed run, this case produced `Decline` with confidence `0.60`, which caused fallback to the manual path. This is acceptable Spyglass behavior because the decision outcome was still correct, while automatic execution was conservatively withheld.

---

### Case 3 — Borderline Application

**Expected outcome:** `Decline` or borderline assessment  
**Expected mode:** `Manual`

This case represents an ambiguous applicant profile with part-time employment, moderate credit score, non-trivial existing debt, and a longer repayment term.

```json
{
  "applicantName": "Anna Novak",
  "age": 29,
  "loanAmount": 15000,
  "monthlyIncome": 2600,
  "existingDebt": 700,
  "employmentStatus": "PART_TIME",
  "loanPurpose": "PERSONAL",
  "requestedTermMonths": 36,
  "creditScore": 610
}
```

The primary purpose of this case is to verify that Spyglass can safely fall back to manual review when the decision is not sufficiently confident.

---

### Case 4 — Guardrail Forced Decline

**Expected outcome:** `Decline`  
**Expected mode:** `Automatic`  
**Guardrail trigger:** `creditScore < 300`

This case verifies deterministic guardrail enforcement. Although the applicant is otherwise plausible, the credit score is below the policy-defined minimum threshold and should force a decline decision regardless of the raw model output.

```json
{
  "applicantName": "Sara Bell",
  "age": 22,
  "loanAmount": 12000,
  "monthlyIncome": 3500,
  "existingDebt": 200,
  "employmentStatus": "FULL_TIME",
  "loanPurpose": "HOME_IMPROVEMENT",
  "requestedTermMonths": 24,
  "creditScore": 250
}
```

---

### Case 5 — High Debt Ratio Risk

**Expected outcome:** `Decline` or borderline assessment  
**Expected mode:** `Manual`

This case represents a financially stressed profile with significant debt relative to income and weaker affordability, but without triggering a deterministic policy guardrail.

```json
{
  "applicantName": "Daniel Smith",
  "age": 31,
  "loanAmount": 12000,
  "monthlyIncome": 2200,
  "existingDebt": 1100,
  "employmentStatus": "FULL_TIME",
  "loanPurpose": "CAR",
  "requestedTermMonths": 18,
  "creditScore": 590
}
```

This case is useful for checking conservative risk handling and fallback behavior outside of guardrail conditions.

---

## 4. Seeded Historical Retrieval Setup

This section is only required when evaluating the retrieval mechanism.

The seeded history is used to create a fixed and reproducible Qdrant collection before retrieval experiments. This avoids relying on previously accumulated runtime history.

### 4.1 Reset Qdrant

```bash
docker compose stop qdrant
docker compose rm -f qdrant
docker compose up -d qdrant
```

This recreates the Qdrant container with an empty collection state.

---

### 4.2 Copy seed files into the AI container

```bash
docker cp ./test/seed_history.py spyglass-ai:/tmp/seed_history.py
docker cp ./test/loan_approve_policy.json spyglass-ai:/tmp/loan_approve_policy.json
```

---

### 4.3 Execute the seed script inside the AI container

```bash
docker compose exec spyglass-ai sh -c 'PYTHONPATH=/app/src python /tmp/seed_history.py'
```

Expected result:

```text
Inserted 10 seed episodes into 'cases_default'.
```

---

### 4.4 Verify that the seeded collection exists

```bash
docker compose exec spyglass-ai sh -c 'curl -s http://qdrant:6333/collections/cases_default'
```

Expected result:
- collection name: `cases_default`
- `points_count: 10`

---
