import os
from contextlib import contextmanager
from typing import Iterator

import psycopg


def _build_dsn() -> str:
    host = os.getenv("POSTGRES_HOST", "localhost")
    port = os.getenv("POSTGRES_PORT", "5432")
    db = os.getenv("POSTGRES_DB", "spyglass")
    user = os.getenv("POSTGRES_USER", "spyglass")
    password = os.getenv("POSTGRES_PASSWORD", "spyglass")

    return f"host={host} port={port} dbname={db} user={user} password={password}"


@contextmanager
def get_connection() -> Iterator[psycopg.Connection]:
    conn = psycopg.connect(_build_dsn())
    try:
        yield conn
    finally:
        conn.close()