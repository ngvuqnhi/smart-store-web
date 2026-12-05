"""OpenRouter adapter using the OpenAI-compatible chat completions API.

The agent keeps Gemini-shaped messages internally. This adapter translates only at
its boundary, so graph/tool validation behavior is provider-independent.
"""
import json
from copy import deepcopy
import os
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

from .gemini import ModelUnavailable, _gemini_schema


def _normalized_declarations(model, declarations):
    """Trim only the wire schema required by Gemini provider constraints.

    Local validation still uses the full declarations. Other OpenRouter models
    receive the original schema unchanged.
    """
    if not model.lower().startswith("google/gemini"):
        return declarations
    return [dict(declaration, parameters=_gemini_schema(declaration["parameters"]))
            for declaration in declarations]


class BudgetExceeded(ModelUnavailable):
    """The configured provider budget has already been consumed."""


class OpenRouterBudget:
    """In-process spend guard based on provider-reported usage.

    It never truncates prompts, schemas, or outputs. It only rejects a new call
    after the observed cumulative spend reaches the configured cap.
    """
    def __init__(self, limit_usd=None):
        raw = limit_usd if limit_usd is not None else os.environ.get("OPENROUTER_MAX_USD")
        self.limit_usd = None if raw in (None, "") else float(raw)
        if self.limit_usd is not None and self.limit_usd < 0:
            raise ValueError("OPENROUTER_MAX_USD must be non-negative")
        self.spent_usd = 0.0

    def check(self):
        if self.limit_usd is not None and self.spent_usd >= self.limit_usd:
            raise BudgetExceeded("OpenRouter budget exhausted")

    def record(self, usage):
        if not isinstance(usage, dict):
            return
        cost = usage.get("cost")
        if cost is None:
            cost = usage.get("cost_details", {}).get("upstream_inference_cost")
        if isinstance(cost, (int, float)):
            self.spent_usd += max(0.0, float(cost))


def _to_openai_messages(messages):
    output = []
    messages = deepcopy(messages)
    # Gemini-shaped history may omit call IDs (especially backend-injected
    # discovery calls). OpenAI-compatible APIs require every tool call/result
    # pair to have a unique ID, including repeated calls across turns.
    pending_ids = {}
    generated = 0
    for message in messages:
        role = message.get("role")
        parts = message.get("parts", [])
        if role == "model":
            for part in parts:
                if "functionCall" in part:
                    call = part["functionCall"]
                    # IDs must be unique in this complete request. Provider
                    # IDs persisted from an earlier turn may be reused.
                    call_id = f"tool-call-{generated}"
                    generated += 1
                    pending_ids.setdefault(call.get("name"), []).append(call_id)
                    call["id"] = call_id
        elif role == "user":
            for part in parts:
                if "functionResponse" in part:
                    response = part["functionResponse"]
                    # A normal model-generated function response is paired with
                    # the pending assistant tool call.  The graph also injects
                    # a discovery result after update_requirements; that call
                    # never appeared in the model output, so it has no valid
                    # OpenAI tool_call_id.  Keep it as ordinary user context
                    # instead of fabricating a tool result (the API rejects an
                    # orphan tool message).
                    if not response.get("id"):
                        ids = pending_ids.get(response.get("name"), [])
                        if ids:
                            response["id"] = ids.pop(0)
                        else:
                            response["_orphan_backend_result"] = True
        # Continue with the normal message conversion below.
        if role == "user":
            tool_parts = [p["functionResponse"] for p in parts
                          if "functionResponse" in p and not p["functionResponse"].get("_orphan_backend_result")]
            orphan_parts = [p["functionResponse"] for p in parts
                            if "functionResponse" in p and p["functionResponse"].get("_orphan_backend_result")]
            user_parts = [p["text"] for p in parts if "text" in p]
            if tool_parts:
                for item in tool_parts:
                    output.append({"role": "tool", "tool_call_id": item["id"],
                                   "content": json.dumps(item.get("response", {}), ensure_ascii=False)})
            # Backend-generated results are context for the next model call,
            # not OpenAI tool results.  A labelled user message also works for
            # a batch containing the regular update_requirements response.
            if orphan_parts:
                user_parts.extend(
                    "[Backend tool result: %s]\n%s" % (
                        item.get("name", "unknown"),
                        json.dumps(item.get("response", {}), ensure_ascii=False),
                    )
                    for item in orphan_parts
                )
            if user_parts:
                output.append({"role": "user", "content": "\n".join(user_parts)})
            elif not tool_parts and not orphan_parts:
                output.append({"role": "user", "content": ""})
        elif role == "model":
            calls = []
            texts = []
            for part in parts:
                if "functionCall" in part:
                    call = part["functionCall"]
                    calls.append({"id": call.get("id", call["name"]), "type": "function",
                                  "function": {"name": call["name"], "arguments": json.dumps(call.get("args", {}), ensure_ascii=False)}})
                elif "text" in part:
                    texts.append(part["text"])
            item = {"role": "assistant", "content": "\n".join(texts) or None}
            if calls:
                item["tool_calls"] = calls
            output.append(item)
    return output


