"""Load local configuration literally, without shell execution or interpolation."""
import os
from pathlib import Path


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
        if key not in {'GEMINI_API_KEY', 'GEMINI_MODEL', 'GEMINI_EMBEDDING_MODEL', 'OPENROUTER_API_KEY', 'OPENROUTER_MODEL', 'OPENROUTER_MAX_USD', 'LLM_PROVIDER', 'GOLD_PG_DSN'}:
            continue
        if value[:1] in ('"', "'"):
            if len(value) < 2 or value[-1] != value[0]:
                raise ValueError(f'Unclosed env quote at line {line_number}')
            value = value[1:-1]
        if value:
            values[key] = value
    for key, value in values.items():
        os.environ.setdefault(key, value)
