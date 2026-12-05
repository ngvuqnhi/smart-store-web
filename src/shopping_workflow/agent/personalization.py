"""Explicit-profile normalization and bounded, stage-specific agent hints.

The profile is advisory only. Current-turn requirements and deterministic tools
remain authoritative; this module never creates hard constraints.
"""
from copy import deepcopy

DOMAINS = {
    'education': {
        'clarification': ['portability', 'display_visibility', 'battery'],
        'guidance': [
            'Hỏi mức độ di chuyển: dùng tại chỗ hay mang đi nhiều (lớp học, giảng dạy, công tác ngắn)?',
            'Có thường trình chiếu, họp trực tuyến hay dùng máy liên tục trong ngày không (pin, webcam)?',
        ],
        'evidence': ['weight', 'display_brightness', 'battery', 'camera', 'warranty'],
    },
    'software_development': {
        'clarification': ['ram', 'cpu', 'upgradeability', 'virtualization'],
        'guidance': [
            'Hỏi workload lập trình chính: web/mobile, backend, data hay loại khác.',
            'Có chạy Docker/container hoặc máy ảo không?',
            'Có cần chạy nhiều IDE hoặc ứng dụng nặng đồng thời không?',
            'Dùng câu trả lời để suy nhu cầu RAM/CPU và khả năng nâng cấp; không tự đặt ngưỡng hard.',
        ],
        'evidence': ['ram', 'cpu', 'ram_upgradeability', 'storage_upgradeability', 'ports'],
    },
    'it_operations': {
        'clarification': ['ram', 'cpu', 'ports', 'upgradeability', 'reliability'],
        'guidance': [
            'Hỏi workload chính: quản trị, giám sát, dev-ops hay chạy nhiều service cùng lúc?',
            'Có cần cổng kết nối đặc biệt (USB, Thunderbolt, mạng dây) và khả năng nâng cấp RAM/mất dữ liệu không?',
        ],
        'evidence': ['ram', 'cpu', 'ports', 'upgradeability', 'warranty'],
    },
    'it_consulting': {
        'clarification': ['portability', 'ports', 'reliability', 'workload'],
        'guidance': [
            'Hỏi mức độ di chuyển giữa các khách hàng/trụ sở (pin, trọng lượng, webcam cho họp).',
            'Workload nặng nhất thường gặp: trình chiếu, chạy demo, remote vào hệ thống?',
        ],
        'evidence': ['weight', 'ports', 'battery', 'warranty', 'upgradeability'],
    },
    'content_creation': {
        'clarification': ['display', 'gpu', 'ram', 'storage'],
        'guidance': [
            'Hỏi loại nội dung (video, hình ảnh, 3D) và độ phân giải dự kiến.',
            'Thường dựng/edit trong máy hay xuất về máy trạm? (tác động chọn GPU/RAM/lưu trữ).',
        ],
        'evidence': ['display', 'color', 'gpu', 'ram', 'storage', 'thermals'],
    },
    'streaming': {
        'clarification': ['camera', 'microphone', 'gpu', 'encoding', 'ports'],
        'guidance': [
            'Hỏi nền tảng streaming và có stream cùng lúc với game hay không.',
            'Có cần webcam/microphone tích hợp hay thiết bị ngoại vi (tác động cổng kết nối)?',
        ],
        'evidence': ['camera', 'microphone', 'gpu', 'ports', 'thermals'],
    },
    'gaming': {
        'clarification': ['gpu', 'display_refresh', 'thermals', 'upgradeability'],
        'guidance': [
            'Hỏi game chính và độ phân giải/tần số quét mục tiêu.',
            'Ưu tiên hiệu năng (nặng/nóng hơn được không) hay vẫn cần tính cơ động?',
        ],
        'evidence': ['gpu', 'refresh_rate', 'thermals', 'display', 'upgradeability'],
    },
    'design': {
        'clarification': ['display', 'color', 'gpu', 'ram', 'storage'],
        'guidance': [
            'Hỏi loại thiết kế (UI/UX, in ấn, 3D render) và phần mềm chính.',
            'Có cần màn hình màu tốt/lớn (external) không?',
        ],
        'evidence': ['display', 'color', 'gpu', 'ram', 'storage'],
    },
    'office_productivity': {
        'clarification': ['portability', 'battery', 'camera', 'keyboard'],
        'guidance': [
            'Hỏi thời gian dùng pin mỗi ngày và tần suất mang đi (họp, di chuyển).',
            'Ưu tiên bàn phím êm, màn hình sáng hay cân bằng chung?',
        ],
        'evidence': ['weight', 'battery', 'camera', 'keyboard', 'warranty'],
    },
    'business': {
        'clarification': ['portability', 'battery', 'camera', 'reliability'],
        'guidance': [
            'Hỏi tần suất họp trực tuyến và di chuyển (camera, pin, trọng lượng).',
            'Có nhu cầu bảo hành/độ bền ưu tiên (doanh nghiệp) không?',
        ],
        'evidence': ['weight', 'battery', 'camera', 'warranty', 'ports'],
    },
    'general': {
        'clarification': ['budget', 'workload', 'portability'],
        'guidance': [
            'Hỏi mục đích chính, ngân sách và mức độ di chuyển ở mức chung; không giả định domain khác.',
        ],
        'evidence': ['price', 'weight', 'battery', 'warranty'],
    },
}
BUDGETS = {
    'under_10m': (0, 10_000_000), '10m_15m': (10_000_000, 15_000_000),
    '15m_20m': (15_000_000, 20_000_000), '20m_30m': (20_000_000, 30_000_000),
    '30m_50m': (30_000_000, 50_000_000), 'over_50m': (50_000_000, None),
}


