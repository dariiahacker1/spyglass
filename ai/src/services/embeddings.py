import os
from typing import List

from sentence_transformers import SentenceTransformer

_EMBED_MODEL: SentenceTransformer | None = None


def get_model() -> SentenceTransformer:
    global _EMBED_MODEL
    if _EMBED_MODEL is None:
        model_id = os.getenv("EMBED_MODEL", "all-MiniLM-L6-v2")
        _EMBED_MODEL = SentenceTransformer(model_id, device="cpu")
    return _EMBED_MODEL


def get_embedding_dimension() -> int:
    model = get_model()
    dim = model.get_sentence_embedding_dimension()
    if not dim:
        raise RuntimeError("Could not determine embedding dimension from embedding model")
    return int(dim)


def encode(texts: List[str]) -> List[List[float]]:
    if not texts:
        return []

    model = get_model()
    vectors = model.encode(
        texts,
        normalize_embeddings=True,
        convert_to_numpy=True,
        show_progress_bar=False,
    )
    return vectors.tolist()