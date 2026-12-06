"""Load local configuration literally, without shell execution or interpolation."""
import os
from pathlib import Path
from dataclasses import dataclass


@dataclass(frozen=True)
class RuntimeLimits:
    """Bound model work per turn; values are intentionally finite and explicit."""
    timeout_seconds: int = 60
    max_steps: int = 8
    max_calls: int = 12
    max_history_chars: int = 100000
    max_validation_retries: int = 2
    budget_usd: float | None = None


def _env_int(name, default, minimum, maximum):
    raw = os.environ.get(name)
    if raw in (None, ""):
        return default
    try:
        value = int(raw)
    except ValueError:
        raise ValueError(f'{name} must be an integer') from None
    if not minimum <= value <= maximum:
        raise ValueError(f'{name} must be between {minimum} and {maximum}')
    return value


def _env_float(name, default, minimum=0.0):
    raw = os.environ.get(name)
    if raw in (None, ""):
        return default
    try:
        value = float(raw)
    except ValueError:
        raise ValueError(f'{name} must be a number') from None
    if value < minimum:
        raise ValueError(f'{name} must be >= {minimum}')
    return value


def runtime_limits():
    """Read bounded runtime settings without logging secrets or credentials."""
    return RuntimeLimits(
        timeout_seconds=_env_int('SHOPPING_MODEL_TIMEOUT_SECONDS', 60, 1, 120),
        max_steps=_env_int('SHOPPING_MAX_STEPS', 8, 1, 30),
        max_calls=_env_int('SHOPPING_MAX_CALLS', 12, 1, 50),
        max_history_chars=_env_int('SHOPPING_MAX_HISTORY_CHARS', 100000, 1000, 1000000),
        max_validation_retries=_env_int('SHOPPING_MAX_VALIDATION_RETRIES', 2, 1, 10),
        budget_usd=_env_float('OPENROUTER_MAX_USD', None),
    )


DEFAULT_RUNTIME_LIMITS = RuntimeLimits()




def load_env(path=Path('.env')):
    """Environment wins over local file. Never log values or evaluate shell syntax."""
    path = Path(path)
    if not path.exists():
        return
    values = {}
    for line_number, line in enumerate(path.read_text().splitlines(), 1):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        if '=' not in line:
            raise ValueError(f'Invalid env assignment at line {line_number}')
        key, value = line.split('=', 1)
        key, value = key.strip(), value.strip()
        if key not in {'GEMINI_API_KEY', 'GEMINI_MODEL', 'GEMINI_EMBEDDING_MODEL', 'GEMINI_ROUTER_MODEL', 'OPENROUTER_API_KEY', 'OPENROUTER_MODEL', 'OPENROUTER_MAX_USD', 'LLM_PROVIDER', 'GOLD_PG_DSN', 'SESSION_STORE', 'SESSION_DATABASE_URL', 'SESSION_DATABASE_PATH', 'SHOPPING_MODEL_TIMEOUT_SECONDS', 'SHOPPING_MAX_STEPS', 'SHOPPING_MAX_CALLS', 'SHOPPING_MAX_HISTORY_CHARS', 'SHOPPING_MAX_VALIDATION_RETRIES'}:
            continue
        if value[:1] in ('"', "'"):
            if len(value) < 2 or value[-1] != value[0]:
                raise ValueError(f'Unclosed env quote at line {line_number}')
            value = value[1:-1]
        if value:
            values[key] = value
    for key, value in values.items():
        os.environ.setdefault(key, value)