def normalize_profile(profile=None):
    """Return a safe, bounded profile; invalid/absent values become empty."""
    if not isinstance(profile, dict):
        return {'profile_version': None, 'domains': [], 'preferred_brands': [], 'preferred_categories': [], 'budget_band': None}
    domains = [x for x in profile.get('domains', []) if x in DOMAINS][:2]
    brands = [x.strip().lower() for x in profile.get('preferred_brands', []) if isinstance(x, str) and x.strip()][:3]
    categories = [x.strip() for x in profile.get('preferred_categories', []) if isinstance(x, str) and x.strip()][:4]
    budget = profile.get('budget_band') if profile.get('budget_band') in BUDGETS else None
    return {'profile_version': profile.get('profile_version'), 'domains': list(dict.fromkeys(domains)),
            'preferred_brands': list(dict.fromkeys(brands)), 'preferred_categories': list(dict.fromkeys(categories)), 'budget_band': budget}


def profile_hints(profile):
    """Build prompt-safe hints; never emits hard filters or inferred personality."""
    p = normalize_profile(profile)
    clarification, guidance, evidence = [], [], []
    for domain in p['domains']:
        clarification.extend(DOMAINS[domain]['clarification'])
        guidance.extend(DOMAINS[domain]['guidance'])
        evidence.extend(DOMAINS[domain]['evidence'])
    result = {
        'domains': p['domains'],
        'preferred_brands': p['preferred_brands'],
        'preferred_categories': p['preferred_categories'],
        'budget_band': p['budget_band'],
        'clarification_topics': list(dict.fromkeys(clarification))[:6],
        'clarification_guidance': guidance[:6],
        'evidence_topics': list(dict.fromkeys(evidence))[:10],
        'rules': [
            'Profile is soft context only.',
            'Current request and hard constraints always win.',
            'Do not create or widen hard constraints from profile.',
            'When the user request is under-specified, prefer profile-guided clarification questions over generic ones; ask at most two.',
            'Preferred brands/categories are hints, not exclusions.',
            'Budget band is a reference; never silently exceed a current hard maximum.',
        ],
    }
    if p['budget_band'] in BUDGETS:
        result['budget_range_vnd'] = dict(zip(('min_vnd', 'max_vnd'), BUDGETS[p['budget_band']]))
    return result
