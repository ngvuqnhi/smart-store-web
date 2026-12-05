"""Semantic task and speech-act routing before the product advisor flow."""
from dataclasses import dataclass, field
from enum import Enum
import re


class TaskType(str, Enum):
    SMALL_TALK = "small_talk"
    CAPABILITY = "capability"
    PRODUCT = "product"


@dataclass(frozen=True)
class TaskRoute:
    task_type: TaskType
    confidence: float
    method: str
    speech_act: str = "unknown"
    secondary_intents: tuple[str, ...] = field(default_factory=tuple)
    action: str = "continue_advisor"
    router_version: str = "v2"


class TaskRouter:
    """LLM semantic router; failures fail open to the product advisor."""
    def __init__(self, classifier=None):
        self.classifier = classifier

    def route(self, query: str, history=None) -> TaskRoute:
        text = " ".join(query.casefold().strip().split())
        if _PURE_GREETING.fullmatch(text):
            return TaskRoute(TaskType.SMALL_TALK, 1.0, "boundary_guard", speech_act="greeting", action="respond_fixed")
        if _CAPABILITY_ONLY.search(text) and not _PRODUCT_HINT.search(text):
            return TaskRoute(TaskType.CAPABILITY, 0.85, "boundary_guard", speech_act="capability_question", action="respond_fixed")
        if self.classifier is None:
            return TaskRoute(TaskType.PRODUCT, 0.0, "fallback")
        try:
            result = self.classifier.classify(query, history or [])
            task = TaskType(result.get("primary_task", result.get("task_type")))
            confidence = float(result.get("confidence", 0.0))
            if not 0 <= confidence <= 1:
                raise ValueError("confidence out of range")
            secondary = result.get("secondary_intents", [])
            if not isinstance(secondary, list) or not all(isinstance(x, str) for x in secondary):
                raise ValueError("invalid secondary_intents")
            return TaskRoute(task, confidence, "llm", str(result.get("speech_act", "unknown")),
                             tuple(secondary[:5]), str(result.get("action", "continue_advisor")))
        except Exception:
            return TaskRoute(TaskType.PRODUCT, 0.0, "fallback")


def fixed_response(route: TaskRoute) -> dict:
    if route.task_type == TaskType.SMALL_TALK:
        answer = "Chào bạn! Mình có thể giúp bạn tư vấn và so sánh laptop theo nhu cầu."
    elif route.task_type == TaskType.CAPABILITY:
        answer = ("Mình là trợ lý AI trong Shopping Advisor Agent, chuyên tư vấn laptop "
                  "dựa trên nhu cầu, ngân sách và dữ liệu catalog. Mình có thể lọc, "
                  "so sánh sản phẩm và giải thích các đánh đổi. Mình là phần mềm, "
                  "không phải một người; model định tuyến và model tư vấn được cấu hình "
                  "riêng cho ứng dụng.")
    else:
        raise ValueError("fixed_response only supports non-product tasks")
    return {'status': 'clarification_needed', 'answer': answer, 'selected_products': [],
            'metadata': {'route': route.task_type.value, 'router_version': route.router_version,
                         'router_method': route.method, 'router_confidence': route.confidence,
                         'speech_act': route.speech_act,
                         'secondary_intents': list(route.secondary_intents)}}

_PURE_GREETING = re.compile(r"(?:xin chào|chào|hello|hi)(?: bạn)?(?: nhé| nha| ạ| bạn)?[!.?]*")

_CAPABILITY_ONLY = re.compile(r"(?:bạn|chatbot|trợ lý).{0,40}(?:là ai|là gì|được tạo|do ai|làm được gì|hỗ trợ gì|tư vấn gì)|(?:bạn là ai|bạn là gì|do ai tạo|ai tạo ra)")
_PRODUCT_HINT = re.compile(r"(?:laptop|ram|ssd|máy|giá|triệu|mua|tư vấn|chọn|phù hợp|cấu hình)")
