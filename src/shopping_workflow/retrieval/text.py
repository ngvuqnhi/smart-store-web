"""Local lexical retrieval with curated Vietnamese/English query expansion.

This is not embedding or semantic-model search. Expansion finds related passages;
it deliberately does not interpret whether they support or contradict a request.
"""
import re
import unicodedata

STOPWORDS = set('va la de cho cua toi minh mot cac nhung thi voi duoc nao hay can muon uu tien'.split())
GROUPS = (
    ('pin', 'battery', 'thoi luong pin', 'battery life'),
    ('lap trinh', 'programming', 'coding', 'developer', 'phat trien phan mem'),
    ('may ao', 'virtual machine', 'virtualization', 'docker'),
    ('choi game', 'gaming', 'game'),
    ('di chuyen', 'mang di hoc', 'portable', 'portability', 'nhe', 'gon'),
    ('van phong', 'office'),
    ('sang trong', 'elegant', 'premium', 'gap doi tac'),
    ('tieng on', 'tieng quat', 'noise', 'fan', 'yen tinh'),
)


def normalize(text):
    text = unicodedata.normalize('NFD', text.casefold().replace('đ', 'd'))
    text = ''.join(c for c in text if unicodedata.category(c) != 'Mn')
    return ' '.join(re.findall(r'\w+', text))


def contains_phrase(text, phrase):
    return f' {phrase} ' in f' {text} '


def terms(text):
    return set(normalize(text).split()) - STOPWORDS


def query_terms(query):
    normalized = normalize(query)
    expanded = terms(query)
    for group in GROUPS:
        if any(contains_phrase(normalized, phrase) for phrase in group):
            for phrase in group:
                expanded.update(terms(phrase))
    return expanded


def lexical_score(query, text):
    direct, expanded = terms(query), query_terms(query)
    document = terms(text)
    if not expanded or not document:
        return 0.0
    # Direct overlap is preferred; expansion increases recall, never proves a claim.
    original = len(direct & document) / max(1, len(direct))
    related = len(expanded & document) / len(expanded)
    return (original + related) / 2