def _tools(declarations):
    return [{"type": "function", "function": {"name": d["name"], "description": d.get("description", ""),
             "parameters": d["parameters"]}} for d in declarations]


class OpenRouterModel:
    def __init__(self, api_key=None, model=None, timeout=60, budget=None, app_name="Shopping Advisor"):
        self.api_key = api_key or os.environ.get("OPENROUTER_API_KEY")
        self.model = model or os.environ.get("OPENROUTER_MODEL")
        if not self.api_key or not self.model:
            raise ValueError("Set OPENROUTER_API_KEY and OPENROUTER_MODEL in the environment")
        if not 1 <= timeout <= 120:
            raise ValueError("timeout must be between 1 and 120 seconds")
        self.timeout, self.budget, self.app_name = timeout, budget or OpenRouterBudget(), app_name
        self.last_usage = None

    def generate(self, messages, declarations, system_prompt):
        self.budget.check()
        declarations = _normalized_declarations(self.model, declarations)
        payload = {"model": self.model, "messages": [{"role": "system", "content": system_prompt}] + _to_openai_messages(messages),
                   "tools": _tools(declarations), "tool_choice": "required", "temperature": 0}
        request = Request("https://openrouter.ai/api/v1/chat/completions",
                          data=json.dumps(payload, allow_nan=False).encode(),
                          headers={"Content-Type": "application/json", "Authorization": "Bearer " + self.api_key,
                                   "HTTP-Referer": "http://localhost", "X-Title": self.app_name})
        try:
            with urlopen(request, timeout=self.timeout) as response:
                result = json.load(response)
            self.last_usage = result.get("usage")
            self.budget.record(self.last_usage)
            choice = result["choices"][0]["message"]
            parts = []
            if choice.get("content"):
                parts.append({"text": choice["content"]})
            for tool_call in choice.get("tool_calls", []):
                fn = tool_call.get("function", {})
                parts.append({"functionCall": {"name": fn["name"], "args": json.loads(fn.get("arguments", "{}")),
                                                "id": tool_call.get("id", fn["name"])}})
            if not parts:
                raise ValueError
            return {"role": "model", "parts": parts}
        except HTTPError as error:
            try:
                snippet = error.read(300).decode("utf-8", "replace")
            except Exception:
                snippet = "<no body>"
            raise ModelUnavailable(f"OpenRouter HTTP {error.code}: {snippet}") from None
        except (URLError, TimeoutError, OSError) as error:
            raise ModelUnavailable(f"OpenRouter network error: {error}") from None
        except (KeyError, IndexError, TypeError, ValueError, json.JSONDecodeError):
            raise ModelUnavailable("OpenRouter response had no usable tool call") from None
