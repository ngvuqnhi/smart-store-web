"""Explicit Profile Provider - fetches user profile from Web BE internal endpoint.

Fail-open: any error/timeout → empty profile, log warning, continue baseline.
"""
import logging
import os
from dataclasses import dataclass
from typing import Optional

import httpx
from pydantic import BaseModel, Field, ValidationError

logger = logging.getLogger(__name__)


class BudgetBand(BaseModel):
    code: str
    min_vnd: int
    max_vnd: Optional[int] = None


class ExplicitProfile(BaseModel):
    domains: list[str] = Field(default_factory=list, max_length=2)
    preferred_brands: list[str] = Field(default_factory=list, max_length=3)
    preferred_categories: list[str] = Field(default_factory=list, max_length=4)
    budget_band: Optional[BudgetBand] = None


class ProfileSnapshot(BaseModel):
    profile_version: int = Field(ge=0)
    generated_at: str  # ISO8601, validated by BE
    explicit_profile: ExplicitProfile


@dataclass
class ProfileProviderConfig:
    base_url: str  # e.g. "https://smart-store-web.onrender.com"
    service_token: str  # from EXPLICIT_PROFILE_SERVICE_TOKEN env
    timeout_seconds: float = 2.0
    path_template: str = "/api/v1/internal/subjects/{subject_id}/explicit-profile"


class ProfileProvider:
    """Fetch explicit profile from Web BE. Fail-open on any error."""

    def __init__(self, config: ProfileProviderConfig):
        self.config = config
        self._client: Optional[httpx.Client] = None

    def _get_client(self) -> httpx.Client:
        if self._client is None:
            self._client = httpx.Client(
                timeout=httpx.Timeout(self.config.timeout_seconds),
                headers={
                    "Authorization": f"Bearer {self.config.service_token}",
                    "Accept": "application/json",
                },
            )
        return self._client

    def fetch(self, subject_id: str) -> tuple[ExplicitProfile, int]:
        """Fetch profile for subject_id.

        Returns:
            (ExplicitProfile, profile_version)
            On any error: (empty ExplicitProfile, 0)
        """
        url = self.config.base_url.rstrip("/") + self.config.path_template.format(subject_id=subject_id)
        client = self._get_client()

        try:
            resp = client.get(url)
            if resp.status_code == 401:
                logger.warning("ProfileProvider: 401 Unauthorized for subject_id=%s", subject_id)
                return ExplicitProfile(), 0
            resp.raise_for_status()
            data = resp.json()

            # Validate response shape
            snapshot = ProfileSnapshot.model_validate(data)
            logger.info("ProfileProvider: fetched profile_version=%d for subject_id=%s",
                        snapshot.profile_version, subject_id)
            return snapshot.explicit_profile, snapshot.profile_version

        except httpx.TimeoutException:
            logger.warning("ProfileProvider: timeout fetching profile for subject_id=%s", subject_id)
        except httpx.HTTPStatusError as e:
            logger.warning("ProfileProvider: HTTP %d for subject_id=%s: %s",
                           e.response.status_code, subject_id, e)
        except ValidationError as e:
            logger.warning("ProfileProvider: invalid response schema for subject_id=%s: %s",
                           subject_id, e)
        except Exception as e:
            logger.warning("ProfileProvider: unexpected error for subject_id=%s: %s",
                           subject_id, e)

        # Fail-open: empty profile, version 0
        return ExplicitProfile(), 0

    def close(self):
        if self._client is not None:
            self._client.close()
            self._client = None


def build_profile_provider() -> Optional[ProfileProvider]:
    """Build ProfileProvider from env. Returns None if not configured."""
    base_url = os.environ.get("EXPLICIT_PROFILE_BASE_URL")
    service_token = os.environ.get("EXPLICIT_PROFILE_SERVICE_TOKEN")
    if not base_url or not service_token:
        logger.info("ProfileProvider: not configured (missing EXPLICIT_PROFILE_BASE_URL or EXPLICIT_PROFILE_SERVICE_TOKEN)")
        return None
    timeout = float(os.environ.get("EXPLICIT_PROFILE_TIMEOUT_SECONDS", "2.0"))
    return ProfileProvider(ProfileProviderConfig(
        base_url=base_url,
        service_token=service_token,
        timeout_seconds=timeout,
    ))
