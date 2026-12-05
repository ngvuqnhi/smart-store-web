"""Provider factory; Gemini remains the backward-compatible default."""
import os

from .gemini import GeminiModel
from .openrouter import OpenRouterModel


def build_model(*, provider=None, model=None, timeout=60, budget_usd=None):
    selected = (provider or os.environ.get("LLM_PROVIDER", "gemini")).strip().lower()
    if selected == "gemini":
        return GeminiModel(model=model, timeout=min(timeout, 120))
    if selected == "openrouter":
        from .openrouter import OpenRouterBudget
        return OpenRouterModel(model=model, timeout=timeout,
                               budget=OpenRouterBudget(budget_usd))
    raise ValueError("LLM_PROVIDER must be 'gemini' or 'openrouter'")
