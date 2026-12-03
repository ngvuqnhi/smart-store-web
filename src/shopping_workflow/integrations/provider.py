"""Provider factory; Gemini remains the backward-compatible default."""
import os

from .gemini import GeminiModel
from .openrouter import OpenRouterModel


def build_model(*, provider=None, model=None, timeout=60):
    selected = (provider or os.environ.get("LLM_PROVIDER", "gemini")).strip().lower()
    if selected == "gemini":
        return GeminiModel(model=model, timeout=min(timeout, 120))
    if selected == "openrouter":
        return OpenRouterModel(model=model, timeout=timeout)
    raise ValueError("LLM_PROVIDER must be 'gemini' or 'openrouter'")
