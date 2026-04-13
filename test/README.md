# Spyglass Demo Test README

## Rewrite Flow

### 1. Upload policy
```bash
curl.exe -X POST http://localhost:8090/api/v1/policies -F "file=@loan_approve_policy.json" 
```

After upload, copy the returned `policyId`.

---

### 2. Upload BPMN process
```bash
curl.exe -X POST http://localhost:8090/api/v1/processes -F "file=@loan_approve_demo.bpmn" -F "processKey=loan_approval_demo" -F "name=Loan Approve Demo" -F "userTaskId=UserTask_ReviewLoanApplication" -F "policyId=loan_review_policy_v1" 
```

---

### 3. Rewrite process
```bash
curl.exe -X POST http://localhost:8090/api/v1/processes/loan_approval_demo/rewrite -o rewritten-loan-approve-demo.bpmn
```
```bash
((curl.exe -s -X POST http://localhost:8090/api/v1/processes/loan_approval_demo/rewrite) | ConvertFrom-Json).rewrittenBpmnXml | Set-Content .\rewritten-loan-approve-demo.bpmn
```

---

## Test Cases

### Case 1 — Strong Approve
Expected: Approve + auto=true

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

### Case 2 — Strong Decline
Expected: Decline + auto=true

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

### Case 3 — Borderline / AI Ambiguous
Expected: Manual review likely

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

### Case 4 — Guardrail Forced Decline
Expected: Decline via guardrail
age < 18
creditScore < 300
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

### Case 5 — High Debt Ratio Risk
Expected: Borderline risky decision
likely Decline or manual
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
