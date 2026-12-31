"""Configuration constants, paths, and survival profile definitions."""

from __future__ import annotations

import os
import secrets
from enum import Enum
from pathlib import Path

DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 8790

DEFAULT_THERMAL_PAUSE_C = 82.0
DEFAULT_THERMAL_RESUME_C = 68.0
DEFAULT_MIN_AVAIL_RAM_MB = 450
DEFAULT_WARN_AVAIL_RAM_MB = 900
DEFAULT_MIN_SWAP_FREE_MB = 512


class ProfileId(str, Enum):
    CONSERVATIVE_8GB = "conservative_8gb"
    BALANCED_8GB = "balanced_8gb"
    EXTREME_AOSP_8GB = "extreme_aosp_8gb"
    CLOUD_ONLY = "cloud_only"


def get_config_dir() -> Path:
    base = Path(os.environ.get("ROMFORGE_CONFIG_DIR", Path.home() / ".config" / "romforge"))
    base.mkdir(parents=True, exist_ok=True)
    return base


def get_workspaces_dir() -> Path:
    base = Path(os.environ.get("ROMFORGE_WORKSPACES_DIR", Path.home() / "romforge-workspaces"))
    base.mkdir(parents=True, exist_ok=True)
    return base


def get_jobs_dir() -> Path:
    jobs = get_config_dir() / "jobs"
    jobs.mkdir(parents=True, exist_ok=True)
    return jobs


def get_token_file() -> Path:
    return get_config_dir() / "daemon.token"


def ensure_auth_token() -> str:
    """Load or generate a 256-bit local daemon bearer token with 0600 permissions."""
    token_path = get_token_file()
    if token_path.exists():
        existing = token_path.read_text(encoding="utf-8").strip()
        if len(existing) >= 32:
            return existing
    token = secrets.token_urlsafe(32)
    fd = os.open(token_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    try:
        os.write(fd, (token + "\n").encode("utf-8"))
    finally:
        os.close(fd)
    return token
