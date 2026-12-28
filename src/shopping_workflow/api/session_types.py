"""Storage-neutral session exceptions and turn lease value object."""
from dataclasses import dataclass
import hashlib
import secrets
from typing import Any


class SessionNotFound(Exception):
    pass


class SessionConflict(Exception):
    def __init__(self, detail, code='session_conflict'):
        super().__init__(detail)
        self.code = code


class PendingRetry(SessionConflict):
    """An identical request already owns the live session lease."""


def new_lease_id(request_id, query):
    # Existing stores use an opaque TEXT key. Keep a fresh nonce so a late
    # writer can never commit after its lease expires and is reacquired.
    digest = hashlib.sha256(query.encode()).hexdigest()
    return f'{request_id}:{digest}:{secrets.token_hex(16)}'


def check_pending(lease_id, request_id, query):
    owner, _, rest = lease_id.partition(':')
    if owner == request_id and rest:
        if rest.partition(':')[0] != hashlib.sha256(query.encode()).hexdigest():
            raise SessionConflict('request_id was already used for different text', 'request_id_reused')
        raise PendingRetry('Request is still processing', 'request_pending')
    # Legacy opaque leases and different requests remain exclusive.
    raise SessionConflict('Session is processing a message; retry later', 'session_busy')


@dataclass
class TurnLease:
    session_id: str
    lease_id: str
    request_id: str
    query: str
    version: int
    conversation: Any
    subject_id: str | None = None
