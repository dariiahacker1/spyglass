import os
from typing import List

from qdrant_client import QdrantClient
from qdrant_client.http.exceptions import UnexpectedResponse
from qdrant_client.http.models import (
    Distance,
    FieldCondition,
    Filter,
    MatchValue,
    PointStruct,
    VectorParams,
)

from .embeddings import get_embedding_dimension

QDRANT_URL = os.getenv("QDRANT_URL", "http://localhost:6333")
COL_CASES = os.getenv("COL_CASES", "cases_default")

_client: QdrantClient | None = None


def get_qdrant() -> QdrantClient:
    global _client
    if _client is None:
        client = QdrantClient(url=QDRANT_URL)
        ensure_collection_exists(client)
        _client = client
    return _client


def ensure_collection_exists(client: QdrantClient) -> None:
    try:
        client.get_collection(COL_CASES)
    except (UnexpectedResponse, ValueError):
        client.create_collection(
            collection_name=COL_CASES,
            vectors_config=VectorParams(
                size=get_embedding_dimension(),
                distance=Distance.COSINE,
            ),
        )


def build_case_filter(process_id: str, policy_id: str) -> Filter:
    return Filter(
        must=[
            FieldCondition(
                key="process_id",
                match=MatchValue(value=process_id),
            ),
            FieldCondition(
                key="policy_id",
                match=MatchValue(value=policy_id),
            ),
        ]
    )


def upsert_cases(points: List[PointStruct]) -> None:
    if not points:
        return

    get_qdrant().upsert(
        collection_name=COL_CASES,
        points=points,
    )


def search_cases(
    vector: List[float],
    process_id: str,
    policy_id: str,
    limit: int,
):
    if not vector:
        return []

    client = get_qdrant()

    return client.query_points(
        collection_name=COL_CASES,
        query=vector,
        limit=limit,
        query_filter=build_case_filter(
            process_id=process_id,
            policy_id=policy_id,
        ),
    ).points