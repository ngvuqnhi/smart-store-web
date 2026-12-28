"""Safe, user-facing progress summaries; never exposes model reasoning."""


def public_progress(call_history):
    """Convert internal tool history into stable UI progress events."""
    labels = {
        'update_requirements': ('requirements', 'Đã cập nhật yêu cầu'),
        'discover_products': ('discovery', 'Đã tìm sản phẩm theo điều kiện'),
        'select_candidates': ('selection', 'Đã chọn các phương án để xem xét'),
        'inspect_products': ('inspection', 'Đã kiểm tra thông tin sản phẩm'),
        'compare_products': ('comparison', 'Đã lập bảng so sánh'),
        'get_offers': ('offers', 'Đã kiểm tra giá và tồn kho'),
        'search_product_documents': ('evidence', 'Đã tra cứu tài liệu liên quan'),
        'finish_response': ('answer', 'Đã tổng hợp câu trả lời'),
    }
    result = []
    seen = set()
    for entry in call_history or []:
        name = entry.get('name') if isinstance(entry, dict) else None
        item = labels.get(name)
        if item is None or item[0] in seen:
            continue
        seen.add(item[0])
        result.append({'step': item[0], 'label': item[1], 'status': 'completed'})
    return result
