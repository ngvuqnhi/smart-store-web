"""Storage-neutral session exceptions and turn lease value object."""
from dataclasses import dataclass
from typing import Any


class SessionNotFound(Exception):
    pass


class SessionConflict(Exception):
    pass


@dataclass
class TurnLease:
    session_id: str
    lease_id: str
    request_id: str
    query: str
    version: int
    conversation: Any
    subject_id: str | None = None
