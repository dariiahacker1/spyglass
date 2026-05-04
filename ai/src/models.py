from pydantic import BaseModel, Field
from typing import Dict, Any, Optional, List

class EpisodeEvidenceItem(BaseModel):
    episodeId: str
    score: float
    outcome: Optional[str] = None
    auto: Optional[bool] = None
    summary: Optional[str] = None


class EvidenceItem(BaseModel):
    type: str
    summary: str
    episodeId: Optional[str] = None
    score: Optional[float] = None
    outcome: Optional[str] = None
    auto: Optional[bool] = None


class DecisionReq(BaseModel):
    policyId: str
    processId: str
    gatewayId: str

    threshold: Optional[float] = None
    ragUrl: Optional[str] = None
    allowedOutcomes: Optional[List[str]] = None

    processInstanceKey: Optional[int] = None
    variables: Dict[str, Any] = Field(default_factory=dict)


class DecisionResp(BaseModel):
    auto: bool
    outcome: Optional[str] = None
    confidence: float
    reason: str
    evidence: List[Any] = Field(default_factory=list)
    latencyMs: int
    patch: Dict[str, Any] = Field(default_factory=dict)

class PolicyContextSpecResp(BaseModel):
    policyId: str
    processId: str
    gatewayId: str

    variableWhitelist: List[str] = Field(default_factory=list)
    allowedOutcomes: List[str] = Field(default_factory=list)
    threshold: float = 1.0
    patchKeys: List[str] = Field(default_factory=list)
    patchRequiredKeys: List[str] = Field(default_factory=list)