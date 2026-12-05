import json
import unittest
from pathlib import Path

from shopping_workflow.agent.personalization import normalize_profile, profile_hints


FIXTURE = Path(__file__).parent / 'fixtures' / 'explicit_profiles.json'


class ExplicitProfileFixtureTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.profiles = {p['profile_id']: p for p in json.loads(FIXTURE.read_text())['profiles']}

    def test_fixture_profiles_are_valid_and_bounded(self):
        self.assertEqual(4, len(self.profiles))
        for profile in self.profiles.values():
            normalized = normalize_profile(profile)
            self.assertLessEqual(len(normalized['domains']), 2)
            self.assertLessEqual(len(normalized['preferred_brands']), 3)
            self.assertLessEqual(len(normalized['preferred_categories']), 4)

    def test_teacher_profile_guides_portability_and_display(self):
        hints = profile_hints(self.profiles['teacher-education'])
        self.assertIn('portability', hints['clarification_topics'])
        self.assertIn('display_brightness', hints['evidence_topics'])
        self.assertIn('battery', hints['evidence_topics'])
        self.assertEqual('15m_20m', hints['budget_band'])

    def test_developer_profile_guides_ram_and_upgradeability(self):
        hints = profile_hints(self.profiles['software-developer'])
        self.assertIn('ram', hints['clarification_topics'])
        self.assertIn('upgradeability', hints['clarification_topics'])
        self.assertIn('ram_upgradeability', hints['evidence_topics'])
        self.assertIn('storage_upgradeability', hints['evidence_topics'])

    def test_streamer_gamer_merges_domains_without_unbounded_growth(self):
        hints = profile_hints(self.profiles['streamer-gamer'])
        self.assertIn('camera', hints['clarification_topics'])
        self.assertIn('gpu', hints['clarification_topics'])
        self.assertIn('thermals', hints['evidence_topics'])
        self.assertLessEqual(len(hints['clarification_topics']), 6)
        self.assertLessEqual(len(hints['evidence_topics']), 10)

    def test_empty_profile_is_baseline_context(self):
        hints = profile_hints(self.profiles['general-empty'])
        self.assertEqual([], hints['domains'])
        self.assertEqual([], hints['clarification_topics'])
        self.assertEqual([], hints['evidence_topics'])
        self.assertIsNone(hints['budget_band'])
        self.assertIn('Current request and hard constraints always win.', hints['rules'])
